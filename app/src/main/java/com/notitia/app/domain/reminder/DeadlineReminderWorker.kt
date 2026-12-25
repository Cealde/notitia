package com.notitia.app.domain.reminder

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.notitia.app.MainActivity
import com.notitia.app.R
import com.notitia.app.data.local.MessageCategory
import com.notitia.app.data.local.NotitiaDatabase
import com.notitia.app.data.preferences.UserPreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class DeadlineReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val todoId = inputData.getLong(DeadlineReminderScheduler.KEY_TODO_ID, -1L)
        if (todoId <= 0L) return Result.success()

        val db = NotitiaDatabase.getInstance(applicationContext)
        val todoDao = db.todoDao()
        val prefs = UserPreferences(applicationContext)
        val todo = DeadlineReminderScheduler.workerLock.withLock {
            val current = todoDao.getById(todoId) ?: return@withLock null
            if (current.isDone || current.reminderNotified ||
                (current.category != MessageCategory.ASSIGNMENT && current.category != MessageCategory.TEST_EXAM)
            ) {
                return@withLock null
            }
            val dueAt = current.dueAtMillis ?: return@withLock null
            if (dueAt <= System.currentTimeMillis()) return@withLock null
            if (!prefs.normalReminderEnabled.first()) return@withLock null
            if (current.batchId != prefs.selectedBatch.first().id) return@withLock null
            // Mark notified atomically in SQLite before posting so concurrent workers never double-fire
            if (todoDao.claimReminderNotification(todoId) == 0) return@withLock null
            current
        } ?: return Result.success()

        val dueAt = todo.dueAtMillis ?: return Result.success()

        val fallbackLead = prefs.reminderLeadHours.first()
        val leadHours = (
            inputData.getFloat(DeadlineReminderScheduler.KEY_LEAD_HOURS_FLOAT, -1f)
                .takeIf { it > 0f }
                ?: inputData.getInt(DeadlineReminderScheduler.KEY_LEAD_HOURS, -1)
                    .takeIf { it > 0 }?.toFloat()
                ?: fallbackLead
            ).coerceIn(0.02f, 168f)

        if (canPostNotifications(applicationContext)) {
            val soundPref = prefs.normalNotificationSoundUri.first()
            val soundUri = SilentModeSoundPlayer.resolveNormalSoundUri(applicationContext, soundPref)
            val channelId = DeadlineReminderScheduler.ensureNormalDeadlineChannel(applicationContext, soundPref)
            val vibrationStyle = prefs.normalVibrationStyle.first()

            val formattedDue = DateTimeFormatter.ofPattern("EEE, d MMM · h:mm a")
                .withZone(ZoneId.systemDefault())
                .format(Instant.ofEpochMilli(dueAt))
            val leadLabel = if (leadHours < 1f) {
                DeadlineReminderScheduler.formatDurationPhrase(leadHours)
            } else {
                DeadlineReminderScheduler.formatHoursCompact(leadHours)
            }

            val subTab = if (todo.category == MessageCategory.TEST_EXAM) "TESTS" else "ASSIGNMENTS"
            val notification = NotificationCompat.Builder(
                applicationContext,
                channelId
            )
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Assignment due within $leadLabel · ${todo.groupName}")
                .setContentText(todo.title)
                .setStyle(
                    NotificationCompat.BigTextStyle()
                        .bigText("${todo.title}\nDue: $formattedDue")
                )
                .apply {
                    if (soundUri == null) setSilent(true)
                }
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .setContentIntent(openTasksPendingIntent(applicationContext, todoId.toInt(), subTab))
                .addAction(0, "Mark Complete", markCompletePendingIntent(applicationContext, todoId))
                .build()

            NotificationManagerCompat.from(applicationContext)
                .notify(DeadlineReminderScheduler.notificationId(todoId), notification)

            SilentModeSoundPlayer.vibrateWithStyle(applicationContext, vibrationStyle, isEmergency = false)
            val normalSilentAllowed = prefs.normalSoundInSilentEnabled.first()
            SilentModeSoundPlayer.playUriIfEnabledAndSilentOrVibrate(applicationContext, soundUri, enabledOverride = normalSilentAllowed)
        }

        return Result.success()
    }
}

class EmergencyReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val todoId = inputData.getLong(DeadlineReminderScheduler.KEY_TODO_ID, -1L)
        if (todoId <= 0L) return Result.success()

        val prefs = UserPreferences(applicationContext)
        if (!prefs.emergencyAlertEnabled.first()) return Result.success()

        val db = NotitiaDatabase.getInstance(applicationContext)
        val todoDao = db.todoDao()
        val todo = DeadlineReminderScheduler.workerLock.withLock {
            val current = todoDao.getById(todoId) ?: return@withLock null
            if (current.isDone || current.emergencyNotified ||
                (current.category != MessageCategory.ASSIGNMENT && current.category != MessageCategory.TEST_EXAM)
            ) {
                return@withLock null
            }
            val dueAt = current.dueAtMillis ?: return@withLock null
            if (dueAt <= System.currentTimeMillis()) return@withLock null
            if (current.batchId != prefs.selectedBatch.first().id) return@withLock null
            if (todoDao.claimEmergencyNotification(todoId) == 0) return@withLock null
            current
        } ?: return Result.success()

        val dueAt = todo.dueAtMillis ?: return Result.success()

        if (canPostNotifications(applicationContext)) {
            val emergencyHours = (
                inputData.getFloat(DeadlineReminderScheduler.KEY_EMERGENCY_HOURS_FLOAT, -1f)
                    .takeIf { it > 0f }
                    ?: inputData.getInt(DeadlineReminderScheduler.KEY_EMERGENCY_HOURS, -1)
                        .takeIf { it > 0 }?.toFloat()
                    ?: prefs.emergencyAlertHours.first()
                ).coerceIn(0.02f, 72f)
            val formattedDue = DateTimeFormatter.ofPattern("EEE, d MMM · h:mm a")
                .withZone(ZoneId.systemDefault())
                .format(Instant.ofEpochMilli(dueAt))
                .uppercase()

            val soundUri = Uri.parse("android.resource://${applicationContext.packageName}/raw/emergency_alarm")
            val durationUpper = DeadlineReminderScheduler.formatDurationPhrase(emergencyHours, uppercase = true)
            val titleUpper = "ASSIGNMENT DUE IN $durationUpper"
            val bodyUpper = "${todo.title.uppercase()} (DUE: $formattedDue)"

            val subTab = if (todo.category == MessageCategory.TEST_EXAM) "TESTS" else "ASSIGNMENTS"
            val notification = NotificationCompat.Builder(
                applicationContext,
                DeadlineReminderScheduler.EMERGENCY_CHANNEL_ID
            )
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(titleUpper)
                .setContentText(bodyUpper)
                .setStyle(NotificationCompat.BigTextStyle().bigText(bodyUpper))
                .setSound(soundUri)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setAutoCancel(true)
                .setContentIntent(openTasksPendingIntent(applicationContext, todoId.toInt() + 20_000, subTab))
                .addAction(0, "MARK COMPLETE", markCompletePendingIntent(applicationContext, todoId))
                .build()

            NotificationManagerCompat.from(applicationContext)
                .notify(DeadlineReminderScheduler.emergencyNotificationId(todoId), notification)

            val emergencyVibStyle = prefs.emergencyVibrationStyle.first()
            SilentModeSoundPlayer.vibrateWithStyle(applicationContext, emergencyVibStyle, isEmergency = true)
            val emergencySilentAllowed = prefs.emergencySoundInSilentEnabled.first()
            SilentModeSoundPlayer.playIfEnabledAndSilentOrVibrate(applicationContext, R.raw.emergency_alarm, enabledOverride = emergencySilentAllowed)
        }

        return Result.success()
    }
}

class DeadlineSweepWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val db = NotitiaDatabase.getInstance(applicationContext)
        val prefs = UserPreferences(applicationContext)
        val now = System.currentTimeMillis()
        val cutoff = now - (7L * 24L * 60L * 60L * 1000L)
        val grace = 4L * 60L * 60L * 1000L
        db.todoDao().deleteExpiredAlerts(now)
        db.messageDao().deleteExpiredMessagesPreservingActiveDeadlines(cutoff, now, grace)
        val scheduler = DeadlineReminderScheduler(applicationContext, db.todoDao(), prefs)
        scheduler.rescheduleAllPending()
        runCatching { LiveProgressNotifier.syncLiveProgressNotification(applicationContext) }
        return Result.success()
    }
}

class MorningBringWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val batchId = inputData.getString(DeadlineReminderScheduler.KEY_BATCH_ID) ?: return Result.success()
        val dateIso = inputData.getString(DeadlineReminderScheduler.KEY_DATE_ISO) ?: return Result.success()
        val prefs = UserPreferences(applicationContext)
        if (!prefs.morningBringReminderEnabled.first()) return Result.success()
        if (!prefs.selectedBatch.first().id.equals(batchId, ignoreCase = true)) return Result.success()

        val db = NotitiaDatabase.getInstance(applicationContext)
        val bringDao = db.bringReminderDao()
        val pendingItems = DeadlineReminderScheduler.workerLock.withLock {
            val all = bringDao.getForBatchAndDate(batchId, dateIso).filter { !it.isNotified }
            if (all.isEmpty()) return@withLock emptyList()
            bringDao.markNotifiedForBatchAndDate(batchId, dateIso)
            all
        }
        if (pendingItems.isEmpty()) return Result.success()

        val todayIso = java.time.LocalDate.now(ZoneId.systemDefault()).toString()
        val summaryText = com.notitia.app.domain.timetable.BringItemParser.formatConsolidatedText(
            entries = pendingItems,
            isToday = dateIso == todayIso
        )
        if (summaryText.isNotBlank() && canPostNotifications(applicationContext)) {
            val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("open_tab", "timetable")
            }
            val contentIntent = PendingIntent.getActivity(
                applicationContext,
                DeadlineReminderScheduler.morningBringNotificationId(batchId, dateIso),
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(
                applicationContext,
                DeadlineReminderScheduler.MORNING_BRING_CHANNEL_ID
            )
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Don't forget to bring")
                .setContentText(summaryText)
                .setStyle(NotificationCompat.BigTextStyle().bigText(summaryText))
                .setSilent(true)
                .setVibrate(null)
                .setSound(null)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setAutoCancel(true)
                .setContentIntent(contentIntent)
                .build()

            NotificationManagerCompat.from(applicationContext).notify(
                DeadlineReminderScheduler.morningBringNotificationId(batchId, dateIso),
                notification
            )
        }
        return Result.success()
    }
}

class TeacherAlertExpiryWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val todoId = inputData.getLong(DeadlineReminderScheduler.KEY_TODO_ID, -1L)
        val db = NotitiaDatabase.getInstance(applicationContext)
        db.todoDao().deleteExpiredAlerts(System.currentTimeMillis())
        if (todoId > 0L) {
            NotificationManagerCompat.from(applicationContext)
                .cancel(DeadlineReminderScheduler.teacherAlertNotificationId(todoId))
        }
        return Result.success()
    }
}

private fun canPostNotifications(context: Context): Boolean {
    val hasPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    return hasPermission && NotificationManagerCompat.from(context).areNotificationsEnabled()
}

private fun openTasksPendingIntent(
    context: Context,
    requestCode: Int,
    subTab: String = "ASSIGNMENTS"
): PendingIntent {
    return DeadlineReminderScheduler.openTabPendingIntent(
        context = context,
        requestCode = requestCode,
        tab = "tasks",
        subTab = subTab
    )
}

private fun markCompletePendingIntent(context: Context, todoId: Long): PendingIntent {
    val completeIntent = Intent(context, BootCompletedReceiver::class.java).apply {
        action = BootCompletedReceiver.ACTION_MARK_TODO_DONE
        putExtra(DeadlineReminderScheduler.KEY_TODO_ID, todoId)
    }
    return PendingIntent.getBroadcast(
        context,
        todoId.toInt() + 50_000,
        completeIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}
