package com.notitia.app.domain.classifier

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

data class ParsedDueDate(
    val displayText: String,
    val dueAtMillis: Long
)

object DueDateParser {
    private val monthPattern =
        "(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)"

    private val dueTokenRegex = Regex(
        """\b((?:the\s+)?day\s+after(?:\s+(?:tomorrow|tomm|tomo|tmrw|tmw))?|today|tomorrow|tomm|tommrw|tomo|tmrw|tmw|tonight|monday|tuesday|wednesday|thursday|friday|saturday|sunday|(?:by|at|before|till|until|to)\s+\d{1,2}(?::\d{2})?\s*(?:am|pm)?|\d{1,2}(?::\d{2})?\s*(?:am|pm)|\d{1,2}[/-]\d{1,2}(?:[/-]\d{2,4})?|\d{1,2}(?:st|nd|rd|th)?\s+$monthPattern(?:\s+\d{4})?|$monthPattern\s+\d{1,2}(?:st|nd|rd|th)?(?:\s+\d{4})?|([1-9]|[12]\d|3[01])(?:st|nd|rd|th)(?!\s*(?:hr|hrs|hour|hours|period|periods|p)\b))\b""",
        RegexOption.IGNORE_CASE
    )

    private val explicitDateRegex = Regex(
        """\b(\d{1,2})[/-](\d{1,2})(?:[/-](\d{2,4}))?\b"""
    )

    private val dayMonthNameRegex = Regex(
        """\b(\d{1,2})(?:st|nd|rd|th)?\s+($monthPattern)(?:\s+(\d{4}))?\b""",
        RegexOption.IGNORE_CASE
    )

