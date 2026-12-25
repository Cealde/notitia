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
import com.notitia.app.MainActivity
import com.notitia.app.R
import com.notitia.app.data.local.ClassCancellationEntity
import com.notitia.app.data.local.DateSlotOverrideEntity
import com.notitia.app.data.local.MessageEntity
import com.notitia.app.data.local.TodoItemEntity
import com.notitia.app.data.preferences.UserPreferences
import com.notitia.app.data.preferences.VibrationStyle
import com.notitia.app.domain.timetable.SubjectMatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

object ClassCancelledNotifier {

    private fun ordinalHour(period: Int): String {
        val suffix = when (period) {
            1 -> "st"
            2 -> "nd"
            3 -> "rd"
            else -> "th"
        }
        return "${period}${suffix} Hour"
    }

    private fun formatPeriodList(periods: List<Int>): String {
        val sorted = periods.distinct().sorted()
        return when (sorted.size) {
            0 -> "Class"
            1 -> ordinalHour(sorted[0])
            2 -> "${ordinalHour(sorted[0]).removeSuffix(" Hour")} & ${ordinalHour(sorted[1])}"
            else -> sorted.dropLast(1).joinToString(", ") { ordinalHour(it).removeSuffix(" Hour") } +
                " & ${ordinalHour(sorted.last())}"
        }
    }

    private fun readableSubject(code: String?, fallbackTitle: String? = null): String {
        if (!code.isNullOrBlank()) {
            SubjectMatcher.shortSubjectNames[code]?.let { return it }
            if (code == "FREE_ELECTIVE") return "Free Elective"
        }
        if (!fallbackTitle.isNullOrBlank()) {
            val cleaned = fallbackTitle.replace(Regex("""\s*\((?:Theory|Lab)\)\s*$""", RegexOption.IGNORE_CASE), "").trim()
            val isRawCode = Regex("""^(?:2[234][A-Z]{3}\d{3}|[A-Z]{2,5}\d{3})$""", RegexOption.IGNORE_CASE).matches(cleaned)
            if (!isRawCode && cleaned.isNotBlank()) return cleaned
        }
        return code ?: "Class"
    }

    fun formatCancellationSummary(cancellations: List<ClassCancellationEntity>): String {
        val grouped = cancellations
            .groupBy { it.subjectCode }
            .entries
            .map { (code, items) ->
                val name = readableSubject(code)
                val periods = items.mapNotNull { it.periodNumber }.distinct().sorted()
                if (periods.isNotEmpty()) {
                    "$name on ${formatPeriodList(periods)} was cancelled"
                } else {
                    "$name was cancelled"
                }
            }
        return grouped.joinToString("\n").ifBlank { "Class was cancelled" }
    }

    fun formatReplacementSummary(
        overrides: List<DateSlotOverrideEntity>,
        cancellations: List<ClassCancellationEntity>,
        replacedFromByPeriod: Map<Int, String> = emptyMap()
    ): String {
        val lines = mutableListOf<String>()
        val ovrGroups = overrides
            .sortedBy { it.periodNumber }
            .groupBy { Triple(it.subjectCode, it.title, it.isMoved) }
        for ((key, items) in ovrGroups) {
            val (newCode, newTitle, isMoved) = key
            val newName = readableSubject(newCode, newTitle)
            val periods = items.map { it.periodNumber }.distinct().sorted()
            val hourText = formatPeriodList(periods)
            val oldCodes = periods.mapNotNull { replacedFromByPeriod[it] }
                .filter { it.isNotBlank() && it !in setOf("FREE", "LB", "SELF_LEARNING", "TUTORIAL", "ADVISORY") && it != newCode }
                .distinct()
            when {
                oldCodes.isNotEmpty() -> {
                    val oldNames = oldCodes.joinToString(" & ") { readableSubject(it) }
                    lines.add("$oldNames was replaced by $newName for $hourText")
                }
                isMoved -> {
                    lines.add("$newName was moved to $hourText")
                }
                else -> {
                    lines.add("$newName was added for $hourText")
                }
            }
        }
        if (lines.isEmpty() && cancellations.isNotEmpty()) {
            lines.add(formatCancellationSummary(cancellations))
        }
        return lines.joinToString("\n").ifBlank { "Timetable updated for today" }
    }

    fun notifyTodayCancellations(
        context: Context,
        message: MessageEntity,
        cancellations: List<ClassCancellationEntity>,
        soundInSilentOrVibrate: Boolean
    ) {
        if (cancellations.isEmpty()) return

        val periodsLabel = cancellations
            .mapNotNull { it.periodNumber }
            .distinct()
            .sorted()
            .joinToString(", ") { "P$it" }
            .ifBlank { "Class" }

        val title = "Class Cancelled Today · $periodsLabel"
        val body = formatCancellationSummary(cancellations)
        postAlertNotification(context, message.id, title, body, soundInSilentOrVibrate, null)
    }

