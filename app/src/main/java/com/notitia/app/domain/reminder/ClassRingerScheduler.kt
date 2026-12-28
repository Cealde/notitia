package com.notitia.app.domain.reminder

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.notitia.app.R
import com.notitia.app.data.preferences.AutoClassRingerMode
import com.notitia.app.data.preferences.UserPreferences
import com.notitia.app.data.preferences.VibrationStyle
import com.notitia.app.domain.timetable.LiveScheduleProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Automatically switches the phone between Silent/Vibrate during active classes
 * and Sound during breaks, cancelled/free hours, holidays, and after college ends.
 * Also fires an optional vibration right when a class ends.
 */
object ClassRingerScheduler {
    const val ACTION_SYNC_CLASS_RINGER = "com.notitia.app.ACTION_SYNC_CLASS_RINGER"
    private const val ALARM_REQUEST_CODE = 74_001
    private const val CLASS_END_NOTIFICATION_ID = 74_100

    fun postClassEndNotification(
        context: Context,
        title: String,
        body: String,
        soundSelection: String,
        soundInSilent: Boolean,
        isFinalClassOver: Boolean = false
    ) {
        val channelId = if (isFinalClassOver) {
            DeadlineReminderScheduler.ensureFinalClassEndChannel(context, soundSelection)
        } else {
            DeadlineReminderScheduler.ensureClassEndChannel(context, soundSelection)
        }
        val soundUri = if (isFinalClassOver) {
            SilentModeSoundPlayer.resolveFinalClassEndSoundUri(context, soundSelection)
        } else {
            SilentModeSoundPlayer.resolveClassEndSoundUri(context, soundSelection)
        }
        if (soundInSilent && soundUri != null) {
            SilentModeSoundPlayer.playUriIfEnabledAndSilentOrVibrateSync(context, soundUri, enabled = true)
        }
        val contentIntent = DeadlineReminderScheduler.openTabPendingIntent(
            context = context,
            requestCode = CLASS_END_NOTIFICATION_ID,
            tab = "timetable"
        )
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .apply { if (soundUri == null) setSilent(true) }
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(CLASS_END_NOTIFICATION_ID, notification)
        }
    }

    internal fun isClassInSession(progress: LiveScheduleProgress?): Boolean {
        if (progress == null) return false
        if (progress.isHoliday || progress.isShortBreak) return false
        if (progress.windowEndTime == null || progress.minutesRemaining <= 0) return false
        val lower = progress.headline.lowercase()
        if (lower.contains("lunch") || lower.contains("break") || lower.contains("cancelled") || lower.contains("free hour")) {
            return false
        }
        return true
    }

    private fun buildClassKey(today: LocalDate, progress: LiveScheduleProgress): String {
        val periods = progress.activePeriodNumbers.sorted().joinToString(",")
        return "${today}_${progress.windowEndTime}_${periods}_${progress.headline.take(24)}"
    }

    suspend fun syncAndScheduleNext(context: Context) {
        val appContext = context.applicationContext
        val prefs = UserPreferences(appContext)
        val autoRingerEnabled = prefs.autoClassRingerEnabled.first()
        val endVibeEnabled = prefs.classEndVibrationEnabled.first()
        val endNotifEnabled = prefs.classEndNotificationEnabled.first()

        if (!autoRingerEnabled && !endVibeEnabled && !endNotifEnabled) {
            cancelAlarm(appContext)
            if (prefs.autoRingerApplied.first()) {
                restoreSoundModeIfAllowed(appContext)
                prefs.setAutoRingerApplied(false)
            }
            prefs.setLastActiveClassKey(null)
            return
        }

        val (_, progress) = runCatching {
            LiveProgressNotifier.computeCurrentLiveProgress(appContext)
        }.getOrDefault(com.notitia.app.data.preferences.LiveProgressDisplayMode.OFF to null)

        val today = LocalDate.now()
        val inClass = isClassInSession(progress)
        val prevClassKey = prefs.lastActiveClassKey.first()
        val currentClassKey = if (inClass && progress != null) buildClassKey(today, progress) else null
        val autoRingerMode = prefs.autoClassRingerMode.first()
        val endVibeStyle = prefs.classEndVibrationStyle.first()
        val endSoundUri = prefs.classEndSoundUri.first()
        val finalEndSoundEnabled = prefs.finalClassEndSoundEnabled.first()
        val finalEndSoundUri = prefs.finalClassEndSoundUri.first()
        val endSoundInSilent = prefs.classEndSoundInSilentEnabled.first()

        // Detect exact moment a class ended (either into a break/end-of-day OR right into the next class)
        val classJustEnded = !prevClassKey.isNullOrBlank() && prevClassKey != currentClassKey
        if (classJustEnded) {
            val alreadyAlertedKey = prefs.lastClassEndAlertKey.first()
            if (alreadyAlertedKey != prevClassKey && (endVibeEnabled || endNotifEnabled)) {
                prefs.setLastClassEndAlertKey(prevClassKey)
                val audio = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                val currentlySilent = audio?.ringerMode == AudioManager.RINGER_MODE_SILENT
                val stayingInClass = inClass && autoRingerEnabled
                val allClassesOver = !inClass && progress?.isShortBreak != true && runCatching {
                    LiveProgressNotifier.areAllClassesOverForToday(appContext)
                }.getOrDefault(false)

                val endedLabel = prevClassKey.substringAfterLast("_").trim().ifBlank { "Class" }
                val notifTitle = if (allClassesOver) "All Classes Over · $endedLabel" else "Class Ended · $endedLabel"
                val nextSummary = when {
                    inClass && progress != null && progress.headline.isNotBlank() ->
                        "Next: ${progress.headline.removePrefix("Now: ").trim()}"
                    allClassesOver -> "All classes are over for today"
                    progress?.isShortBreak == true -> "Break starts now"
                    else -> "Free period ahead"
                }
                val chosenSound = if (allClassesOver) {
                    if (finalEndSoundEnabled) finalEndSoundUri else UserPreferences.SOUND_NONE
                } else {
                    endSoundUri
                }

                if (!stayingInClass && autoRingerEnabled) {
                    // Break, free hour, cancelled class, or day ended -> restore Sound first
                    restoreSoundModeIfAllowed(appContext)
                    prefs.setAutoRingerApplied(false)
                    if (endVibeEnabled && endVibeStyle != VibrationStyle.NONE) {
                        SilentModeSoundPlayer.vibrateWithStyle(appContext, endVibeStyle, isEmergency = false, forcePreview = true)
                    }
                    if (endNotifEnabled) {
                        postClassEndNotification(appContext, notifTitle, nextSummary, chosenSound, endSoundInSilent, isFinalClassOver = allClassesOver)
                    }
                } else if (currentlySilent && stayingInClass && autoRingerMode == AutoClassRingerMode.SILENT) {
                    // Back-to-back class while in Silent -> briefly switch to Vibrate so the end vibration plays, then return to Silent
                    setRingerModeIfAllowed(appContext, AudioManager.RINGER_MODE_VIBRATE)
                    if (endVibeEnabled && endVibeStyle != VibrationStyle.NONE) {
                        SilentModeSoundPlayer.vibrateWithStyle(appContext, endVibeStyle, isEmergency = false, forcePreview = true)
                    }
                    if (endNotifEnabled) {
                        postClassEndNotification(appContext, notifTitle, nextSummary, chosenSound, endSoundInSilent, isFinalClassOver = allClassesOver)
                    }
                    delay(950L)
                    setRingerModeIfAllowed(appContext, AudioManager.RINGER_MODE_SILENT)
                } else {
                    if (endVibeEnabled && endVibeStyle != VibrationStyle.NONE) {
                        SilentModeSoundPlayer.vibrateWithStyle(appContext, endVibeStyle, isEmergency = false, forcePreview = true)
                    }
                    if (endNotifEnabled) {
                        postClassEndNotification(appContext, notifTitle, nextSummary, chosenSound, endSoundInSilent, isFinalClassOver = allClassesOver)
                    }
                }
            }
        }

        // Apply or restore automatic ringer state
        if (autoRingerEnabled) {
            if (inClass) {
                val desired = if (autoRingerMode == AutoClassRingerMode.SILENT) {
                    AudioManager.RINGER_MODE_SILENT
                } else {
                    AudioManager.RINGER_MODE_VIBRATE
                }
                if (setRingerModeIfAllowed(appContext, desired)) {
                    prefs.setAutoRingerApplied(true)
                }
            } else if (prefs.autoRingerApplied.first()) {
                restoreSoundModeIfAllowed(appContext)
                prefs.setAutoRingerApplied(false)
            }
        } else if (prefs.autoRingerApplied.first()) {
            restoreSoundModeIfAllowed(appContext)
            prefs.setAutoRingerApplied(false)
        }

        prefs.setLastActiveClassKey(currentClassKey)
        scheduleNextBoundaryAlarm(appContext, progress, inClass)
    }

    private fun setRingerModeIfAllowed(context: Context, mode: Int): Boolean {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (mode == AudioManager.RINGER_MODE_SILENT && nm?.isNotificationPolicyAccessGranted != true) {
            return false
        }
        return runCatching {
            if (audio.ringerMode != mode) {
                audio.ringerMode = mode
            }
            true
        }.getOrDefault(false)
    }

    private fun restoreSoundModeIfAllowed(context: Context) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        runCatching {
            if (nm?.isNotificationPolicyAccessGranted == true &&
                nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
            ) {
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
            }
            if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) {
                if (audio.ringerMode != AudioManager.RINGER_MODE_SILENT || nm?.isNotificationPolicyAccessGranted == true) {
                    audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
                }
            }
        }
    }

    private fun scheduleNextBoundaryAlarm(
        context: Context,
        progress: LiveScheduleProgress?,
        inClass: Boolean
    ) {
        val now = LocalDateTime.now()
        val triggerDateTime: LocalDateTime = when {
            inClass && progress?.windowEndTime != null -> {
                val end = now.toLocalDate().atTime(progress.windowEndTime)
                if (end.isAfter(now)) end.plusSeconds(3) else now.plusMinutes(2)
            }
            progress?.isShortBreak == true && progress.windowEndTime != null -> {
                val end = now.toLocalDate().atTime(progress.windowEndTime)
                if (end.isAfter(now)) end.plusSeconds(3) else now.plusMinutes(2)
            }
            now.toLocalTime().isBefore(LocalTime.of(9, 0)) -> {
                now.toLocalDate().atTime(9, 0)
            }
            now.toLocalTime().isBefore(LocalTime.of(17, 10)) -> {
                // Check again shortly during college hours so cancelled/free gaps recover quickly
                now.plusMinutes(5)
            }
            else -> {
                now.toLocalDate().plusDays(1).atTime(9, 0)
            }
        }

        val triggerMillis = triggerDateTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, ClassRingerReceiver::class.java).apply {
            action = ACTION_SYNC_CLASS_RINGER
        }
        val pi = PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
            }
        }.onFailure {
            runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi) }
        }
    }

    fun cancelAlarm(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, ClassRingerReceiver::class.java).apply {
            action = ACTION_SYNC_CLASS_RINGER
        }
        val pi = PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        runCatching { am.cancel(pi) }
    }
}

class ClassRingerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                ClassRingerScheduler.syncAndScheduleNext(appContext)
            } catch (_: Throwable) {
            } finally {
                pendingResult.finish()
            }
        }
    }
}
