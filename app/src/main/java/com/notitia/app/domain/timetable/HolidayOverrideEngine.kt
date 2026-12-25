package com.notitia.app.domain.timetable

import com.notitia.app.data.local.HolidayOverrideDao
import com.notitia.app.data.local.HolidayOverrideEntity
import com.notitia.app.data.local.MessageEntity
import com.notitia.app.data.preferences.CseBatch
import com.notitia.app.domain.classifier.DueDateParser
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

class HolidayOverrideEngine(
    private val holidayOverrideDao: HolidayOverrideDao,
    private val zoneId: ZoneId = ZoneId.systemDefault()
) {
    private val templateDayRegex = Regex(
        """\b(monday|mon|tuesday|tue|wednesday|wed|thursday|thu|friday|fri)(?:'s)?\s+(?:time\s*table|timetable|tt|schedule|order)\b""",
        RegexOption.IGNORE_CASE
    )

    private val standaloneOrdinalDayRegex = Regex(
        """\b([1-9]|[12]\d|3[01])(?:st|nd|rd|th)(?!\s*(?:hr|hrs|hour|hours|period|periods|p)\b)\b""",
        RegexOption.IGNORE_CASE
    )

    private val onBareDayRegex = Regex(
        """\bon\s+(?:the\s+)?([1-9]|[12]\d|3[01])\b(?!\s*(?:hr|hrs|hour|hours|period|periods|p|am|pm|:|\.|/|-)\b)""",
        RegexOption.IGNORE_CASE
    )

    suspend fun processNoHolidayMessage(
        message: MessageEntity,
        batchId: String = message.batchId,
        applyUniversalToAllBatches: Boolean = true
    ): LocalDate {
        val targetDate = resolveTargetDate(message.text, message.timestamp)
        val explicitTemplate = extractTemplateDayKey(message.text)
        val isWeekend = targetDate.dayOfWeek == DayOfWeek.SATURDAY || targetDate.dayOfWeek == DayOfWeek.SUNDAY
        // Default weekend working days to Friday timetable if no specific day's timetable was named
        val templateKey = explicitTemplate ?: if (isWeekend) "FRI" else null

        val targetBatches = if (applyUniversalToAllBatches) {
            CseBatch.entries.map { it.id }
        } else {
            listOf(batchId)
        }
        targetBatches.forEach { bId ->
            holidayOverrideDao.insert(
                HolidayOverrideEntity(
                    dateIso = targetDate.toString(),
                    isHoliday = false,
                    title = null,
                    timetableTemplateDayKey = templateKey,
                    sourceMessageId = message.id,
                    createdAt = message.timestamp,
                    batchId = bId
                )
            )
        }
        return targetDate
    }

    suspend fun processHolidayMessage(
        message: MessageEntity,
        batchId: String = message.batchId,
        applyUniversalToAllBatches: Boolean = true
    ): LocalDate {
        val targetDate = resolveTargetDate(message.text, message.timestamp)
        val targetBatches = if (applyUniversalToAllBatches) {
            CseBatch.entries.map { it.id }
        } else {
            listOf(batchId)
        }
        targetBatches.forEach { bId ->
            holidayOverrideDao.insert(
                HolidayOverrideEntity(
                    dateIso = targetDate.toString(),
                    isHoliday = true,
                    title = "Holiday",
                    timetableTemplateDayKey = null,
                    sourceMessageId = message.id,
                    createdAt = message.timestamp,
                    batchId = bId
                )
            )
        }
        return targetDate
    }

    fun extractTemplateDayKey(text: String): String? {
        val match = templateDayRegex.find(text) ?: return null
        return when (match.groupValues[1].lowercase().take(3)) {
            "mon" -> "MON"
            "tue" -> "TUE"
            "wed" -> "WED"
            "thu" -> "THU"
            "fri" -> "FRI"
            else -> null
        }
    }

    fun resolveTargetDate(text: String, timestampMillis: Long): LocalDate {
        val messageDate = Instant.ofEpochMilli(timestampMillis).atZone(zoneId).toLocalDate()
        // Strip "<weekday> timetable" phrase before parsing the target date so
        // "No holiday next Saturday, Friday timetable" resolves to Saturday (not Friday).
        val textWithoutTemplate = templateDayRegex.replace(text, " ")
        val lower = textWithoutTemplate.lowercase()

        if (Regex("""\b(?:the\s+)?day\s+after(?:\s+(?:tomorrow|tomm|tommrw|tomo|tmrw|tmw))?\b""").containsMatchIn(lower)) {
            return messageDate.plusDays(2)
        }
        if (Regex("""\b(tomorrow|tomm|tommrw|tomo|tmrw|tmw)\b""").containsMatchIn(lower)) {
            return messageDate.plusDays(1)
        }
        if (Regex("""\btoday\b""").containsMatchIn(lower)) {
            return messageDate
        }

        // Check explicit calendar date (e.g., "Saturday, 19 December 2026") BEFORE bare weekday fallback
        val parsedMonthOrNumeric = DueDateParser.parse(
            textWithoutTemplate.replace(
                Regex("""\b(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\b""", RegexOption.IGNORE_CASE),
                " "
            ),
            timestampMillis,
            zoneId
        )
        if (parsedMonthOrNumeric != null) {
            return Instant.ofEpochMilli(parsedMonthOrNumeric.dueAtMillis).atZone(zoneId).toLocalDate()
        }

        val weekday = when {
            Regex("""\bmonday\b""").containsMatchIn(lower) -> DayOfWeek.MONDAY
            Regex("""\btuesday\b""").containsMatchIn(lower) -> DayOfWeek.TUESDAY
            Regex("""\bwednesday\b""").containsMatchIn(lower) -> DayOfWeek.WEDNESDAY
            Regex("""\bthursday\b""").containsMatchIn(lower) -> DayOfWeek.THURSDAY
            Regex("""\bfriday\b""").containsMatchIn(lower) -> DayOfWeek.FRIDAY
            Regex("""\bsaturday\b""").containsMatchIn(lower) -> DayOfWeek.SATURDAY
            Regex("""\bsunday\b""").containsMatchIn(lower) -> DayOfWeek.SUNDAY
            else -> null
        }

        if (weekday != null) {
            return messageDate.with(TemporalAdjusters.next(weekday))
        }

        val ordinalDay = standaloneOrdinalDayRegex.find(textWithoutTemplate)?.groupValues?.get(1)?.toIntOrNull()
            ?: onBareDayRegex.find(textWithoutTemplate)?.groupValues?.get(1)?.toIntOrNull()
        if (ordinalDay != null) {
            DueDateParser.resolveDayOfMonthUpcoming(ordinalDay, messageDate)?.let { return it }
        }

        return messageDate
    }
}