    fun notifyTodayScheduleChanges(
        context: Context,
        message: MessageEntity,
        overrides: List<DateSlotOverrideEntity>,
        cancellations: List<ClassCancellationEntity>,
        soundInSilentOrVibrate: Boolean,
        replacedFromByPeriod: Map<Int, String> = emptyMap()
    ) {
        if (overrides.isEmpty() && cancellations.isEmpty()) return

        val changedPeriods = (overrides.map { it.periodNumber } + cancellations.mapNotNull { it.periodNumber })
            .distinct()
            .sorted()
            .joinToString(", ") { "P$it" }
            .ifBlank { "Schedule" }

        val hasNonFreeReplace = overrides.any { ovr ->
            val old = replacedFromByPeriod[ovr.periodNumber]
            old != null && old !in setOf("FREE", "LB", "SELF_LEARNING", "TUTORIAL", "ADVISORY") && old != ovr.subjectCode
        }
        val hasMove = overrides.any { it.isMoved }

        val actionPrefix = when {
            hasMove -> "Class Moved Today"
            hasNonFreeReplace -> "Class Replaced Today"
            overrides.isNotEmpty() -> "Class Added Today"
            else -> "Class Freed Today"
        }
        val title = "$actionPrefix · $changedPeriods"
        val body = formatReplacementSummary(overrides, cancellations, replacedFromByPeriod)
        postAlertNotification(context, message.id, title, body, soundInSilentOrVibrate, null)
    }

    fun notifyTeacherAlert(
        context: Context,
        todo: TodoItemEntity,
        soundInSilentOrVibrate: Boolean
    ) {
        val hasPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        val vibStyle = runBlocking(Dispatchers.IO) {
            UserPreferences(context).timetableVibrationStyle.first()
        }
        if (!hasPermission || !NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            SilentModeSoundPlayer.vibrateWithStyle(context, vibStyle, isEmergency = false)
            if (soundInSilentOrVibrate) {
                SilentModeSoundPlayer.playOnAlarmStreamIfSilentOrVibrate(context, R.raw.class_cancelled_chime)
            }
            return
        }

        val soundUri = Uri.parse("android.resource://${context.packageName}/raw/class_cancelled_chime")
        val contentIntent = DeadlineReminderScheduler.openTabPendingIntent(
            context = context,
            requestCode = 60_000 + (todo.id % 10_000).toInt(),
            tab = "tasks",
            subTab = "TEACHER_ALERTS"
        )

        val bodyText = todo.notes?.takeIf { it.isNotBlank() } ?: todo.title
        val notification = NotificationCompat.Builder(
            context,
            DeadlineReminderScheduler.CLASS_CANCELLED_CHANNEL_ID
        )
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(todo.title)
            .setContentText(bodyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setSound(soundUri)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()

        NotificationManagerCompat.from(context).notify(
            DeadlineReminderScheduler.teacherAlertNotificationId(todo.id),
            notification
        )
        SilentModeSoundPlayer.vibrateWithStyle(context, vibStyle, isEmergency = false)
        if (soundInSilentOrVibrate) {
            SilentModeSoundPlayer.playOnAlarmStreamIfSilentOrVibrate(context, R.raw.class_cancelled_chime)
        }
    }

    private fun postAlertNotification(
        context: Context,
        messageId: Long,
        title: String,
        body: String,
        soundInSilentOrVibrate: Boolean,
        vibrationOverride: VibrationStyle?
    ) {
        val vibStyle = vibrationOverride ?: runCatching {
            runBlocking(Dispatchers.IO) { UserPreferences(context).timetableVibrationStyle.first() }
        }.getOrDefault(VibrationStyle.TIP_TAP)

        val hasPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

        if (!hasPermission || !NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            SilentModeSoundPlayer.vibrateWithStyle(context, vibStyle, isEmergency = false)
            if (soundInSilentOrVibrate) {
                SilentModeSoundPlayer.playOnAlarmStreamIfSilentOrVibrate(context, R.raw.class_cancelled_chime)
            }
            return
        }

        val soundUri = Uri.parse("android.resource://${context.packageName}/raw/class_cancelled_chime")
        val contentIntent = DeadlineReminderScheduler.openTabPendingIntent(
            context = context,
            requestCode = 40_000 + (messageId % 10_000).toInt(),
            tab = "timetable"
        )

        val notification = NotificationCompat.Builder(
            context,
            DeadlineReminderScheduler.CLASS_CANCELLED_CHANNEL_ID
        )
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setSound(soundUri)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(
                DeadlineReminderScheduler.classCancelledNotificationId(messageId),
                notification
            )
        }

        SilentModeSoundPlayer.vibrateWithStyle(context, vibStyle, isEmergency = false)
        if (soundInSilentOrVibrate) {
            SilentModeSoundPlayer.playOnAlarmStreamIfSilentOrVibrate(context, R.raw.class_cancelled_chime)
        }
    }
}
