package com.notitia.app.domain.timetable

import java.time.DayOfWeek
import java.time.LocalDate

data class HolidayInfo(
    val date: LocalDate,
    val title: String
)

object AcademicCalendar {
    // From Academic Calendar: Even Semester (November 2026 - April 2027)
    // Short Vacation starts 24-Dec-2026; Classes resume 04-Jan-2027
    private val shortVacationStart: LocalDate = LocalDate.of(2026, 12, 24)
    private val classesResumeDate: LocalDate = LocalDate.of(2027, 1, 4)

    // Saturdays explicitly marked as Instructional Working Days (or Amritakalotsavam WD) in PDF
    private val instructionalWorkingSaturdays: Set<LocalDate> = setOf(
        LocalDate.of(2026, 12, 19),
        LocalDate.of(2027, 1, 16),
        LocalDate.of(2027, 1, 30),
        LocalDate.of(2027, 2, 6),
        LocalDate.of(2027, 2, 20)
    )

    private val namedHolidays: Map<LocalDate, String> = mapOf(
        LocalDate.of(2026, 12, 5) to "Non-Instructional Day",
        LocalDate.of(2026, 12, 24) to "Short Vacation",
        LocalDate.of(2026, 12, 25) to "Christmas",
        LocalDate.of(2027, 1, 2) to "Mannam Jayanthi",
        LocalDate.of(2027, 1, 9) to "Sports Holiday",
        LocalDate.of(2027, 1, 26) to "Republic Day",
        LocalDate.of(2027, 3, 6) to "Maha Shivaratri",
        LocalDate.of(2027, 3, 10) to "Id-ul-Fitr (Ramzan)",
        LocalDate.of(2027, 3, 25) to "Maundy Thursday",
        LocalDate.of(2027, 3, 26) to "Good Friday",
        LocalDate.of(2027, 3, 28) to "Easter",
        LocalDate.of(2027, 4, 14) to "Dr B R Ambedkar Jayanthi",
        LocalDate.of(2027, 4, 15) to "Vishu",
        LocalDate.of(2027, 5, 1) to "May Day"
    )

    fun getHoliday(
        date: LocalDate,
        overriddenDates: Set<String> = emptySet(),
        addedHolidays: Map<String, String> = emptyMap()
    ): HolidayInfo? {
        val dateStr = date.toString()
        if (dateStr in overriddenDates) {
            return null
        }

        addedHolidays[dateStr]?.let { customTitle ->
            return HolidayInfo(date, customTitle)
        }

        if (date in instructionalWorkingSaturdays) {
            return null
        }

        namedHolidays[date]?.let { return HolidayInfo(date, it) }

        if (!date.isBefore(shortVacationStart) && date.isBefore(classesResumeDate)) {
            return HolidayInfo(date, "Short Vacation")
        }

        if (date.dayOfWeek == DayOfWeek.SUNDAY) {
            return HolidayInfo(date, "Sunday")
        }

        if (date.dayOfWeek == DayOfWeek.SATURDAY) {
            return HolidayInfo(date, "Saturday Off")
        }

        return null
    }

    fun isHoliday(
        date: LocalDate,
        overriddenDates: Set<String> = emptySet(),
        addedHolidays: Map<String, String> = emptyMap()
    ): Boolean = getHoliday(date, overriddenDates, addedHolidays) != null
}