    private val monthNameDayRegex = Regex(
        """\b($monthPattern)\s+(\d{1,2})(?:st|nd|rd|th)?(?:\s+(\d{4}))?\b""",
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

    private val explicitTimeRegex = Regex(
        """\b(?:(?:by|at|before|till|until|to)\s+)?(\d{1,2})(?::(\d{2}))?\s*(am|pm)\b|\b(?:by|at|before|till|until)\s+(\d{1,2}):(\d{2})\b""",
        RegexOption.IGNORE_CASE
    )

    fun extractDueDateText(text: String): String? {
        val matches = dueTokenRegex.findAll(text).map { it.value.trim() }.toList()
        if (matches.isEmpty()) return null
        return matches.distinct().joinToString(" ")
    }

    fun parse(
        text: String,
        referenceTimestampMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ParsedDueDate? {
        val extracted = extractDueDateText(text) ?: return null
        val refZdt = Instant.ofEpochMilli(referenceTimestampMillis).atZone(zoneId)
        val refDate = refZdt.toLocalDate()
        val lower = text.lowercase()

        var resolvedDate: LocalDate? = null

        val explicitDateMatch = explicitDateRegex.find(text)
        if (explicitDateMatch != null) {
            val day = explicitDateMatch.groupValues[1].toIntOrNull()
            val month = explicitDateMatch.groupValues[2].toIntOrNull()
            val yearRaw = explicitDateMatch.groupValues[3]
            if (day != null && month != null && day in 1..31 && month in 1..12) {
                val year = when {
                    yearRaw.isBlank() -> refDate.year
                    yearRaw.length == 2 -> 2000 + (yearRaw.toIntOrNull() ?: refDate.year % 100)
                    else -> yearRaw.toIntOrNull() ?: refDate.year
                }
                resolvedDate = runCatching {
                    val candidate = LocalDate.of(year, month, day)
                    if (yearRaw.isBlank() && candidate.isBefore(refDate.minusDays(7))) {
                        candidate.plusYears(1)
                    } else {
                        candidate
                    }
                }.getOrNull()
            }
        }

        if (resolvedDate == null) {
            val dmMatch = dayMonthNameRegex.find(text)
            val mdMatch = if (dmMatch == null) monthNameDayRegex.find(text) else null
            if (dmMatch != null) {
                val day = dmMatch.groupValues[1].toIntOrNull()
                val month = parseMonth(dmMatch.groupValues[2])
                val year = dmMatch.groupValues[3].toIntOrNull()
                resolvedDate = buildMonthNameDate(day, month, year, refDate)
            } else if (mdMatch != null) {
                val month = parseMonth(mdMatch.groupValues[1])
                val day = mdMatch.groupValues[2].toIntOrNull()
                val year = mdMatch.groupValues[3].toIntOrNull()
                resolvedDate = buildMonthNameDate(day, month, year, refDate)
            }
        }

        if (resolvedDate == null) {
            resolvedDate = when {
                Regex("""\b(?:the\s+)?day\s+after(?:\s+(?:tomorrow|tomm|tomo|tmrw|tmw))?\b""").containsMatchIn(lower) -> refDate.plusDays(2)
                Regex("""\b(tomorrow|tomm|tommrw|tomo|tmrw|tmw)\b""").containsMatchIn(lower) -> refDate.plusDays(1)
                Regex("""\b(today|tonight)\b""").containsMatchIn(lower) -> refDate
                else -> {
                    val weekday = parseWeekday(lower)
                    weekday?.let { refDate.with(TemporalAdjusters.next(it)) }
                }
            }
        }

        if (resolvedDate == null) {
            val ordinalDay = standaloneOrdinalDayRegex.find(text)?.groupValues?.get(1)?.toIntOrNull()
                ?: onBareDayRegex.find(text)?.groupValues?.get(1)?.toIntOrNull()
            if (ordinalDay != null) {
                resolvedDate = resolveDayOfMonthUpcoming(ordinalDay, refDate)
            }
        }

        val timeMatch = explicitTimeRegex.find(text)
        var resolvedTime: LocalTime? = null
        if (timeMatch != null) {
            val hourStr = timeMatch.groupValues[1].ifBlank { timeMatch.groupValues[4] }
            val minStr = timeMatch.groupValues[2].ifBlank { timeMatch.groupValues[5] }
            val amPm = timeMatch.groupValues[3].lowercase()
            val rawHour = hourStr.toIntOrNull()
            val minute = minStr.toIntOrNull() ?: 0
            if (rawHour != null && minute in 0..59) {
                val hour24 = when {
                    amPm == "am" -> if (rawHour == 12) 0 else rawHour.coerceIn(0, 23)
                    amPm == "pm" -> if (rawHour == 12) 12 else (rawHour + 12).coerceIn(0, 23)
                    rawHour in 0..23 -> rawHour
                    else -> null
                }
                if (hour24 != null) {
                    resolvedTime = LocalTime.of(hour24, minute)
                }
            }
        }

        if (resolvedTime == null) {
            resolvedTime = if (Regex("""\btonight\b""").containsMatchIn(lower)) {
                LocalTime.of(21, 0)
            } else {
                LocalTime.of(23, 59)
            }
        }

        val finalDate = resolvedDate ?: run {
            val candidate = ZonedDateTime.of(refDate, resolvedTime, zoneId)
            if (candidate.isBefore(refZdt)) refDate.plusDays(1) else refDate
        }

        val dueZdt = ZonedDateTime.of(finalDate, resolvedTime, zoneId)
        return ParsedDueDate(
            displayText = extracted,
            dueAtMillis = dueZdt.toInstant().toEpochMilli()
        )
    }

    fun resolveDayOfMonthUpcoming(dayOfMonth: Int, refDate: LocalDate): LocalDate? {
        if (dayOfMonth !in 1..31) return null
        var ym = java.time.YearMonth.from(refDate)
        repeat(14) {
            if (dayOfMonth <= ym.lengthOfMonth()) {
                val candidate = ym.atDay(dayOfMonth)
                if (!candidate.isBefore(refDate)) {
                    return candidate
                }
            }
            ym = ym.plusMonths(1)
        }
        return null
    }

    private fun buildMonthNameDate(
        day: Int?,
        month: Month?,
        explicitYear: Int?,
        refDate: LocalDate
    ): LocalDate? {
        if (day == null || month == null || day !in 1..31) return null
        val year = explicitYear ?: refDate.year
        return runCatching {
            val candidate = LocalDate.of(year, month, day)
            if (explicitYear == null && candidate.isBefore(refDate.minusDays(7))) {
                candidate.plusYears(1)
            } else {
                candidate
            }
        }.getOrNull()
    }

    private fun parseMonth(token: String): Month? = when (token.lowercase().take(3)) {
        "jan" -> Month.JANUARY
        "feb" -> Month.FEBRUARY
        "mar" -> Month.MARCH
        "apr" -> Month.APRIL
        "may" -> Month.MAY
        "jun" -> Month.JUNE
        "jul" -> Month.JULY
        "aug" -> Month.AUGUST
        "sep" -> Month.SEPTEMBER
        "oct" -> Month.OCTOBER
        "nov" -> Month.NOVEMBER
        "dec" -> Month.DECEMBER
        else -> null
    }

    private fun parseWeekday(lower: String): DayOfWeek? = when {
        Regex("""\bmonday\b""").containsMatchIn(lower) -> DayOfWeek.MONDAY
        Regex("""\btuesday\b""").containsMatchIn(lower) -> DayOfWeek.TUESDAY
        Regex("""\bwednesday\b""").containsMatchIn(lower) -> DayOfWeek.WEDNESDAY
        Regex("""\bthursday\b""").containsMatchIn(lower) -> DayOfWeek.THURSDAY
        Regex("""\bfriday\b""").containsMatchIn(lower) -> DayOfWeek.FRIDAY
        Regex("""\bsaturday\b""").containsMatchIn(lower) -> DayOfWeek.SATURDAY
        Regex("""\bsunday\b""").containsMatchIn(lower) -> DayOfWeek.SUNDAY
        else -> null
    }
}
