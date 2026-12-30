package com.notitia.app.ui.theme

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.runtime.staticCompositionLocalOf
import com.notitia.app.data.preferences.TimeFormatMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

val LocalUse24HourTime = staticCompositionLocalOf { false }

object TimeFormatHelper {
    fun resolveUse24Hour(context: Context, mode: TimeFormatMode): Boolean = when (mode) {
        TimeFormatMode.SYSTEM -> runCatching { DateFormat.is24HourFormat(context) }.getOrDefault(false)
        TimeFormatMode.TWELVE_HOUR -> false
        TimeFormatMode.TWENTY_FOUR_HOUR -> true
    }

    fun formatSentShort(millis: Long, use24Hour: Boolean, zoneId: ZoneId = ZoneId.systemDefault()): String {
        val zdt = Instant.ofEpochMilli(millis).atZone(zoneId)
        val msgDate = zdt.toLocalDate()
        val today = LocalDate.now(zoneId)
        val timePattern = if (use24Hour) "HH:mm" else "h:mm a"
        val timeText = DateTimeFormatter.ofPattern(timePattern, Locale.getDefault()).format(zdt)
        return when (msgDate) {
            today -> "Today $timeText"
            today.minusDays(1) -> "Yesterday $timeText"
            else -> {
                val dateText = DateTimeFormatter.ofPattern("dd MMM", Locale.getDefault()).format(zdt)
                "$dateText $timeText"
            }
        }
    }

    private val leadingDuePrefixRegex = Regex(
        """^\s*(?:due|by|on|before|till|until)\s+(?:the\s+)?""",
        RegexOption.IGNORE_CASE
    )

    private fun ordinalSuffix(day: Int): String = when {
        day in 11..13 -> "th"
        day % 10 == 1 -> "st"
        day % 10 == 2 -> "nd"
        day % 10 == 3 -> "rd"
        else -> "th"
    }

    fun formatDueDisplay(
        rawDueDateText: String?,
        dueAtMillis: Long?,
        use24Hour: Boolean,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String? {
        if (dueAtMillis != null) {
            return formatDueDate(dueAtMillis, use24Hour, zoneId)
        }
        return rawDueDateText
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.replace(leadingDuePrefixRegex, "")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    fun formatDueDate(millis: Long, use24Hour: Boolean, zoneId: ZoneId = ZoneId.systemDefault()): String {
        val zdt = Instant.ofEpochMilli(millis).atZone(zoneId)
        val day = zdt.dayOfMonth
        val month = DateTimeFormatter.ofPattern("MMM", Locale.getDefault()).format(zdt)
        val timePattern = if (use24Hour) "HH:mm" else "h:mm a"
        val timeText = DateTimeFormatter.ofPattern(timePattern, Locale.getDefault()).format(zdt)
        return "$day${ordinalSuffix(day)} $month $timeText"
    }

    fun formatFullDateTime(millis: Long, use24Hour: Boolean, zoneId: ZoneId = ZoneId.systemDefault()): String {
        val pattern = if (use24Hour) "EEE, d MMM · HH:mm" else "EEE, d MMM · h:mm a"
        return DateTimeFormatter.ofPattern(pattern, Locale.getDefault())
            .withZone(zoneId)
            .format(Instant.ofEpochMilli(millis))
    }
}
