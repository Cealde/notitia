package com.notitia.app.domain.reminder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import com.notitia.app.MainActivity
import com.notitia.app.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.notitia.app.data.local.TodoDao
import com.notitia.app.data.local.TodoItemEntity
import com.notitia.app.data.preferences.UserPreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

class DeadlineReminderScheduler(
    private val context: Context,
    private val todoDao: TodoDao,
    private val userPreferences: UserPreferences
) {
    companion object {
        const val CHANNEL_ID = "notitia_deadlines"
        const val NORMAL_CHANNEL_PREFIX = "notitia_deadlines_v4_"
        const val CLASS_END_CHANNEL_PREFIX = "notitia_class_end_v1_"
        const val FINAL_CLASS_END_CHANNEL_PREFIX = "notitia_final_class_end_v1_"
        const val LEGACY_NORMAL_CHANNEL_PREFIX = "notitia_deadlines_v3_"
        const val LEGACY_NORMAL_CHANNEL_PREFIX_V2 = "notitia_deadlines_v2_"
        const val EMERGENCY_CHANNEL_ID = "notitia_emergency_deadlines_v4"
        const val CLASS_CANCELLED_CHANNEL_ID = "notitia_timetable_alerts_v5"
        const val MORNING_BRING_CHANNEL_ID = "notitia_morning_bring_v1"
        const val LIVE_PROGRESS_CHANNEL_ID = "notitia_live_progress_v2"
        const val LEGACY_LIVE_PROGRESS_CHANNEL_ID = "notitia_live_progress_v1"
        val workerLock = Mutex()
        const val DEFAULT_LEAD_HOURS = 12f
        const val LEAD_TIME_MILLIS = 12L * 60L * 60L * 1000L
        const val EMERGENCY_LEAD_MILLIS = 60L * 60L * 1000L
        const val KEY_TODO_ID = "todo_id"
        const val KEY_LEAD_HOURS = "lead_hours"
        const val KEY_LEAD_HOURS_FLOAT = "lead_hours_float"
        const val KEY_EMERGENCY_HOURS = "emergency_hours"
        const val KEY_EMERGENCY_HOURS_FLOAT = "emergency_hours_float"
        const val KEY_BATCH_ID = "batch_id"
        const val KEY_DATE_ISO = "date_iso"
        private const val PERIODIC_SWEEP_WORK = "notitia_deadline_sweep"

        fun uniqueWorkName(todoId: Long): String = "deadline_reminder_$todoId"
        fun emergencyWorkName(todoId: Long): String = "emergency_reminder_$todoId"
        fun bringWorkName(batchId: String, dateIso: String): String = "morning_bring_${batchId}_$dateIso"
        fun teacherExpiryWorkName(todoId: Long): String = "teacher_expiry_$todoId"
        fun notificationId(todoId: Long): Int = 10_000 + (todoId % Int.MAX_VALUE).toInt()
        fun emergencyNotificationId(todoId: Long): Int = 30_000 + (todoId % Int.MAX_VALUE).toInt()
        fun classCancelledNotificationId(messageId: Long): Int = 40_000 + (messageId % Int.MAX_VALUE).toInt()
        fun teacherAlertNotificationId(todoId: Long): Int = 60_000 + (todoId % 10_000).toInt()
        fun morningBringNotificationId(batchId: String, dateIso: String): Int =
            70_000 + (("$batchId|$dateIso".hashCode() and 0x7FFFFFFF) % 10_000)

        fun normalDeadlineChannelId(soundSelection: String): String {
            val key = soundSelection.ifBlank { UserPreferences.SOUND_DUO_BLIP }
            return NORMAL_CHANNEL_PREFIX + Integer.toHexString(key.hashCode())
        }

        fun ensureNormalDeadlineChannel(context: Context, soundSelection: String): String {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return CHANNEL_ID
            val targetId = normalDeadlineChannelId(soundSelection)

            // Clean up legacy / stale dynamic normal deadline channels so channel sound stays crisp
            runCatching {
                manager.deleteNotificationChannel(CHANNEL_ID)
                manager.notificationChannels.forEach { ch ->
                    if ((ch.id.startsWith(NORMAL_CHANNEL_PREFIX) ||
                            ch.id.startsWith(LEGACY_NORMAL_CHANNEL_PREFIX) ||
                            ch.id.startsWith(LEGACY_NORMAL_CHANNEL_PREFIX_V2)) &&
                        ch.id != targetId
                    ) {
                        manager.deleteNotificationChannel(ch.id)
                    }
                }
            }

            val expectedSound = SilentModeSoundPlayer.resolveNormalSoundUri(context, soundSelection)
            if (manager.getNotificationChannel(targetId) == null) {
                val audioAttrs = AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .build()
                val channel = NotificationChannel(
                    targetId,
                    context.getString(R.string.deadline_channel_name),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = context.getString(R.string.deadline_channel_desc)
                    if (expectedSound != null) {
                        setSound(expectedSound, audioAttrs)
                    } else {
                        setSound(null, null)
                    }
                    enableVibration(false)
                }
                runCatching { manager.createNotificationChannel(channel) }
            }
            return targetId
        }

        fun classEndChannelId(soundSelection: String): String {
            val key = soundSelection.ifBlank { UserPreferences.SOUND_REVECHO_DEFAULT }
            return CLASS_END_CHANNEL_PREFIX + Integer.toHexString(key.hashCode())
        }

        fun ensureClassEndChannel(context: Context, soundSelection: String): String {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return CHANNEL_ID
            val targetId = classEndChannelId(soundSelection)
            runCatching {
                manager.notificationChannels.forEach { ch ->
                    if (ch.id.startsWith(CLASS_END_CHANNEL_PREFIX) && ch.id != targetId) {
                        manager.deleteNotificationChannel(ch.id)
                    }
                }
            }
            val expectedSound = SilentModeSoundPlayer.resolveClassEndSoundUri(context, soundSelection)
            if (manager.getNotificationChannel(targetId) == null) {
                val audioAttrs = AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .build()
                val channel = NotificationChannel(
                    targetId,
                    "Class End Alerts",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Alerts when a class ends"
                    if (expectedSound != null) {
                        setSound(expectedSound, audioAttrs)
                    } else {
                        setSound(null, null)
                    }
                    enableVibration(false)
                }
                runCatching { manager.createNotificationChannel(channel) }
            }
            return targetId
        }

        fun finalClassEndChannelId(soundSelection: String): String {
            val key = soundSelection.ifBlank { UserPreferences.SOUND_REVERBERCHO_DEFAULT }
            return FINAL_CLASS_END_CHANNEL_PREFIX + Integer.toHexString(key.hashCode())
        }

        fun ensureFinalClassEndChannel(context: Context, soundSelection: String): String {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return CHANNEL_ID
            val targetId = finalClassEndChannelId(soundSelection)
            runCatching {
                manager.notificationChannels.forEach { ch ->
                    if (ch.id.startsWith(FINAL_CLASS_END_CHANNEL_PREFIX) && ch.id != targetId) {
                        manager.deleteNotificationChannel(ch.id)
                    }
                }
            }
            val expectedSound = SilentModeSoundPlayer.resolveFinalClassEndSoundUri(context, soundSelection)
            if (manager.getNotificationChannel(targetId) == null) {
                val audioAttrs = AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .build()
                val channel = NotificationChannel(
                    targetId,
                    "Final Class Over Alerts",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Alerts when all classes are over for the day"
                    if (expectedSound != null) {
                        setSound(expectedSound, audioAttrs)
                    } else {
                        setSound(null, null)
                    }
                    enableVibration(false)
                }
                runCatching { manager.createNotificationChannel(channel) }
            }
            return targetId
        }

        fun formatHoursNumber(hours: Float): String {
            val roundedInt = hours.roundToInt()
            return if (abs(hours - roundedInt.toFloat()) < 0.005f) {
                roundedInt.toString()
            } else {
                String.format(Locale.US, "%.2f", hours).trimEnd('0').trimEnd('.')
            }
        }

        fun formatHoursCompact(hours: Float): String {
            return "${formatHoursNumber(hours)}h"
        }

        fun formatDurationPhrase(hours: Float, uppercase: Boolean = false): String {
            val raw = if (hours < 1f) {
                val mins = (hours * 60f).roundToInt().coerceAtLeast(1)
                val unit = if (mins == 1) "minute" else "minutes"
                "$mins $unit"
            } else {
                val num = formatHoursNumber(hours)
                val unit = if (num == "1") "hour" else "hours"
                "$num $unit"
            }
            return if (uppercase) raw.uppercase() else raw
        }

        fun openTabPendingIntent(
            context: Context,
            requestCode: Int,
            tab: String,
            subTab: String? = null
        ): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                action = "com.notitia.app.OPEN_${tab.uppercase()}_${subTab.orEmpty()}_$requestCode"
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("open_tab", tab)
                if (!subTab.isNullOrBlank()) {
                    putExtra("open_subtab", subTab)
                }
            }
            return PendingIntent.getActivity(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }

    suspend fun scheduleForTodo(
        todo: TodoItemEntity,
        nowMillis: Long = System.currentTimeMillis(),
        leadHoursOverride: Float? = null
    ) {
        val dueAt = todo.dueAtMillis
        if (dueAt == null || todo.isDone || dueAt <= nowMillis) {
            cancelReminder(todo.id)
            return
        }

        val wm = runCatching { WorkManager.getInstance(context) }.getOrNull() ?: return

        // 1. Standard user-configured reminder (per-task override if set, else global default)
        val normalEnabled = userPreferences.normalReminderEnabled.first()
        if (normalEnabled && !todo.reminderNotified) {
            val globalHours = leadHoursOverride ?: userPreferences.reminderLeadHours.first()
            val leadHours = todo.effectiveLeadHours(globalHours).coerceIn(0.02f, 168f)
            val leadMillis = (leadHours.toDouble() * 3_600_000.0).roundToLong()
            val triggerAt = dueAt - leadMillis
            val delayMillis = (triggerAt - nowMillis).coerceAtLeast(0L)
            val triggerTag = "trig_$triggerAt"
            val alreadyScheduledSameTrigger = runCatching {
                wm.getWorkInfosForUniqueWork(uniqueWorkName(todo.id)).get().any { info ->
                    !info.state.isFinished && triggerTag in info.tags
                }
            }.getOrDefault(false)

            if (!alreadyScheduledSameTrigger) {
                val request = OneTimeWorkRequestBuilder<DeadlineReminderWorker>()
                    .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
                    .addTag(triggerTag)
                    .setInputData(
                        workDataOf(
                            KEY_TODO_ID to todo.id,
                            KEY_LEAD_HOURS_FLOAT to leadHours
                        )
                    )
                    .build()

                wm.enqueueUniqueWork(
                    uniqueWorkName(todo.id),
                    ExistingWorkPolicy.REPLACE,
                    request
                )
            }
        } else {
            wm.cancelUniqueWork(uniqueWorkName(todo.id))
        }

        // 2. Emergency alert before deadline (user-configurable hours, default 1h, supports decimal minutes)
        val emergencyEnabled = userPreferences.emergencyAlertEnabled.first()
        if (emergencyEnabled && !todo.emergencyNotified) {
            val emergencyHours = userPreferences.emergencyAlertHours.first().coerceIn(0.02f, 72f)
            val emergencyLeadMillis = (emergencyHours.toDouble() * 3_600_000.0).roundToLong()
            val emergencyDelay = ((dueAt - emergencyLeadMillis) - nowMillis).coerceAtLeast(0L)
            val emergencyTag = "emg_${dueAt - emergencyLeadMillis}"
            val alreadyScheduledSameEmergency = runCatching {
                wm.getWorkInfosForUniqueWork(emergencyWorkName(todo.id)).get().any { info ->
                    !info.state.isFinished && emergencyTag in info.tags
                }
            }.getOrDefault(false)

            if (!alreadyScheduledSameEmergency) {
                val emergencyRequest = OneTimeWorkRequestBuilder<EmergencyReminderWorker>()
                    .setInitialDelay(emergencyDelay, TimeUnit.MILLISECONDS)
                    .addTag(emergencyTag)
                    .setInputData(
                        workDataOf(
                            KEY_TODO_ID to todo.id,
                            KEY_EMERGENCY_HOURS_FLOAT to emergencyHours
                        )
                    )
                    .build()

                wm.enqueueUniqueWork(
                    emergencyWorkName(todo.id),
                    ExistingWorkPolicy.REPLACE,
                    emergencyRequest
                )
            }
        } else {
            wm.cancelUniqueWork(emergencyWorkName(todo.id))
        }
    }

    fun cancelReminder(todoId: Long) {
        val wm = runCatching { WorkManager.getInstance(context) }.getOrNull() ?: return
        wm.cancelUniqueWork(uniqueWorkName(todoId))
        wm.cancelUniqueWork(emergencyWorkName(todoId))
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.cancel(notificationId(todoId))
        nm?.cancel(emergencyNotificationId(todoId))
    }

    suspend fun rescheduleAllPending(nowMillis: Long = System.currentTimeMillis()) {
        val leadHours = userPreferences.reminderLeadHours.first().coerceIn(0.02f, 168f)
        val activeBatch = userPreferences.selectedBatch.first().id
        val pending = todoDao.getPendingAssignmentsWithDeadlines()
        pending.forEach { todo ->
            if (todo.batchId == activeBatch) {
                scheduleForTodo(todo, nowMillis, leadHoursOverride = leadHours)
            } else {
                cancelReminder(todo.id)
            }
        }
    }

    suspend fun scheduleMorningBringReminder(
        batchId: String,
        dateIso: String,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        if (!userPreferences.morningBringReminderEnabled.first()) return
        val wm = runCatching { WorkManager.getInstance(context) }.getOrNull() ?: return
        val zone = java.time.ZoneId.systemDefault()
        val targetDate = runCatching { java.time.LocalDate.parse(dateIso) }.getOrNull() ?: return
        val today = java.time.Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        if (targetDate.isBefore(today)) return

        val sixAmMillis = targetDate.atTime(6, 0).atZone(zone).toInstant().toEpochMilli()
        val delayMillis = if (sixAmMillis > nowMillis) {
            sixAmMillis - nowMillis
        } else {
            val endOfWindow = targetDate.atTime(15, 0).atZone(zone).toInstant().toEpochMilli()
            if (nowMillis <= endOfWindow) 0L else return
        }

        val req = OneTimeWorkRequestBuilder<MorningBringWorker>()
            .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(KEY_BATCH_ID to batchId, KEY_DATE_ISO to dateIso))
            .build()
        wm.enqueueUniqueWork(bringWorkName(batchId, dateIso), ExistingWorkPolicy.REPLACE, req)
    }

    fun scheduleTeacherAlertExpiry(todo: TodoItemEntity, nowMillis: Long = System.currentTimeMillis()) {
        val expiresAt = todo.expiresAtMillis ?: return
        val wm = runCatching { WorkManager.getInstance(context) }.getOrNull() ?: return
        val delayMillis = (expiresAt - nowMillis).coerceAtLeast(0L)
        val req = OneTimeWorkRequestBuilder<TeacherAlertExpiryWorker>()
            .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(KEY_TODO_ID to todo.id))
            .build()
        wm.enqueueUniqueWork(teacherExpiryWorkName(todo.id), ExistingWorkPolicy.REPLACE, req)
    }

    fun ensurePeriodicSweep() {
        runCatching {
            val sweep = PeriodicWorkRequestBuilder<DeadlineSweepWorker>(1, TimeUnit.HOURS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_SWEEP_WORK,
                ExistingPeriodicWorkPolicy.KEEP,
                sweep
            )
        }
    }
}

data class NotificationNavEvent(
    val tab: String,
    val subTab: String? = null,
    val eventId: Long = System.nanoTime()
)

object NotitiaNotificationRouter {
    private val _pendingNav = MutableStateFlow<NotificationNavEvent?>(null)
    val pendingNav: StateFlow<NotificationNavEvent?> = _pendingNav.asStateFlow()

    private val _pendingTasksSubTab = MutableStateFlow<String?>(null)
    val pendingTasksSubTab: StateFlow<String?> = _pendingTasksSubTab.asStateFlow()

    fun emit(tab: String?, subTab: String? = null) {
        if (tab.isNullOrBlank()) return
        val cleanTab = tab.trim().lowercase()
        val cleanSub = subTab?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        if (cleanTab == "tasks" && cleanSub != null) {
            _pendingTasksSubTab.value = cleanSub
        }
        _pendingNav.value = NotificationNavEvent(tab = cleanTab, subTab = cleanSub)
    }

    fun consumeNav() {
        _pendingNav.value = null
    }

    fun consumeTasksSubTab() {
        _pendingTasksSubTab.value = null
    }
}
