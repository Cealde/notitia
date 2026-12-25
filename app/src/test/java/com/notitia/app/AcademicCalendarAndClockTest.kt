package com.notitia.app

import com.notitia.app.data.local.HolidayOverrideDao
import com.notitia.app.data.local.HolidayOverrideEntity
import com.notitia.app.data.local.MessageCategory
import com.notitia.app.data.local.MessageEntity
import com.notitia.app.data.local.TimetableSlotEntity
import com.notitia.app.data.timetable.TimetableHeaderMetadata
import com.notitia.app.domain.timetable.AcademicCalendar
import com.notitia.app.domain.timetable.HolidayOverrideEngine
import com.notitia.app.domain.timetable.TimetableClockHelper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class AcademicCalendarAndClockTest {

    @Test
    fun shortVacationRangeAndPdfHolidaysAreDetectedCorrectly() {
        assertNull(AcademicCalendar.getHoliday(LocalDate.of(2026, 12, 23)))

        // Short Vacation range: 24 Dec 2026 -> 03 Jan 2027 inclusive
        assertNotNull(AcademicCalendar.getHoliday(LocalDate.of(2026, 12, 24)))
        assertEquals("Christmas", AcademicCalendar.getHoliday(LocalDate.of(2026, 12, 25))?.title)
        assertTrue(AcademicCalendar.isHoliday(LocalDate.of(2026, 12, 28)))
        assertTrue(AcademicCalendar.isHoliday(LocalDate.of(2026, 12, 31)))
        assertTrue(AcademicCalendar.isHoliday(LocalDate.of(2027, 1, 1)))
        assertEquals("Mannam Jayanthi", AcademicCalendar.getHoliday(LocalDate.of(2027, 1, 2))?.title)
        assertTrue(AcademicCalendar.isHoliday(LocalDate.of(2027, 1, 3)))

        // Vacation concludes 04 Jan 2027
        assertFalse(AcademicCalendar.isHoliday(LocalDate.of(2027, 1, 4)))

        // Other PDF weekday holidays
        assertEquals("Republic Day", AcademicCalendar.getHoliday(LocalDate.of(2027, 1, 26))?.title)
        assertEquals("Id-ul-Fitr (Ramzan)", AcademicCalendar.getHoliday(LocalDate.of(2027, 3, 10))?.title)
        assertEquals("Maundy Thursday", AcademicCalendar.getHoliday(LocalDate.of(2027, 3, 25))?.title)
        assertEquals("Good Friday", AcademicCalendar.getHoliday(LocalDate.of(2027, 3, 26))?.title)
        assertEquals("Dr B R Ambedkar Jayanthi", AcademicCalendar.getHoliday(LocalDate.of(2027, 4, 14))?.title)
        assertEquals("Vishu", AcademicCalendar.getHoliday(LocalDate.of(2027, 4, 15))?.title)

        // Non-Instructional WD (05 Dec 2026) is NOT a working day (holiday),
        // Instructional WDs (19 Dec 2026, 16 Jan 2027, 30 Jan 2027, 06 Feb 2027) ARE working days (not holidays)
        assertTrue(AcademicCalendar.isHoliday(LocalDate.of(2026, 12, 5)))
        assertFalse(AcademicCalendar.isHoliday(LocalDate.of(2026, 12, 19)))
        assertFalse(AcademicCalendar.isHoliday(LocalDate.of(2027, 1, 16)))
        assertFalse(AcademicCalendar.isHoliday(LocalDate.of(2027, 1, 30)))
        assertFalse(AcademicCalendar.isHoliday(LocalDate.of(2027, 2, 6)))
    }

    @Test
    fun liveClockHelperComputesProgressAndNextHour() {
        val periods = TimetableHeaderMetadata.defaultPeriods()
        val wedSlots = listOf(
            TimetableSlotEntity(id = 1L, dayOfWeek = "WED", startPeriod = 1, span = 2, subjectCode = "23CSE401", title = "Fundamentals of AI", room = "S304A", colorHex = "#F5B88C"),
            TimetableSlotEntity(id = 2L, dayOfWeek = "WED", startPeriod = 3, span = 1, subjectCode = "FREE_ELECTIVE", title = "Free Elective", room = "", colorHex = "#667199"),
            TimetableSlotEntity(id = 3L, dayOfWeek = "WED", startPeriod = 6, span = 1, subjectCode = "23MAT216", title = "23MAT216", room = "", colorHex = "#7ED932")
        )

        // 09:50 on Wednesday 23 Dec 2026 -> 50 min into 100 min (9:00..10:40) span-2 AI class = 50%
        val midAi = TimetableClockHelper.computeLiveProgress(
            todayDate = LocalDate.of(2026, 12, 23),
            nowTime = LocalTime.of(9, 50),
            periods = periods,
            todaySlots = wedSlots,
            selectedElective = null,
            todayDayKey = "WED"
        )
        assertEquals(1L, midAi.activeSlotId)
        assertEquals(setOf(1, 2), midAi.activePeriodNumbers)
        assertEquals(0.5f, midAi.progressFraction, 0.02f)
        assertEquals(50, midAi.minutesRemaining)
        assertTrue(midAi.nextHourLabel.contains("P3"))

        // Afternoon 1:45 PM (13:45) inside Period 6 (13:20..14:10)
        val afternoon = TimetableClockHelper.computeLiveProgress(
            todayDate = LocalDate.of(2026, 12, 23),
            nowTime = LocalTime.of(13, 45),
            periods = periods,
            todaySlots = wedSlots,
            selectedElective = null,
            todayDayKey = "WED"
        )
        assertEquals(3L, afternoon.activeSlotId)
        assertEquals(0.5f, afternoon.progressFraction, 0.02f)

        // Holiday on 24 Dec 2026
        val holidayState = TimetableClockHelper.computeLiveProgress(
            todayDate = LocalDate.of(2026, 12, 24),
            nowTime = LocalTime.of(10, 0),
            periods = periods,
            todaySlots = wedSlots,
            selectedElective = null,
            todayDayKey = "THU"
        )
        assertTrue(holidayState.isHoliday)
        assertTrue(holidayState.headline.contains("Short Vacation"))
    }

    @Test
    fun noHolidayMessagesRemoveHolidaysForNextSaturdayAndTomorrow() = runTest {
        val zone = ZoneId.of("Asia/Kolkata")
        val fakeDao = FakeHolidayOverrideDao()
        val engine = HolidayOverrideEngine(fakeDao, zone)

        // Wednesday 23 Dec 2026
        val wedTs = ZonedDateTime.of(2026, 12, 23, 19, 0, 0, 0, zone).toInstant().toEpochMilli()

        val satMsg = MessageEntity(
            id = 1L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "No holiday next Saturday, class is on",
            timestamp = wedTs,
            category = MessageCategory.NO_HOLIDAY,
            dedupHash = "nh1"
        )
        val satDate = engine.processNoHolidayMessage(satMsg)
        assertEquals(LocalDate.of(2026, 12, 26), satDate)

        val tmrwMsg = MessageEntity(
            id = 2L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "There is class tomorrow",
            timestamp = wedTs,
            category = MessageCategory.NO_HOLIDAY,
            dedupHash = "nh2"
        )
        val tmrwDate = engine.processNoHolidayMessage(tmrwMsg)
        assertEquals(LocalDate.of(2026, 12, 24), tmrwDate)

        val overridden = fakeDao.getAllSnapshot().map { it.dateIso }.toSet()
        assertFalse(AcademicCalendar.isHoliday(LocalDate.of(2026, 12, 26), overridden))
        assertFalse(AcademicCalendar.isHoliday(LocalDate.of(2026, 12, 24), overridden))
        // Un-overridden Christmas remains a holiday
        assertTrue(AcademicCalendar.isHoliday(LocalDate.of(2026, 12, 25), overridden))
    }

    @Test
    fun holidayMessagesAddHolidayForTomorrowAndDayAfter() = runTest {
        val zone = ZoneId.of("Asia/Kolkata")
        val fakeDao = FakeHolidayOverrideDao()
        val engine = HolidayOverrideEngine(fakeDao, zone)

        // Monday 4 Jan 2027 (regular working week)
        val monTs = ZonedDateTime.of(2027, 1, 4, 18, 0, 0, 0, zone).toInstant().toEpochMilli()
        val holidayMsg = MessageEntity(
            id = 3L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "No classes day after tomorrow",
            timestamp = monTs,
            category = MessageCategory.HOLIDAY,
            dedupHash = "h1"
        )

        val date = engine.processHolidayMessage(holidayMsg)
        assertEquals(LocalDate.of(2027, 1, 6), date)

        val all = fakeDao.getAllSnapshot()
        val removed = all.filter { !it.isHoliday }.map { it.dateIso }.toSet()
        val added = all.filter { it.isHoliday }.associate { it.dateIso to (it.title ?: "Holiday") }
        assertTrue(AcademicCalendar.isHoliday(LocalDate.of(2027, 1, 6), removed, added))
        assertEquals("Holiday", AcademicCalendar.getHoliday(LocalDate.of(2027, 1, 6), removed, added)?.title)
    }

    @Test
    fun workingDayOverridesCaptureTimetableTemplateAndOrdinalDates() = runTest {
        val zone = ZoneId.of("Asia/Kolkata")
        val fakeDao = FakeHolidayOverrideDao()
        val engine = HolidayOverrideEngine(fakeDao, zone)

        // Wednesday 23 Dec 2026
        val wedTs = ZonedDateTime.of(2026, 12, 23, 19, 0, 0, 0, zone).toInstant().toEpochMilli()

        val satMondayTimetable = MessageEntity(
            id = 10L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "Classes on 26th following Monday timetable",
            timestamp = wedTs,
            category = MessageCategory.NO_HOLIDAY,
            dedupHash = "ord1"
        )
        assertEquals(LocalDate.of(2026, 12, 26), engine.processNoHolidayMessage(satMondayTimetable))

        val janSecond = MessageEntity(
            id = 11L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "There are classes on 2nd",
            timestamp = wedTs,
            category = MessageCategory.NO_HOLIDAY,
            dedupHash = "ord2"
        )
        assertEquals(LocalDate.of(2027, 1, 2), engine.processNoHolidayMessage(janSecond))

        val snapshot = fakeDao.getAllSnapshot().associateBy { it.dateIso }
        assertEquals("MON", snapshot["2026-12-26"]?.timetableTemplateDayKey)
        assertEquals("FRI", snapshot["2027-01-02"]?.timetableTemplateDayKey)
        assertFalse(AcademicCalendar.isHoliday(LocalDate.of(2026, 12, 26), snapshot.keys))
    }
}

private class FakeHolidayOverrideDao : HolidayOverrideDao {
    private val map = linkedMapOf<String, HolidayOverrideEntity>()
    private val flow = MutableStateFlow<List<HolidayOverrideEntity>>(emptyList())

    override fun observeAll(): Flow<List<HolidayOverrideEntity>> = flow
    override suspend fun getAllSnapshot(): List<HolidayOverrideEntity> = map.values.toList()
    override suspend fun insert(override: HolidayOverrideEntity) {
        map[override.dateIso] = override
        flow.value = map.values.toList()
    }
    override suspend fun deleteByBatchAndDate(batchId: String, dateIso: String) {
        map.entries.removeAll { it.value.batchId == batchId && it.value.dateIso == dateIso }
        flow.value = map.values.toList()
    }
    override suspend fun deleteByDate(dateIso: String) {
        map.remove(dateIso)
        flow.value = map.values.toList()
    }
    override suspend fun deleteBySourceMessageId(messageId: Long) {
        map.entries.removeAll { it.value.sourceMessageId == messageId }
        flow.value = map.values.toList()
    }
}
