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
import com.notitia.app.data.preferences.CseBatch
import com.notitia.app.data.timetable.TimetableDocumentJson
import com.notitia.app.data.timetable.TimetableHeaderMetadata
import com.notitia.app.domain.classifier.RuleBasedMessageClassifier
import com.notitia.app.domain.timetable.ElectiveCatalog
import com.notitia.app.domain.timetable.HallEventParser
import com.notitia.app.domain.timetable.HolidayOverrideEngine
import com.notitia.app.domain.timetable.RoomExtractor
import com.notitia.app.domain.timetable.SubjectMatcher
import com.notitia.app.domain.timetable.TimetableCancellationEngine
import com.notitia.app.domain.timetable.TimetableClockHelper
import com.notitia.app.domain.timetable.TimetableOverrideResolver
import com.notitia.app.domain.timetable.TimetableReplacementEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class HallAndUniversalThousandTest {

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
    fun saturdayWorkingDayIsUniversalAcrossAllBatchesAndRevertsCleanly() = runTest {
        val holidayDao = LocalHolidayDao()
        val engine = HolidayOverrideEngine(holidayDao, zone)
        val ts = ZonedDateTime.of(2026, 12, 10, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        val msg = MessageEntity(
            id = 500L,
            groupName = "CSE B Announcements",
            sender = "Advisor",
            text = "Saturday working day with Monday timetable",
            timestamp = ts,
            category = MessageCategory.NO_HOLIDAY,
            dedupHash = "sat_univ",
            batchId = "B"
        )

        val date = engine.processNoHolidayMessage(msg)
        assertEquals(LocalDate.of(2026, 12, 12), date)

        val allOverrides = holidayDao.getAllSnapshot()
        assertEquals(CseBatch.entries.size, allOverrides.size)
        CseBatch.entries.forEach { batch ->
            val match = allOverrides.firstOrNull { it.batchId == batch.id && it.dateIso == "2026-12-12" }
            assertNotNull("Expected Saturday override for batch ${batch.id}", match)
            assertFalse(match!!.isHoliday)
            assertEquals("MON", match.timetableTemplateDayKey)
        }

        holidayDao.deleteBySourceMessageId(500L)
        assertTrue(holidayDao.getAllSnapshot().isEmpty())
    }

    @Test
    fun advisoryMeetingOnSaturdayClassifiesAndActivatesWithoutFalseTriggeringQuestions() = runTest {
        val slots = loadDefaultSlots()
        val timetableDao = LocalTimetableDao(slots)
        val overrideDao = LocalOverrideDao()
        val cancelDao = LocalCancelDao()
        val replaceEngine = TimetableReplacementEngine(timetableDao, overrideDao, cancelDao, zone)

        val ts = ZonedDateTime.of(2026, 12, 7, 12, 48, 0, 0, zone).toInstant().toEpochMilli()
        val res = classifier.classify("Advisory meeting on saturday", ts)
        assertEquals(MessageCategory.CLASS_REPLACED, res.category)

        val qRes = classifier.classify("Is there advisory meeting on saturday?", ts)
        assertEquals(MessageCategory.QUESTION, qRes.category)

        val msg = MessageEntity(
            id = 501L,
            groupName = "CSE B",
            sender = "Tutor",
            text = "Advisory meeting on saturday",
            timestamp = ts,
            category = res.category,
            dedupHash = "adv_sat",
            batchId = "B"
        )
        replaceEngine.processReplacementMessage(
            message = msg,
            mappedGroupSubjectCode = null,
            selectedElective = null,
            templateDayKeyOverride = "MON",
            holidayOverrides = listOf(
                HolidayOverrideEntity(
                    dateIso = "2026-12-12",
                    isHoliday = false,
                    timetableTemplateDayKey = "MON",
                    batchId = "B"
                )
            ),
            batchId = "B"
        )
        val satSlots = overrideDao.getForDate("2026-12-12")
        assertTrue(satSlots.any { it.subjectCode == "ADVISORY" })
    }

    @Test
    fun hallDirectivesCancelOverlappingClassesAndReplaceLiveProgressBar() = runTest {
        val slots = loadDefaultSlots()
        val timetableDao = LocalTimetableDao(slots)
        val overrideDao = LocalOverrideDao()
        val cancelDao = LocalCancelDao()
        val cancelEngine = TimetableCancellationEngine(timetableDao, cancelDao, zone, overrideDao)

        // Wednesday 2026-12-09 at 11:00 AM
        val ts = ZonedDateTime.of(2026, 12, 9, 11, 0, 0, 0, zone).toInstant().toEpochMilli()
        val text = "All S4 students head to Acharya hall from 1:20 to 4:00"

        val cls = classifier.classify(text, ts)
        assertEquals(MessageCategory.CLASS_CANCELLED, cls.category)

        val hallEvent = HallEventParser.parseHallSession(text)
        assertNotNull(hallEvent)
        assertEquals("Acharya Hall", hallEvent!!.hallName)
        assertEquals(LocalTime.of(13, 20), hallEvent.startTime)
        assertEquals(LocalTime.of(16, 0), hallEvent.endTime)
        assertTrue(hallEvent.coveredPeriods.containsAll(listOf(6, 7, 8)))

        val msg = MessageEntity(
            id = 601L,
            groupName = "CSE B Announcements",
            sender = "Dean",
            text = text,
            timestamp = ts,
            category = cls.category,
            dedupHash = "hall_acharya",
            batchId = "B"
        )
        cancelEngine.processCancellationMessage(msg, null, null, null)

        val cancels = cancelDao.getActiveForDate("2026-12-09").mapNotNull { it.periodNumber }.toSet()
        assertTrue(cancels.containsAll(listOf(6, 7, 8)))

        // Live progress at 2:00 PM during Acharya Hall event (1:20 -> 4:00)
        val wedSlots = slots.filter { it.dayOfWeek == "WED" }
        val live = TimetableClockHelper.computeLiveProgress(
            todayDate = LocalDate.of(2026, 12, 9),
            nowTime = LocalTime.of(14, 0),
            periods = TimetableHeaderMetadata.defaultPeriods(),
            todaySlots = wedSlots,
            selectedElective = null,
            todayDayKey = "WED",
            activeCancelledPeriods = cancels,
            activeHallEventsToday = listOf(hallEvent)
        )
        assertTrue(live.isHallEvent)
        assertTrue(live.headline.contains("Acharya Hall"))
        assertEquals("Head to Acharya Hall", live.roomGuidanceText)
        assertTrue(live.progressFraction in 0.24f..0.27f)
        assertEquals(120, live.minutesRemaining)
    }

    @Test
    fun hallSubsetCallsDoNotCancelAllStudentsAndElectiveHallChecksDemographic() = runTest {
        val subsetText = "Students from roll no 1 to 25 who missed class test report at Amriteswari hall from 2:10 to 3:00"
        assertNull(HallEventParser.parseHallSession(subsetText))

        val s3IgnoreText = "S3 CSE B & D please ignore this message. Class at Amriteswari hall from 1:20 to 3:00"
        val litOrMalText = "Literature and Malayalam students head to Amba hall from 2:10 to 4:00"

        val litElective = ElectiveCatalog.findById("23ENG232_S103")
        val malElective = ElectiveCatalog.findById("23MAL230")
        val gitaElective = ElectiveCatalog.findById("23HUM242")

        assertNotNull(HallEventParser.parseHallSession(litOrMalText, selectedElective = litElective))
        assertNotNull(HallEventParser.parseHallSession(litOrMalText, selectedElective = malElective))
        assertNull(HallEventParser.parseHallSession(litOrMalText, selectedElective = gitaElective))

        val s3MsgCls = classifier.classify(s3IgnoreText, 0L)
        // Ensure hall room extraction works cleanly without room codes
        assertEquals("Amriteswari Hall", RoomExtractor.extractHallName("Class at amriteswari hall"))
        assertNotNull(s3MsgCls)
    }

    @Test
    fun multiElectiveMatchingPrefersUserSelectedElective() {
        val litElective = ElectiveCatalog.findById("23ENG232_S103")
        val analysis = SubjectMatcher.analyze(
            text = "Lit & Malayalam students submit report today, Business Comm also pending",
            selectedElective = litElective
        )
        assertTrue(analysis.matchedElectiveOptions.any { it.id == litElective?.id })
        assertTrue(analysis.matchedElectiveOptions.size >= 2)
        assertTrue(analysis.subjectCodes.contains("FREE_ELECTIVE"))
    }

    @Test
    fun tenMinuteBreakAndOngoingNextClassCountdownAreAccurate() {
        val slots = loadDefaultSlots()
        val monSlots = slots.filter { it.dayOfWeek == "MON" }
        val periods = TimetableHeaderMetadata.defaultPeriods()

        // 10:45 AM -> inside the 10-minute break (10:40 - 10:50)
        val breakProgress = TimetableClockHelper.computeLiveProgress(
            todayDate = LocalDate.of(2026, 12, 7),
            nowTime = LocalTime.of(10, 45),
            periods = periods,
            todaySlots = monSlots,
            selectedElective = null,
            todayDayKey = "MON"
        )
        assertTrue(breakProgress.isShortBreak)
        assertTrue(breakProgress.headline.contains("10 min Break"))
        assertEquals(5, breakProgress.minutesRemaining)
        assertEquals(0.5f, breakProgress.progressFraction, 0.02f)

        // 10:30 AM -> inside P1-P2 Probability (9:00 - 10:40), next class P3 OS Lab at 10:50 (20 mins away)
        val classProgress = TimetableClockHelper.computeLiveProgress(
            todayDate = LocalDate.of(2026, 12, 7),
            nowTime = LocalTime.of(10, 30),
            periods = periods,
            todaySlots = monSlots,
            selectedElective = null,
            todayDayKey = "MON"
        )
        assertEquals(10, classProgress.minutesRemaining)
        assertTrue(classProgress.nextHourLabel.contains("in 20m"))
    }

    @Test
    fun thousandMessageTrainingAndStressSuitePassesWithoutPoisoningBaseline() {
        val litElective = ElectiveCatalog.findById("23ENG232_S103")
        val malElective = ElectiveCatalog.findById("23MAL230")
        val gitaElective = ElectiveCatalog.findById("23HUM242")
        val baseTs = ZonedDateTime.of(2026, 12, 7, 10, 0, 0, 0, zone).toInstant().toEpochMilli()

        val halls = listOf("Acharya hall", "Amriteswari hall", "Amba hall", "Krishna hall", "Auditorium")
        val hallTimeWindows = listOf(
            "1:20 to 4:00",
            "10:50 to 12:30",
            "9:00 to 10:40",
            "2:10 to 4:50",
            "1:20 - 3:00"
        )
        val satDays = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday")

        var totalChecked = 0
        var passed = 0
        val failureSamples = mutableListOf<String>()

        fun record(bucket: String, text: String, ok: Boolean, detail: String = "") {
            totalChecked++
            if (ok) {
                passed++
            } else if (failureSamples.size < 12) {
                failureSamples.add("[$bucket] '$text' -> $detail")
            }
        }

        // 1) 250 All-student & matching-elective Hall events -> CLASS_CANCELLED + valid HallSessionEvent
        for (i in 0 until 250) {
            val hall = halls[i % halls.size]
            val window = hallTimeWindows[i % hallTimeWindows.size]
            val text = when (i % 5) {
                0 -> "All students head to $hall from $window"
                1 -> "All S4 CSE students please report at $hall from $window"
                2 -> "Everyone assemble at $hall from $window tomorrow"
                3 -> "English Literature & Malayalam students go to $hall from $window"
                else -> "Lit and Biz Comm students join session at $hall from $window"
            }
            val cls = classifier.classify(text, baseTs)
            val parsed = HallEventParser.parseHallSession(text, selectedElective = litElective)
            val ok = cls.category == MessageCategory.CLASS_CANCELLED && parsed != null && parsed.coveredPeriods.isNotEmpty()
            record("HallEvent", text, ok, "cat=${cls.category}, parsed=${parsed?.hallName}/${parsed?.coveredPeriods}")
        }

        // 2) 200 Universal Saturday working day, Holiday, and Advisory activation messages
        for (i in 0 until 200) {
            val day = satDays[i % satDays.size]
            val (text, expected) = when (i % 4) {
                0 -> "Saturday working day with $day timetable" to MessageCategory.NO_HOLIDAY
                1 -> "Advisory meeting on Saturday ($i)" to MessageCategory.CLASS_REPLACED
                2 -> "Classes will be conducted on coming Saturday as per $day order" to MessageCategory.NO_HOLIDAY
                else -> "Holiday declared tomorrow due to heavy rain #$i" to MessageCategory.HOLIDAY
            }
            val cls = classifier.classify(text, baseTs)
            record("SatHolidayAdv", text, cls.category == expected, "expected=$expected got=${cls.category}")
        }

        // 3) 200 Multi-elective, Ramayana hall-only placement, and room replacement messages
        val roomCodes = listOf("A207A", "S304A", "N306", "A202", "N203")
        for (i in 0 until 200) {
            val room = roomCodes[i % roomCodes.size]
            val hall = halls[i % halls.size]
            val text = when (i % 4) {
                0 -> "Class at $hall today ($i)"
                1 -> "DAA theory on 7th hour in $room"
                2 -> "OS theory moved to 6th hour in $room"
                else -> "Lit & Malayalam students 3rd hour in $room"
            }
            val cls = classifier.classify(text, baseTs)
            val hasRoomOrHall = RoomExtractor.extractRooms(text).isNotEmpty()
            record("RoomMultiElec", text, cls.category == MessageCategory.CLASS_REPLACED && hasRoomOrHall, "cat=${cls.category}, rooms=${RoomExtractor.extractRooms(text)}")
        }

        // 4) 200 Assignments, Extensions & Ramayana real announcement messages
        for (i in 0 until 200) {
            val text = when (i % 5) {
                0 -> "FINAL CALL – GROUP PROJECT SUBMISSION due tomorrow #$i"
                1 -> "Notice: Extension of Group Project Submission Deadline to 18th Dec #$i"
                2 -> "Institutional faculty survey mandatory to submit today #$i"
                3 -> "Probability labsheet ${i % 10 + 1} submission by Friday"
                else -> "COA homework assignment upload on classroom by 5pm #$i"
            }
            val cls = classifier.classify(text, baseTs)
            record("Assign", text, cls.category == MessageCategory.ASSIGNMENT, "cat=${cls.category}")
        }

        // 5) 150 Negative traps: subset roll-no hall calls, non-matching electives, questions, & casual chat
        for (i in 0 until 150) {
            val hall = halls[i % halls.size]
            val text = when (i % 5) {
                0 -> "Roll no ${(i % 10) + 1} to ${(i % 10) + 15} report at $hall from 1:20 to 3:00"
                1 -> "Students who missed class test assemble at $hall from 2:10 to 3:00"
                2 -> "Is advisory meeting on Saturday?"
                3 -> "Hi guys good morning #$i"
                else -> "Malayalam & Sanskrit students go to $hall from 2:10 to 4:00"
            }
            val cls = classifier.classify(text, baseTs)
            val hallForGita = HallEventParser.parseHallSession(text, selectedElective = gitaElective)
            val hallForLit = HallEventParser.parseHallSession(text, selectedElective = litElective)
            val hallForMal = HallEventParser.parseHallSession(text, selectedElective = malElective)
            val isSafe = when (i % 5) {
                0, 1 -> hallForLit == null && hallForMal == null
                2 -> cls.category == MessageCategory.QUESTION
                3 -> cls.category == MessageCategory.OTHER
                else -> hallForGita == null && hallForLit == null && hallForMal != null
            }
            record("NegativeTrap", text, isSafe, "cat=${cls.category}, gita=$hallForGita, lit=$hallForLit, mal=$hallForMal")
        }

        assertEquals(1000, totalChecked)
        assertEquals(
            "Expected all 1000 messages to match behavior. Samples:\n${failureSamples.joinToString("\n")}",
            1000,
            passed
        )
    }

    private class LocalTimetableDao(initial: List<TimetableSlotEntity>) : TimetableDao {
        private val flow = MutableStateFlow(initial)
        override fun observeAll(): Flow<List<TimetableSlotEntity>> = flow
        override suspend fun getSlotsForDay(dayOfWeek: String): List<TimetableSlotEntity> =
            flow.value.filter { it.dayOfWeek == dayOfWeek }
        override suspend fun getAllSnapshot(): List<TimetableSlotEntity> = flow.value
        override suspend fun count(): Int = flow.value.size
        override suspend fun insertAll(slots: List<TimetableSlotEntity>) { flow.value = slots }
        override suspend fun update(slot: TimetableSlotEntity) {
            flow.value = flow.value.map { if (it.id == slot.id) slot else it }
        }
        override suspend fun countForBatch(batchId: String): Int = flow.value.count { it.batchId == batchId }
        override suspend fun clearBatch(batchId: String) { flow.value = flow.value.filterNot { it.batchId == batchId } }
        override suspend fun clearAll() { flow.value = emptyList() }
    }

    private class LocalOverrideDao : DateSlotOverrideDao {
        private val flow = MutableStateFlow<List<DateSlotOverrideEntity>>(emptyList())
        private var nextId = 1L
        override fun observeAll(): Flow<List<DateSlotOverrideEntity>> = flow
        override suspend fun getForDate(dateIso: String): List<DateSlotOverrideEntity> =
            flow.value.filter { it.dateIso == dateIso }.sortedBy { it.periodNumber }
        override suspend fun insert(override: DateSlotOverrideEntity): Long {
            val id = if (override.id == 0L) nextId++ else override.id
            val entry = override.copy(id = id)
            flow.value = flow.value.filterNot {
                it.batchId == entry.batchId && it.dateIso == entry.dateIso && it.periodNumber == entry.periodNumber
            } + entry
            return id
        }
        override suspend fun deleteByBatchDateAndPeriod(batchId: String, dateIso: String, periodNumber: Int) {
            flow.value = flow.value.filterNot {
                it.batchId == batchId && it.dateIso == dateIso && it.periodNumber == periodNumber
            }
        }
        override suspend fun deleteByDateAndPeriod(dateIso: String, periodNumber: Int) {
            flow.value = flow.value.filterNot { it.dateIso == dateIso && it.periodNumber == periodNumber }
        }
        override suspend fun deleteBySourceMessageId(messageId: Long) {
            flow.value = flow.value.filterNot { it.sourceMessageId == messageId }
        }
    }

    private class LocalCancelDao : ClassCancellationDao {
        private val flow = MutableStateFlow<List<ClassCancellationEntity>>(emptyList())
        private var nextId = 1L
        override fun observeActive(): Flow<List<ClassCancellationEntity>> = flow
        override suspend fun getActiveForDate(dateIso: String): List<ClassCancellationEntity> =
            flow.value.filter { it.dateIso == dateIso && it.isActive }
        override suspend fun insert(cancellation: ClassCancellationEntity): Long {
            val id = if (cancellation.id == 0L) nextId++ else cancellation.id
            flow.value = flow.value + cancellation.copy(id = id)
            return id
        }
        override suspend fun setActive(id: Long, active: Boolean) {
            flow.value = flow.value.map { if (it.id == id) it.copy(isActive = active) else it }
        }
        override suspend fun deleteBySourceMessageId(messageId: Long) {
            flow.value = flow.value.filterNot { it.sourceMessageId == messageId }
        }
        override suspend fun deleteByBatchDateAndPeriod(batchId: String, dateIso: String, periodNumber: Int) {
            flow.value = flow.value.filterNot {
                it.batchId == batchId && it.dateIso == dateIso && it.periodNumber == periodNumber
            }
        }
        override suspend fun deleteMatchingForBatch(batchId: String, dateIso: String, subjectCode: String, periodNumber: Int?) {
            flow.value = flow.value.filterNot {
                it.batchId == batchId && it.dateIso == dateIso && it.subjectCode == subjectCode && it.periodNumber == periodNumber
            }
        }
        override suspend fun deleteByDateAndPeriod(dateIso: String, periodNumber: Int) {
            flow.value = flow.value.filterNot { it.dateIso == dateIso && it.periodNumber == periodNumber }
        }
        override suspend fun deleteMatching(dateIso: String, subjectCode: String, periodNumber: Int?) {
            flow.value = flow.value.filterNot {
                it.dateIso == dateIso && it.subjectCode == subjectCode && it.periodNumber == periodNumber
            }
        }
    }

    private class LocalHolidayDao : HolidayOverrideDao {
        private val flow = MutableStateFlow<List<HolidayOverrideEntity>>(emptyList())
        override fun observeAll(): Flow<List<HolidayOverrideEntity>> = flow
        override suspend fun getAllSnapshot(): List<HolidayOverrideEntity> = flow.value
        override suspend fun insert(override: HolidayOverrideEntity) {
            flow.value = flow.value.filterNot { it.batchId == override.batchId && it.dateIso == override.dateIso } + override
        }
        override suspend fun deleteByBatchAndDate(batchId: String, dateIso: String) {
            flow.value = flow.value.filterNot { it.batchId == batchId && it.dateIso == dateIso }
        }
        override suspend fun deleteByDate(dateIso: String) {
            flow.value = flow.value.filterNot { it.dateIso == dateIso }
        }
        override suspend fun deleteBySourceMessageId(messageId: Long) {
            flow.value = flow.value.filterNot { it.sourceMessageId == messageId }
        }
    }
}
