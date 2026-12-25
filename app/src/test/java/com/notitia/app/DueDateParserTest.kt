package com.notitia.app

import com.notitia.app.domain.classifier.DueDateParser
import com.notitia.app.domain.reminder.DeadlineReminderScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class DueDateParserTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    // Tuesday 22 Dec 2026, 10:00 AM
    private val refMillis = ZonedDateTime.of(2026, 12, 22, 10, 0, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun parsesTomorrowWithExplicitTimeAndCalculates12HourAlert() {
        val parsed = DueDateParser.parse("Submit DAA assignment tomorrow by 6 pm", refMillis, zone)
        assertNotNull(parsed)
        val dueZdt = Instant.ofEpochMilli(parsed!!.dueAtMillis).atZone(zone)
        assertEquals(2026, dueZdt.year)
        assertEquals(12, dueZdt.monthValue)
        assertEquals(23, dueZdt.dayOfMonth)
        assertEquals(18, dueZdt.hour)
        assertEquals(0, dueZdt.minute)

        val alertZdt = Instant.ofEpochMilli(parsed.dueAtMillis - DeadlineReminderScheduler.LEAD_TIME_MILLIS).atZone(zone)
        assertEquals(23, alertZdt.dayOfMonth)
        assertEquals(6, alertZdt.hour)
    }

    @Test
    fun parsesExplicitDdMmDate() {
        val parsed = DueDateParser.parse("Upload lab record on Canvas by 28/12/2026", refMillis, zone)
        assertNotNull(parsed)
        val dueZdt = Instant.ofEpochMilli(parsed!!.dueAtMillis).atZone(zone)
        assertEquals(2026, dueZdt.year)
        assertEquals(12, dueZdt.monthValue)
        assertEquals(28, dueZdt.dayOfMonth)
        assertEquals(23, dueZdt.hour)
        assertEquals(59, dueZdt.minute)
    }

    @Test
    fun parsesWeekdayToNextOccurrence() {
        val parsed = DueDateParser.parse("Assignment deadline Friday", refMillis, zone)
        assertNotNull(parsed)
        val dueZdt = Instant.ofEpochMilli(parsed!!.dueAtMillis).atZone(zone)
        assertEquals(25, dueZdt.dayOfMonth)
    }

    @Test
    fun parsesMonthNameAndTimeInSubmissionExtension() {
        val parsed = DueDateParser.parse("Submission extended to 28 Dec 5 pm", refMillis, zone)
        assertNotNull(parsed)
        val dueZdt = Instant.ofEpochMilli(parsed!!.dueAtMillis).atZone(zone)
        assertEquals(2026, dueZdt.year)
        assertEquals(12, dueZdt.monthValue)
        assertEquals(28, dueZdt.dayOfMonth)
        assertEquals(17, dueZdt.hour)
        assertEquals(0, dueZdt.minute)
    }

    @Test
    fun parsesDayAfterTomorrowRelativeToReference() {
        val parsed = DueDateParser.parse("Submit OS record day after tomorrow by 4 pm", refMillis, zone)
        assertNotNull(parsed)
        val dueZdt = Instant.ofEpochMilli(parsed!!.dueAtMillis).atZone(zone)
        assertEquals(2026, dueZdt.year)
        assertEquals(12, dueZdt.monthValue)
        assertEquals(24, dueZdt.dayOfMonth)
        assertEquals(16, dueZdt.hour)
    }

    @Test
    fun parsesOrdinalDatesAdvancingToNextMonthIfPassed() {
        // refMillis is Wednesday 23 Dec 2026
        val sameMonth = DueDateParser.parse("Classes on 26th", refMillis, zone)
        assertNotNull(sameMonth)
        val sameZdt = Instant.ofEpochMilli(sameMonth!!.dueAtMillis).atZone(zone)
        assertEquals(2026, sameZdt.year)
        assertEquals(12, sameZdt.monthValue)
        assertEquals(26, sameZdt.dayOfMonth)

        val nextMonth = DueDateParser.parse("Classes on 2nd", refMillis, zone)
        assertNotNull(nextMonth)
        val nextZdt = Instant.ofEpochMilli(nextMonth!!.dueAtMillis).atZone(zone)
        assertEquals(2027, nextZdt.year)
        assertEquals(1, nextZdt.monthValue)
        assertEquals(2, nextZdt.dayOfMonth)
    }
}
