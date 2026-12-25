package com.notitia.app

import com.notitia.app.data.local.ClassCancellationDao
import com.notitia.app.data.local.ClassCancellationEntity
import com.notitia.app.data.local.DateSlotOverrideDao
import com.notitia.app.data.local.DateSlotOverrideEntity
import com.notitia.app.data.local.HolidayOverrideDao
import com.notitia.app.data.local.HolidayOverrideEntity
import com.notitia.app.data.local.MessageCategory
import com.notitia.app.data.local.MessageEntity
import com.notitia.app.data.local.TimetableDao
import com.notitia.app.data.local.TimetableSlotEntity
import com.notitia.app.data.timetable.TimetableDocumentJson
import com.notitia.app.domain.classifier.RuleBasedMessageClassifier
import com.notitia.app.domain.timetable.HolidayOverrideEngine
import com.notitia.app.domain.timetable.TimetableCancellationEngine
import com.notitia.app.domain.timetable.TimetableOverrideResolver
import com.notitia.app.domain.timetable.TimetableReplacementEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime

class RealChatAndScreenshotEdgeCasesTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    private val json = Json { ignoreUnknownKeys = true }
    private val classifier = RuleBasedMessageClassifier(zone)

    private fun loadDefaultSlots(): List<TimetableSlotEntity> {
        val candidates = listOf(
            File("src/main/assets/default_timetable.json"),
            File("app/src/main/assets/default_timetable.json")
        )
        val file = candidates.first { it.exists() }
        return json.decodeFromString<TimetableDocumentJson>(file.readText()).toEntities()
    }

    @Test
    fun fullSaturdayWorkingDaySequenceFromScreenshotWorksEndToEnd() = runTest {
        val slots = loadDefaultSlots()
        val timetableDao = FakeRealTimetableDao(slots)
        val overrideDao = FakeRealOverrideDao()
        val cancelDao = FakeRealCancelDao()
        val holidayDao = FakeRealHolidayDao()

        val cancelEngine = TimetableCancellationEngine(timetableDao, cancelDao, zone, overrideDao)
        val replaceEngine = TimetableReplacementEngine(timetableDao, overrideDao, cancelDao, zone)
        val holidayEngine = HolidayOverrideEngine(holidayDao, zone)

        // Suppose today is Monday Dec 7, 2026 at 9:15 AM (before P3-4 OS Lab; upcoming Saturday = Dec 12, 2026)
        val baseTs = ZonedDateTime.of(2026, 12, 7, 9, 15, 0, 0, zone).toInstant().toEpochMilli()
        val satIso = "2026-12-12"
        val todayIso = "2026-12-07"
        var msgId = 1L

        suspend fun feedMessage(text: String, offsetMins: Long) {
            val ts = baseTs + offsetMins * 60_000L
            val cls = classifier.classify(text, ts)
            val entity = MessageEntity(
                id = msgId++,
                groupName = "CSE B Announcements",
                sender = "CR",
                text = text,
                timestamp = ts,
                category = cls.category,
                dedupHash = "sat_$msgId"
            )
            val allOverrides = holidayDao.getAllSnapshot()
            val targetDate = cancelEngine.resolveTargetDate(text, ts)
            val tplOverride = allOverrides.firstOrNull { it.dateIso == targetDate.toString() && !it.isHoliday }?.timetableTemplateDayKey
            when (cls.category) {
                MessageCategory.NO_HOLIDAY -> holidayEngine.processNoHolidayMessage(entity)
                MessageCategory.HOLIDAY -> holidayEngine.processHolidayMessage(entity)
                MessageCategory.CLASS_CANCELLED -> cancelEngine.processCancellationMessage(
                    message = entity,
                    mappedGroupSubjectCode = null,
                    templateDayKeyOverride = tplOverride,
                    holidayOverrides = allOverrides
                )
                MessageCategory.CLASS_REPLACED -> replaceEngine.processReplacementMessage(
                    message = entity,
                    mappedGroupSubjectCode = null,
                    templateDayKeyOverride = tplOverride,
                    holidayOverrides = allOverrides
                )
                else -> {}
            }
        }

        // 1. "Saturday working day with monday time table"
        feedMessage("Saturday working day with monday time table", 0)
        val satHolidayOvr = holidayDao.getAllSnapshot().firstOrNull { it.dateIso == satIso }
        assertTrue(satHolidayOvr != null && !satHolidayOvr.isHoliday && satHolidayOvr.timetableTemplateDayKey == "MON")

        // 2. "Today classes from 1:20" -> cancels morning periods before 1:20 (P1..P4) on today
        feedMessage("Today classes from 1:20", 1)
        val todayCancelledPeriods = cancelDao.getActiveForDate(todayIso).mapNotNull { it.periodNumber }.toSet()
        assertTrue(setOf(1, 2, 3, 4).all { it in todayCancelledPeriods })
        assertFalse(6 in todayCancelledPeriods)
        assertFalse(7 in todayCancelledPeriods)

        // 3. "Os lab is os theory for 2 hours" (today) -> converts today's P3-4 OS Lab to OS Theory
        feedMessage("Os lab is os theory for 2 hours", 2)
        val todayResolved = TimetableOverrideResolver.resolveDaySlots(
            baseSlots = slots.filter { it.dayOfWeek == "MON" },
            overrides = overrideDao.getForDate(todayIso),
            dayKey = "MON"
        )
        val todayP3 = todayResolved.first { it.slot.startPeriod == 3 }
        assertEquals("23CSE214", todayP3.slot.subjectCode)
        assertTrue(todayP3.isTheory)
        assertFalse(todayP3.isLab)
        assertEquals(2, todayP3.slot.span)

        // 4. "Os lab is os theory for 2 hours for saturday"
        feedMessage("Os lab is os theory for 2 hours for saturday", 2)
        // 5. "Advisory on saturday mandatory"
        feedMessage("Advisory on saturday mandatory", 3)
        // 6. "Saturday 1st hour cancelled"
        feedMessage("Saturday 1st hour cancelled", 3)
        // 7. "Saturday 2nd hour is Ai"
        feedMessage("Saturday 2nd hour is Ai", 4)
        // 8. "2nd hour on saturday in A201B"
        feedMessage("2nd hour on saturday in A201B", 5)
        // 9. "Os theory is OS lab on saturday"
        feedMessage("Os theory is OS lab on saturday", 6)
        // 10. "Os lab 7th hour saturday"
        feedMessage("Os lab 7th hour saturday", 6)
        // 11. "Os lab saturday cancelled classes till 12:30" -> must NOT cancel P3-4 (before 12:30)!
        feedMessage("Os lab saturday cancelled classes till 12:30", 7)

        val satResolved = TimetableOverrideResolver.resolveDaySlots(
            baseSlots = slots.filter { it.dayOfWeek == "MON" },
            overrides = overrideDao.getForDate(satIso),
            dayKey = "MON"
        )
        val satCancels = cancelDao.getActiveForDate(satIso).mapNotNull { it.periodNumber }.toSet()

        // P1 cancelled
        assertTrue("Saturday P1 should be cancelled", 1 in satCancels)
        // P2 is AI in A201B and NOT cancelled
        val satP2 = satResolved.first { it.slot.startPeriod == 2 }
        assertEquals("23CSE401", satP2.slot.subjectCode)
        assertEquals("A201B", satP2.slot.room)
        assertFalse("Saturday P2 must not be cancelled", 2 in satCancels)
        // P3-P4 (10:50-12:30, before 12:30) is OS Theory and MUST NOT BE CANCELLED!
        val satP3 = satResolved.first { it.slot.startPeriod == 3 }
        assertEquals("23CSE214", satP3.slot.subjectCode)
        assertTrue("Saturday P3-P4 should be converted to Theory", satP3.isTheory)
        assertFalse("Saturday P3-P4 must NOT be Lab", satP3.isLab)
        assertEquals(2, satP3.slot.span)
        assertFalse("P3 before 12:30 must NOT be cancelled", 3 in satCancels)
        assertFalse("P4 before 12:30 must NOT be cancelled", 4 in satCancels)
        // P7-P8 (after 12:30) SHOULD be cancelled by "classes till 12:30"
        assertTrue("P7 after 12:30 should be cancelled", 7 in satCancels)
        assertTrue("P8 after 12:30 should be cancelled", 8 in satCancels)
    }

    @Test
    fun realWhatsAppExportMessagesAndEdgeCasesClassifyAndExecuteAccurately() = runTest {
        val slots = loadDefaultSlots()
        val timetableDao = FakeRealTimetableDao(slots)
        val overrideDao = FakeRealOverrideDao()
        val cancelDao = FakeRealCancelDao()
        val cancelEngine = TimetableCancellationEngine(timetableDao, cancelDao, zone, overrideDao)
        val replaceEngine = TimetableReplacementEngine(timetableDao, overrideDao, cancelDao, zone)

        val wedMorning = ZonedDateTime.of(2026, 12, 9, 9, 0, 0, 0, zone).toInstant().toEpochMilli()

        val realExpectations: List<Pair<String, MessageCategory>> = listOf(
            // Real messages from Announcements, Batch, COA, AI, Unofficial exports:
            "Today's 6th hr will be COA instead of OS" to MessageCategory.CLASS_REPLACED,
            "Today's last hour is also COA" to MessageCategory.CLASS_REPLACED,
            "Today's 8th hr will be DAA." to MessageCategory.CLASS_REPLACED,
            "Tomorrow's 8th hour will be COA, and the last hour will be free." to MessageCategory.CLASS_REPLACED,
            "Today's 6th hr will be OS and 7th hr will be Maths" to MessageCategory.CLASS_REPLACED,
            "Today's 8th hour will be advisory meeting. \nIt is *COMPULSORY* for everyone to attend." to MessageCategory.CLASS_REPLACED,
            "6th hr classroom: N306" to MessageCategory.CLASS_REPLACED,
            "2nd hr is cancelled" to MessageCategory.CLASS_CANCELLED,
            "Today's 8th hr is cancelled" to MessageCategory.CLASS_CANCELLED,
            "Tomorrow's 6th hr (probability) & 8th hr (aptitude) is cancelled" to MessageCategory.CLASS_CANCELLED,
            "Tomorrow's 4th hour DAA cancelled" to MessageCategory.CLASS_CANCELLED,
            "Tomorrow's 7th hour verbal cancelled" to MessageCategory.CLASS_CANCELLED,
            "DAA Labsheet 3 (take home assignment) submission extended till Dec 28th." to MessageCategory.ASSIGNMENT,
            "Work out atleast 10 q this week\n5 linear arrangement+ 5 circular arrangement questions" to MessageCategory.ASSIGNMENT,
            "Please upload your assignment 2 before 11:35 pm." to MessageCategory.ASSIGNMENT,
            "OS labsheet submission is extended till today, 4:30 PM." to MessageCategory.ASSIGNMENT,
            "Today's frst hr is canceled. So u hav to come to clg by 9.50 only" to MessageCategory.CLASS_CANCELLED,
            "I am on leave due to some health issues. Frst hr attendance will be taken by cr and 3rd stands canceled." to MessageCategory.CLASS_CANCELLED,
            "Today's lab sessions will be utilized for theory" to MessageCategory.CLASS_REPLACED,
            "7th hour (23MAT216) preponed to 1:30 - 2:20" to MessageCategory.CLASS_REPLACED,
            "Today's 8th hour (COA) is cancelled." to MessageCategory.CLASS_CANCELLED,
            "Tomorrow's lab session (1st & 2nd hour) is cancelled. Theory class will be held in the 2nd hour in S207." to MessageCategory.CLASS_REPLACED,
            "Tmrw Advisory hour at 12:30 PM. PLEASE BE PRESENT" to MessageCategory.CLASS_REPLACED,
            "Reminder: Advisory hour at 12:30 PM." to MessageCategory.CLASS_REPLACED,
            "It wont be possible to cancel the lab hour for tomm................ So tomm class only till 10:40" to MessageCategory.CLASS_CANCELLED,
            "A fake and fabricated circular is being circulated claiming that tomorrow has been declared a holiday. As of now, tomorrow is an instructional working day." to MessageCategory.NO_HOLIDAY,
            "Is my class at 1:20 or 12:30" to MessageCategory.QUESTION,
            "Anyone know classroom for literature elective ?\nClassroom- S102" to MessageCategory.QUESTION,
            "is every class on wednesday cancelled since every subject's portions have been completed?" to MessageCategory.QUESTION,
            "9 present" to MessageCategory.OTHER,
            "24 present" to MessageCategory.OTHER,
            "Guys, the results are out!!" to MessageCategory.OTHER,
            "Attendance will be taken in 5 min" to MessageCategory.OTHER,
            // New screenshot edge patterns:
            "Today classes from 1:20" to MessageCategory.CLASS_CANCELLED,
            "Classes starting at 10:50 today" to MessageCategory.CLASS_CANCELLED,
            "Os lab is os theory for 2 hours" to MessageCategory.CLASS_REPLACED,
            "Os theory is OS lab on saturday" to MessageCategory.CLASS_REPLACED,
            "Advisory on saturday mandatory" to MessageCategory.CLASS_REPLACED,
            "Os lab saturday cancelled classes till 12:30" to MessageCategory.CLASS_CANCELLED
        )

        realExpectations.forEachIndexed { idx, (msg, expected) ->
            val actual = classifier.classify(msg, wedMorning).category
            assertEquals("Case #$idx failed for: [$msg]", expected, actual)
        }

        // Verify typo cancellation periods: "I am on leave... Frst hr attendance will be taken by cr and 3rd stands canceled."
        val leaveMsg = MessageEntity(
            id = 500L,
            groupName = "COA",
            sender = "Faculty",
            text = "I am on leave due to some health issues. Frst hr attendance will be taken by cr and 3rd stands canceled.",
            timestamp = wedMorning,
            category = MessageCategory.CLASS_CANCELLED,
            dedupHash = "leave1"
        )
        val leavePlan = cancelEngine.processCancellationMessage(leaveMsg, "23CSE213")
        assertTrue("3rd period must be cancelled on '3rd stands canceled'", leavePlan.cancellations.any { it.periodNumber == 3 })

        // Verify multi-clause "Tomorrow's lab session (1st & 2nd hour) is cancelled. Theory class will be held in the 2nd hour in S207."
        val labCancelTheoryMsg = MessageEntity(
            id = 501L,
            groupName = "COA",
            sender = "CR",
            text = "Tomorrow's lab session (1st & 2nd hour) is cancelled. Theory class will be held in the 2nd hour in S207.",
            timestamp = wedMorning,
            category = MessageCategory.CLASS_REPLACED,
            dedupHash = "lct1"
        )
        val lctPlan = replaceEngine.processReplacementMessage(labCancelTheoryMsg, "23CSE213")
        assertTrue("P1 should be cancelled", 1 in lctPlan.cancelledSourcePeriods)
        assertTrue("P2 should be replaced with Theory in S207", 2 in lctPlan.replacedPeriods)
        assertEquals("S207", lctPlan.overrides.first { it.periodNumber == 2 }.room)
    }

    private class FakeRealTimetableDao(private val slots: List<TimetableSlotEntity>) : TimetableDao {
        private val flow = MutableStateFlow(slots)
        override fun observeAll(): Flow<List<TimetableSlotEntity>> = flow
        override suspend fun getSlotsForDay(dayOfWeek: String): List<TimetableSlotEntity> = slots.filter { it.dayOfWeek == dayOfWeek }
        override suspend fun getAllSnapshot(): List<TimetableSlotEntity> = slots
        override suspend fun count(): Int = slots.size
        override suspend fun countForBatch(batchId: String): Int = slots.count { it.batchId == batchId }
        override suspend fun insertAll(slots: List<TimetableSlotEntity>) {}
        override suspend fun update(slot: TimetableSlotEntity) {}
        override suspend fun clearAll() {}
        override suspend fun clearBatch(batchId: String) {}
    }

    private class FakeRealOverrideDao : DateSlotOverrideDao {
        private val items = mutableListOf<DateSlotOverrideEntity>()
        private val flow = MutableStateFlow<List<DateSlotOverrideEntity>>(emptyList())
        private var nextId = 1L
        override fun observeAll(): Flow<List<DateSlotOverrideEntity>> = flow
        override suspend fun getForDate(dateIso: String): List<DateSlotOverrideEntity> = items.filter { it.dateIso == dateIso }
        override suspend fun insert(override: DateSlotOverrideEntity): Long {
            val saved = if (override.id == 0L) override.copy(id = nextId++) else override
            items.add(saved)
            flow.value = items.toList()
            return saved.id
        }
        override suspend fun deleteByDateAndPeriod(dateIso: String, periodNumber: Int) {
            items.removeAll { it.dateIso == dateIso && it.periodNumber == periodNumber }
            flow.value = items.toList()
        }
        override suspend fun deleteByBatchDateAndPeriod(batchId: String, dateIso: String, periodNumber: Int) {
            items.removeAll { it.batchId == batchId && it.dateIso == dateIso && it.periodNumber == periodNumber }
            flow.value = items.toList()
        }
        override suspend fun deleteBySourceMessageId(messageId: Long) {
            items.removeAll { it.sourceMessageId == messageId }
            flow.value = items.toList()
        }
    }

    private class FakeRealCancelDao : ClassCancellationDao {
        private val items = mutableListOf<ClassCancellationEntity>()
        private val flow = MutableStateFlow<List<ClassCancellationEntity>>(emptyList())
        private var nextId = 1L
        override fun observeActive(): Flow<List<ClassCancellationEntity>> = flow
        override suspend fun getActiveForDate(dateIso: String): List<ClassCancellationEntity> = items.filter { it.dateIso == dateIso && it.isActive }
        override suspend fun insert(cancellation: ClassCancellationEntity): Long {
            val saved = if (cancellation.id == 0L) cancellation.copy(id = nextId++) else cancellation
            items.add(saved)
            flow.value = items.filter { it.isActive }
            return saved.id
        }
        override suspend fun setActive(id: Long, active: Boolean) {}
        override suspend fun deleteMatching(dateIso: String, subjectCode: String, periodNumber: Int?) {}
        override suspend fun deleteMatchingForBatch(batchId: String, dateIso: String, subjectCode: String, periodNumber: Int?) {}
        override suspend fun deleteByDateAndPeriod(dateIso: String, periodNumber: Int) {
            items.removeAll { it.dateIso == dateIso && it.periodNumber == periodNumber }
        }
        override suspend fun deleteByBatchDateAndPeriod(batchId: String, dateIso: String, periodNumber: Int) {
            items.removeAll { it.batchId == batchId && it.dateIso == dateIso && it.periodNumber == periodNumber }
        }
        override suspend fun deleteBySourceMessageId(messageId: Long) {}
    }

    private class FakeRealHolidayDao : HolidayOverrideDao {
        private val items = mutableListOf<HolidayOverrideEntity>()
        private val flow = MutableStateFlow<List<HolidayOverrideEntity>>(emptyList())
        override fun observeAll(): Flow<List<HolidayOverrideEntity>> = flow
        override suspend fun getAllSnapshot(): List<HolidayOverrideEntity> = items.toList()
        override suspend fun insert(override: HolidayOverrideEntity) {
            items.removeAll { it.batchId == override.batchId && it.dateIso == override.dateIso }
            items.add(override)
            flow.value = items.toList()
        }
        override suspend fun deleteByBatchAndDate(batchId: String, dateIso: String) {}
        override suspend fun deleteByDate(dateIso: String) {}
        override suspend fun deleteBySourceMessageId(messageId: Long) {}
    }
}
