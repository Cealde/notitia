package com.notitia.app.ui.theme

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.runtime.staticCompositionLocalOf
import com.notitia.app.data.preferences.TimeFormatMode
import java.time.Instant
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
        val pattern = if (use24Hour) "dd/MM/yy  HH:mm" else "dd/MM/yy  h:mm a"
        return DateTimeFormatter.ofPattern(pattern, Locale.getDefault())
            .withZone(zoneId)
            .format(Instant.ofEpochMilli(millis))
    }

    fun formatDueDate(millis: Long, use24Hour: Boolean, zoneId: ZoneId = ZoneId.systemDefault()): String {
        val pattern = if (use24Hour) "d MMM, HH:mm" else "d MMM, h:mm a"
        return DateTimeFormatter.ofPattern(pattern, Locale.getDefault())
            .withZone(zoneId)
            .format(Instant.ofEpochMilli(millis))
    }

    fun formatFullDateTime(millis: Long, use24Hour: Boolean, zoneId: ZoneId = ZoneId.systemDefault()): String {
        val pattern = if (use24Hour) "EEE, d MMM · HH:mm" else "EEE, d MMM · h:mm a"
        return DateTimeFormatter.ofPattern(pattern, Locale.getDefault())
            .withZone(zoneId)
            .format(Instant.ofEpochMilli(millis))
    }
}
