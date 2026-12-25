package com.notitia.app

import com.notitia.app.data.local.MessageCategory
import com.notitia.app.data.local.MessageEntity
import com.notitia.app.data.local.TimetableSlotEntity
import com.notitia.app.data.timetable.TimetableDocumentJson
import com.notitia.app.domain.classifier.DueDateParser
import com.notitia.app.domain.classifier.RuleBasedMessageClassifier
import com.notitia.app.domain.timetable.HallEventParser
import com.notitia.app.domain.timetable.RoomExtractor
import com.notitia.app.domain.timetable.SubjectMatcher
import com.notitia.app.domain.timetable.TeacherAlertParser
import com.notitia.app.domain.timetable.TimetableCancellationEngine
import com.notitia.app.domain.timetable.TimetableClockHelper
import com.notitia.app.domain.timetable.TimetableOverrideResolver
import com.notitia.app.domain.timetable.TimetableReplacementEngine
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

class CompoundHallAndMultiTaskTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    private val json = Json { ignoreUnknownKeys = true }
    private val classifier = RuleBasedMessageClassifier(zone)

    private fun loadDefaultSlots(): List<TimetableSlotEntity> {
        val candidates = listOf(
            File("src/main/assets/default_timetable.json"),
            File("app/src/main/assets/default_timetable.json")
        )
        val file = candidates.first { it.exists() }
        val doc = json.decodeFromString<TimetableDocumentJson>(file.readText())
        return doc.toEntities()
    }

    @Test
    fun hallTakeoverOverlaysHallAndUpdatesHeadTo() = runTest {
        val slots = loadDefaultSlots()
        val ttDao = FakeReplTimetableDao(slots)
        val ovrDao = FakeDateSlotOverrideDao()
        val cancelDao = FakeReplCancellationDao()
        val cancelEngine = TimetableCancellationEngine(ttDao, cancelDao, zone, ovrDao)

        // Monday 21 Dec 2026 at 10:00 AM
        val monTs = ZonedDateTime.of(2026, 12, 21, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        val msg = MessageEntity(
            id = 1L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "everyone come to acharya hall from 1:20 to 3",
            timestamp = monTs,
            category = MessageCategory.CLASS_CANCELLED,
            dedupHash = "h1"
        )
        val plan = cancelEngine.processCancellationMessage(msg, null)
        assertEquals(listOf(6, 7), plan.periods)
        val ovrs = ovrDao.getForDate("2026-12-21")
        assertEquals(2, ovrs.size)
        assertTrue(ovrs.all { it.subjectCode == "HALL" && it.title == "Acharya Hall" && it.room == "Acharya Hall" })

        val resolved = TimetableOverrideResolver.resolveDaySlots(
            baseSlots = slots.filter { it.dayOfWeek == "MON" },
            overrides = ovrs,
            dayKey = "MON"
        )
        val hallSlot = resolved.first { it.slot.startPeriod == 6 }.slot
        assertEquals("HALL", hallSlot.subjectCode)
        assertEquals(2, hallSlot.span)
        assertEquals("Acharya Hall", TimetableClockHelper.resolveSlotGuidanceDisplay(hallSlot, null, "MON"))

        val progress = TimetableClockHelper.computeLiveProgress(
            todayDate = LocalDate.of(2026, 12, 21),
            nowTime = LocalTime.of(13, 30),
            periods = com.notitia.app.data.timetable.TimetableHeaderMetadata.defaultPeriods(),
            todaySlots = resolved.map { it.slot },
            selectedElective = null,
            todayDayKey = "MON",
            activeCancelledPeriods = setOf(6, 7)
        )
        assertTrue(progress.roomGuidanceText.orEmpty().contains("Acharya Hall"))
        assertFalse(progress.headline.contains("(Theory)"))
    }

    @Test
    fun venueChangeToHallKeepsSubjectAndChangesRoom() {
        val ev = HallEventParser.parseHallSession(
            text = "OS class moved to Acharya Hall at 1:20",
            referenceTime = LocalTime.of(10, 0)
        )
        assertNotNull(ev)
        assertTrue(ev!!.isVenueChange)
        assertEquals("23CSE214", ev.venueSubjectCode)
        assertEquals("Acharya Hall", ev.hallName)
    }

    @Test
    fun hallWithCancelledFacultyDoesNotMisfireAndOverlaysOneHour() = runTest {
        val slots = loadDefaultSlots()
        val ttDao = FakeReplTimetableDao(slots)
        val ovrDao = FakeDateSlotOverrideDao()
        val cancelDao = FakeReplCancellationDao()
        val cancelEngine = TimetableCancellationEngine(ttDao, cancelDao, zone, ovrDao)

        // Monday 21 Dec 2026 at 10:00 AM (P2 is 9:50-10:40)
        val monTs = ZonedDateTime.of(2026, 12, 21, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        val text = "come to amriteshwari hall, deepthi miss's class is cancelled"
        val ev = HallEventParser.parseHallSession(text, referenceTime = LocalTime.of(10, 0))
        assertNotNull(ev)
        assertFalse(ev!!.isVenueChange)
        assertEquals("Amriteswari Hall", ev.hallName)
        assertEquals(listOf(2), ev.coveredPeriods)
        assertTrue(ev.otherClauses.any { it.contains("deepthi", ignoreCase = true) })

        cancelEngine.processCancellationMessage(
            MessageEntity(id = 2L, groupName = "S4 CSE B", sender = "CR", text = text, timestamp = monTs, category = MessageCategory.CLASS_CANCELLED, dedupHash = "h2"),
            null
        )
        val ovrs = ovrDao.getForDate("2026-12-21")
        assertEquals(listOf(2), ovrs.map { it.periodNumber })
        assertEquals("Amriteswari Hall", ovrs.first().room)

        val deepthiPlan = cancelEngine.processCancellationMessage(
            MessageEntity(id = 3L, groupName = "S4 CSE B", sender = "CR", text = ev.otherClauses.first(), timestamp = monTs, category = MessageCategory.CLASS_CANCELLED, dedupHash = "h3"),
            null
        )
        assertTrue(deepthiPlan.cancellations.any { it.subjectCode == "23CSE214" })
    }

    @Test
    fun hallAtTimeWithMeetFacultyAfterwardsScopesRollOnlyToMeetAlert() {
        val text = "come to acharya hall at 2:10, meet deepthi miss afterwards roll no 10-20"
        val ev = HallEventParser.parseHallSession(text, userRollNumber = 5, referenceTime = LocalTime.of(10, 0))
        assertNotNull("Hall session should still apply to roll 5", ev)
        assertFalse(ev!!.isVenueChange)
        assertEquals(listOf(7), ev.coveredPeriods) // 2:10-3:00 is P7
        assertEquals(LocalTime.of(15, 0), ev.endTime)

        val monTs = ZonedDateTime.of(2026, 12, 21, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        val afterClause = ev.otherClauses.first() + " at 3:00 PM"
        val alertFor15 = TeacherAlertParser.parse(
            text = afterClause,
            groupName = "S4 CSE B",
            sender = "Deepthi",
            mappedSubjectCode = null,
            selectedElective = null,
            referenceTimestampMillis = monTs,
            activeBatchId = "B",
            userRollNumber = 15,
            zoneId = zone
        )
        assertNotNull(alertFor15)
        assertEquals(LocalTime.of(15, 0), alertFor15!!.meetingTime)

        val alertFor5 = TeacherAlertParser.parse(
            text = afterClause,
            groupName = "S4 CSE B",
            sender = "Deepthi",
            mappedSubjectCode = null,
            selectedElective = null,
            referenceTimestampMillis = monTs,
            activeBatchId = "B",
            userRollNumber = 5,
            zoneId = zone
        )
        assertNull(alertFor5)
    }

    @Test
    fun allTwelveUserTrainingMessagesWorkAsExpected() = runTest {
        val slots = loadDefaultSlots()
        val ttDao = FakeReplTimetableDao(slots)
        val ovrDao = FakeDateSlotOverrideDao()
        val cancelDao = FakeReplCancellationDao()
        val replEngine = TimetableReplacementEngine(ttDao, ovrDao, cancelDao, zone)
        val cancelEngine = TimetableCancellationEngine(ttDao, cancelDao, zone, ovrDao)

        // 1) "Self learning class is amriteshwary hall" (Tuesday has SELF_LEARNING on P9)
        val tueTs = ZonedDateTime.of(2026, 12, 22, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        val msg1 = "Self learning class is amriteshwary hall"
        assertEquals("Amriteswari Hall", RoomExtractor.extractHallName(msg1))
        assertEquals(MessageCategory.CLASS_REPLACED, classifier.classify(msg1, tueTs).category)
        val p1 = replEngine.processReplacementMessage(
            MessageEntity(id = 11L, groupName = "S4 CSE B", sender = "CR", text = msg1, timestamp = tueTs, category = MessageCategory.CLASS_REPLACED, dedupHash = "t1"),
            null
        )
        assertEquals(listOf(9), p1.replacedPeriods)
        assertEquals("Amriteswari Hall", p1.overrides.first().room)

        // 2) "OS is cancelled and is being taken by sreeja miss" (Monday has OS on P3-P4, P7)
        val monTs = ZonedDateTime.of(2026, 12, 21, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val msg2 = "OS is cancelled and is being taken by sreeja miss"
        assertEquals(MessageCategory.CLASS_REPLACED, classifier.classify(msg2, monTs).category)
        val p2 = replEngine.processReplacementMessage(
            MessageEntity(id = 12L, groupName = "S4 CSE B", sender = "CR", text = msg2, timestamp = monTs, category = MessageCategory.CLASS_REPLACED, dedupHash = "t2"),
            null
        )
        assertTrue(p2.overrides.isNotEmpty())
        assertTrue(p2.overrides.all { it.subjectCode == "23MAT216" })

        // 3) "Roll no 20-50 come to Acharya Hall for 2 hours"
        val msg3 = "Roll no 20-50 come to Acharya Hall for 2 hours"
        val ev3Included = HallEventParser.parseHallSession(msg3, userRollNumber = 30, referenceTime = LocalTime.of(9, 10))
        val ev3Excluded = HallEventParser.parseHallSession(msg3, userRollNumber = 5, referenceTime = LocalTime.of(9, 10))
        assertNotNull(ev3Included)
        assertEquals(listOf(1, 2), ev3Included!!.coveredPeriods)
        assertNull(ev3Excluded)

        // 4) "Lunch Break is moved to next hour, its being taken by sreeja miss" (Tuesday LB is P5 -> P6)
        val ovrDao4 = FakeDateSlotOverrideDao()
        val cancelDao4 = FakeReplCancellationDao()
        val repl4 = TimetableReplacementEngine(ttDao, ovrDao4, cancelDao4, zone)
        val msg4 = "Lunch Break is moved to next hour, its being taken by sreeja miss"
        assertEquals(MessageCategory.CLASS_REPLACED, classifier.classify(msg4, tueTs).category)
        val p4 = repl4.processReplacementMessage(
            MessageEntity(id = 14L, groupName = "S4 CSE B", sender = "CR", text = msg4, timestamp = tueTs, category = MessageCategory.CLASS_REPLACED, dedupHash = "t4"),
            null
        )
        assertEquals("23MAT216", p4.overrides.first { it.periodNumber == 5 }.subjectCode)
        assertEquals("LB", p4.overrides.first { it.periodNumber == 6 }.subjectCode)

        // 5) "All hours are free after lunch" (Friday LB is P4 -> cancels P5..P9)
        val friTs = ZonedDateTime.of(2026, 12, 18, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        val cancelDao5 = FakeReplCancellationDao()
        val cancel5 = TimetableCancellationEngine(ttDao, cancelDao5, zone)
        val msg5 = "All hours are free after lunch"
        assertEquals(MessageCategory.CLASS_CANCELLED, classifier.classify(msg5, friTs).category)
        val p5 = cancel5.processCancellationMessage(
            MessageEntity(id = 15L, groupName = "S4 CSE B", sender = "CR", text = msg5, timestamp = friTs, category = MessageCategory.CLASS_CANCELLED, dedupHash = "t5"),
            null
        )
        assertEquals(listOf(5, 6, 7, 8, 9), p5.cancellations.mapNotNull { it.periodNumber }.sorted())

        // 6) "Class cancelled after OS" (Monday last OS slot is P7 -> cancels P8, P9)
        val cancelDao6 = FakeReplCancellationDao()
        val cancel6 = TimetableCancellationEngine(ttDao, cancelDao6, zone)
        val msg6 = "Class cancelled after OS"
        assertEquals(MessageCategory.CLASS_CANCELLED, classifier.classify(msg6, monTs).category)
        val p6 = cancel6.processCancellationMessage(
            MessageEntity(id = 16L, groupName = "S4 CSE B", sender = "CR", text = msg6, timestamp = monTs, category = MessageCategory.CLASS_CANCELLED, dedupHash = "t6"),
            null
        )
        assertEquals(listOf(8, 9), p6.cancellations.mapNotNull { it.periodNumber }.sorted())

        // 7) "6th hour is free, but roll no 30-50 go to Amba Hall"
        val msg7 = "6th hour is free, but roll no 30-50 go to Amba Hall"
        val ev7 = HallEventParser.parseHallSession(msg7, userRollNumber = 40, referenceTime = LocalTime.of(9, 0))
        assertNotNull(ev7)
        assertEquals("Amba Hall", ev7!!.hallName)
        assertEquals(listOf(6), ev7.coveredPeriods)
        assertNull(HallEventParser.parseHallSession(msg7, userRollNumber = 10, referenceTime = LocalTime.of(9, 0)))

        // 8) "CIR hour is cancelled" (Wednesday has Verbal P7 + Aptitude P8)
        assertTrue("23LSE211" in SubjectMatcher.extractSubjects("CIR hour is cancelled"))
        val wedTs = ZonedDateTime.of(2026, 12, 23, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val cancelDao8 = FakeReplCancellationDao()
        val cancel8 = TimetableCancellationEngine(ttDao, cancelDao8, zone)
        val p8All = cancel8.processCancellationMessage(
            MessageEntity(id = 18L, groupName = "S4 CSE B", sender = "CR", text = "CIR hour is cancelled", timestamp = wedTs, category = MessageCategory.CLASS_CANCELLED, dedupHash = "t8a"),
            null
        )
        assertEquals(listOf(7, 8), p8All.cancellations.mapNotNull { it.periodNumber }.sorted())

        val cancelDao8b = FakeReplCancellationDao()
        val cancel8b = TimetableCancellationEngine(ttDao, cancelDao8b, zone)
        val p8Verbal = cancel8b.processCancellationMessage(
            MessageEntity(id = 19L, groupName = "S4 CSE B", sender = "CR", text = "CIR verbal hour is cancelled", timestamp = wedTs, category = MessageCategory.CLASS_CANCELLED, dedupHash = "t8b"),
            null
        )
        assertEquals(listOf(7), p8Verbal.cancellations.mapNotNull { it.periodNumber }.sorted())

        // 9) "Monday's CIR on 5th hour is being replaced by OS lab"
        val ovrDao9 = FakeDateSlotOverrideDao()
        val cancelDao9 = FakeReplCancellationDao()
        val repl9 = TimetableReplacementEngine(ttDao, ovrDao9, cancelDao9, zone)
        val msg9 = "Monday's CIR on 5th hour is being replaced by OS lab"
        assertEquals(MessageCategory.CLASS_REPLACED, classifier.classify(msg9, wedTs).category)
        val p9 = repl9.processReplacementMessage(
            MessageEntity(id = 20L, groupName = "S4 CSE B", sender = "CR", text = msg9, timestamp = wedTs, category = MessageCategory.CLASS_REPLACED, dedupHash = "t9"),
            null
        )
        assertEquals("MON", p9.dayKey)
        assertTrue(5 in p9.replacedPeriods)
        assertTrue(p9.overrides.any { it.periodNumber == 5 && it.subjectCode == "23CSE214" })

        // 10) "OS lab is free everyone do labsheet 3 by 5pm"
        val msg10 = "OS lab is free everyone do labsheet 3 by 5pm"
        val dueBefore5 = DueDateParser.parse("labsheet 3 by 5pm", ZonedDateTime.of(2026, 12, 21, 10, 0, 0, 0, zone).toInstant().toEpochMilli(), zone)
        val dueAfter5 = DueDateParser.parse("labsheet 3 by 5pm", ZonedDateTime.of(2026, 12, 21, 18, 0, 0, 0, zone).toInstant().toEpochMilli(), zone)
        assertNotNull(dueBefore5)
        assertNotNull(dueAfter5)
        assertEquals(LocalDate.of(2026, 12, 21), java.time.Instant.ofEpochMilli(dueBefore5!!.dueAtMillis).atZone(zone).toLocalDate())
        assertEquals(LocalDate.of(2026, 12, 22), java.time.Instant.ofEpochMilli(dueAfter5!!.dueAtMillis).atZone(zone).toLocalDate())
        assertFalse(RuleBasedMessageClassifier.isOnlyBareHomework(msg10))

        // 11) "AI miss is on leave, do homework" -> CLASS_CANCELLED only, bare homework ignored!
        val msg11 = "AI miss is on leave, do homework"
        assertTrue(RuleBasedMessageClassifier.isOnlyBareHomework(msg11))
        assertEquals(MessageCategory.CLASS_CANCELLED, classifier.classify(msg11, wedTs).category)
        val cancelDao11 = FakeReplCancellationDao()
        val cancel11 = TimetableCancellationEngine(ttDao, cancelDao11, zone)
        val p11 = cancel11.processCancellationMessage(
            MessageEntity(id = 21L, groupName = "S4 CSE B", sender = "CR", text = msg11, timestamp = wedTs, category = MessageCategory.CLASS_CANCELLED, dedupHash = "t11"),
            null
        )
        assertEquals(listOf(1, 2), p11.cancellations.mapNotNull { it.periodNumber }.sorted())

        // 12) "DAA hour moved to next hour, next one will be taken by sreeja miss"
        // (Tuesday has DAA on P6 -> moved to P7, P6 becomes Probability 23MAT216)
        val ovrDao12 = FakeDateSlotOverrideDao()
        val cancelDao12 = FakeReplCancellationDao()
        val repl12 = TimetableReplacementEngine(ttDao, ovrDao12, cancelDao12, zone)
        val msg12 = "DAA hour moved to next hour, next one will be taken by sreeja miss"
        assertEquals(MessageCategory.CLASS_REPLACED, classifier.classify(msg12, tueTs).category)
        val p12 = repl12.processReplacementMessage(
            MessageEntity(id = 22L, groupName = "S4 CSE B", sender = "CR", text = msg12, timestamp = tueTs, category = MessageCategory.CLASS_REPLACED, dedupHash = "t12"),
            null
        )
        assertEquals("23MAT216", p12.overrides.first { it.periodNumber == 6 }.subjectCode)
        assertEquals("23CSE211", p12.overrides.first { it.periodNumber == 7 }.subjectCode)
    }

    @Test
    fun nextTwoHoursDefaultsToTheoryAndSkipsCompletedHours() = runTest {
        val slots = loadDefaultSlots()
        val ttDao = FakeReplTimetableDao(slots)
        val ovrDao = FakeDateSlotOverrideDao()
        val cancelDao = FakeReplCancellationDao()
        val replEngine = TimetableReplacementEngine(ttDao, ovrDao, cancelDao, zone)

        // Monday 21 Dec 2026 at 12:41 PM (during P5 LB 12:30-1:20)
        val mon1241 = ZonedDateTime.of(2026, 12, 21, 12, 41, 0, 0, zone).toInstant().toEpochMilli()
        val text = "next 2 hours are DAA"
        assertEquals(emptyList<Int>(), TimetableCancellationEngine.extractPeriodNumbersStatic(text))
        assertEquals(2, TimetableCancellationEngine.extractRelativeNextHoursCount(text))
        assertEquals(MessageCategory.CLASS_REPLACED, classifier.classify(text, mon1241).category)

        val plan = replEngine.processReplacementMessage(
            MessageEntity(id = 30L, groupName = "S4 CSE B", sender = "CR", text = text, timestamp = mon1241, category = MessageCategory.CLASS_REPLACED, dedupHash = "n1"),
            null
        )
        assertEquals(listOf(6, 7), plan.replacedPeriods)
        assertTrue(plan.overrides.all { it.subjectCode == "23CSE211" && it.isLabOverride == false })

        val resolved = TimetableOverrideResolver.resolveDaySlots(
            baseSlots = slots.filter { it.dayOfWeek == "MON" },
            overrides = ovrDao.getForDate("2026-12-21"),
            dayKey = "MON"
        )
        val daaBlock = resolved.first { it.slot.startPeriod == 6 }
        assertEquals(2, daaBlock.slot.span)
        assertTrue(daaBlock.isTheory)
        assertFalse(daaBlock.isLab)
        assertEquals("DAA (Theory)", daaBlock.slot.title)

        // Explicit attempt to replace completed 2nd hour at 12:41 PM MUST be ignored
        val ovrDaoPast = FakeDateSlotOverrideDao()
        val cancelDaoPast = FakeReplCancellationDao()
        val replPast = TimetableReplacementEngine(ttDao, ovrDaoPast, cancelDaoPast, zone)
        val pastPlan = replPast.processReplacementMessage(
            MessageEntity(id = 31L, groupName = "S4 CSE B", sender = "CR", text = "2nd hour is DAA", timestamp = mon1241, category = MessageCategory.CLASS_REPLACED, dedupHash = "n2"),
            null
        )
        assertTrue("Completed 2nd hour must not be replaced", pastPlan.replacedPeriods.isEmpty())
        assertTrue(ovrDaoPast.getForDate("2026-12-21").isEmpty())

        // Sent at 10:00 AM (during P2) skips ongoing P2 and replaces P3 & P4 (10:50-12:30) as DAA Theory
        val mon1000 = ZonedDateTime.of(2026, 12, 21, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        val ovrDao10 = FakeDateSlotOverrideDao()
        val cancelDao10 = FakeReplCancellationDao()
        val repl10 = TimetableReplacementEngine(ttDao, ovrDao10, cancelDao10, zone)
        val plan10 = repl10.processReplacementMessage(
            MessageEntity(id = 32L, groupName = "S4 CSE B", sender = "CR", text = text, timestamp = mon1000, category = MessageCategory.CLASS_REPLACED, dedupHash = "n3"),
            null
        )
        assertEquals(listOf(3, 4), plan10.replacedPeriods)
        assertTrue(plan10.overrides.all { it.isLabOverride == false })
    }

    @Test
    fun subjectInRoomAndComeToRoomHalfPeriodVenueChangesWork() = runTest {
        val slots = loadDefaultSlots()
        val ttDao = FakeReplTimetableDao(slots)
        val replEngine = TimetableReplacementEngine(ttDao, FakeDateSlotOverrideDao(), FakeReplCancellationDao(), zone)

        // 1) "daa in s102B" -> CLASS_REPLACED (not OTHER) & updates room to S102B on Tuesday's DAA (P6)
        val tue1000 = ZonedDateTime.of(2026, 12, 22, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        val daaRoomText = "daa in s102B"
        assertEquals(MessageCategory.CLASS_REPLACED, classifier.classify(daaRoomText, tue1000).category)
        assertEquals("S102B", RoomExtractor.extractFirstRoom(daaRoomText))
        val daaPlan = replEngine.processReplacementMessage(
            MessageEntity(id = 40L, groupName = "S4 CSE B", sender = "CR", text = daaRoomText, timestamp = tue1000, category = MessageCategory.CLASS_REPLACED, dedupHash = "v1"),
            null
        )
        assertEquals(listOf(6), daaPlan.replacedPeriods)
        assertEquals("23CSE211", daaPlan.overrides.first().subjectCode)
        assertEquals("S102B", daaPlan.overrides.first().room)
        val daaResolved = TimetableOverrideResolver.resolveDaySlots(
            baseSlots = slots.filter { it.dayOfWeek == "TUE" },
            overrides = daaPlan.overrides,
            dayKey = "TUE"
        ).first { it.slot.startPeriod == 6 }
        assertTrue("Venue-only room update should be tagged RELOCATED", daaResolved.isRelocated)

        // 2) "come to s102B" -> CLASS_REPLACED (NOT TEACHER_ALERT!)
        val comeText = "come to s102B"
        assertEquals(MessageCategory.CLASS_REPLACED, classifier.classify(comeText, tue1000).category)

        // Sent at 1:30 PM (P6 1:20-2:10 is 20% done < 50%) -> changes venue of CURRENT period P6
        val ovrUnder50 = FakeDateSlotOverrideDao()
        val replUnder50 = TimetableReplacementEngine(ttDao, ovrUnder50, FakeReplCancellationDao(), zone)
        val tue1330 = ZonedDateTime.of(2026, 12, 22, 13, 30, 0, 0, zone).toInstant().toEpochMilli()
        val planUnder50 = replUnder50.processReplacementMessage(
            MessageEntity(id = 41L, groupName = "S4 CSE B", sender = "CR", text = comeText, timestamp = tue1330, category = MessageCategory.CLASS_REPLACED, dedupHash = "v2"),
            null
        )
        assertEquals(listOf(6), planUnder50.replacedPeriods)
        assertEquals("S102B", planUnder50.overrides.first().room)
        assertEquals("23CSE211", planUnder50.overrides.first().subjectCode)

        // Sent at 1:50 PM (P6 1:20-2:10 is 60% done >= 50%) -> changes venue of NEXT period P7
        val ovrOver50 = FakeDateSlotOverrideDao()
        val replOver50 = TimetableReplacementEngine(ttDao, ovrOver50, FakeReplCancellationDao(), zone)
        val tue1350 = ZonedDateTime.of(2026, 12, 22, 13, 50, 0, 0, zone).toInstant().toEpochMilli()
        val planOver50 = replOver50.processReplacementMessage(
            MessageEntity(id = 42L, groupName = "S4 CSE B", sender = "CR", text = comeText, timestamp = tue1350, category = MessageCategory.CLASS_REPLACED, dedupHash = "v3"),
            null
        )
        assertEquals(listOf(7), planOver50.replacedPeriods)
        assertEquals("S102B", planOver50.overrides.first().room)
        assertEquals("23MAT216", planOver50.overrides.first().subjectCode)

        // Sent at 12:49 PM (during P5 LB on Tue) -> skips break and changes venue of NEXT period P6
        val ovrBreak = FakeDateSlotOverrideDao()
        val replBreak = TimetableReplacementEngine(ttDao, ovrBreak, FakeReplCancellationDao(), zone)
        val tue1249 = ZonedDateTime.of(2026, 12, 22, 12, 49, 0, 0, zone).toInstant().toEpochMilli()
        val planBreak = replBreak.processReplacementMessage(
            MessageEntity(id = 43L, groupName = "S4 CSE B", sender = "CR", text = comeText, timestamp = tue1249, category = MessageCategory.CLASS_REPLACED, dedupHash = "v4"),
            null
        )
        assertEquals(listOf(6), planBreak.replacedPeriods)
        assertEquals("S102B", planBreak.overrides.first().room)

        // Roll-targeted "roll no 10 come to S102B" MUST still be TEACHER_ALERT
        assertEquals(MessageCategory.TEACHER_ALERT, classifier.classify("roll no 10 come to S102B", tue1000).category)
    }

    @Test
    fun cirAndCodeHrAtClockDefaultRoomsAndFreeHourComeToRoomAndHalfProgressGuidance() = runTest {
        val slots = loadDefaultSlots()
        val ttDao = FakeReplTimetableDao(slots)
        val mon1000 = ZonedDateTime.of(2026, 12, 21, 10, 0, 0, 0, zone).toInstant().toEpochMilli()

        // 1) "cir at 2:10" -> CLASS_REPLACED, P7, defaults to "Soft Skills" + "A307 A&C"
        val cirText = "cir at 2:10"
        assertEquals(MessageCategory.CLASS_REPLACED, classifier.classify(cirText, mon1000).category)
        val cirOvrDao = FakeDateSlotOverrideDao()
        val cirRepl = TimetableReplacementEngine(ttDao, cirOvrDao, FakeReplCancellationDao(), zone)
        val cirPlan = cirRepl.processReplacementMessage(
            MessageEntity(id = 50L, groupName = "S4 CSE B", sender = "CR", text = cirText, timestamp = mon1000, category = MessageCategory.CLASS_REPLACED, dedupHash = "c1"),
            null
        )
        assertEquals(listOf(7), cirPlan.replacedPeriods)
        assertEquals("23LSE211", cirPlan.overrides.first().subjectCode)
        assertEquals("Soft Skills", cirPlan.overrides.first().title)
        assertEquals("A307 A&C", cirPlan.overrides.first().room)

        // 2) "code hr at 2:10" -> defaults to "Code Hr" + "A202 Tejus Lab"
        val codeOvrDao = FakeDateSlotOverrideDao()
        val codeRepl = TimetableReplacementEngine(ttDao, codeOvrDao, FakeReplCancellationDao(), zone)
        val codePlan = codeRepl.processReplacementMessage(
            MessageEntity(id = 51L, groupName = "S4 CSE B", sender = "CR", text = "code hr at 2:10", timestamp = mon1000, category = MessageCategory.CLASS_REPLACED, dedupHash = "c2"),
            null
        )
        assertEquals(listOf(7), codePlan.replacedPeriods)
        assertEquals("Code Hr", codePlan.overrides.first().title)
        assertEquals("A202 Tejus Lab", codePlan.overrides.first().room)

        // 3) "come to s102B" during a free hour (Tuesday P9 SELF_LEARNING 4:00-4:50, even at 4:35 PM > 50%!)
        //    applies immediately ASAP to P9 and shows "Head to S102B"
        val tue1635 = ZonedDateTime.of(2026, 12, 22, 16, 35, 0, 0, zone).toInstant().toEpochMilli()
        val freeOvrDao = FakeDateSlotOverrideDao()
        val freeCancelDao = FakeReplCancellationDao()
        val freeRepl = TimetableReplacementEngine(ttDao, freeOvrDao, freeCancelDao, zone)
        val freePlan = freeRepl.processReplacementMessage(
            MessageEntity(id = 52L, groupName = "S4 CSE B", sender = "CR", text = "come to s102B", timestamp = tue1635, category = MessageCategory.CLASS_REPLACED, dedupHash = "c3"),
            null
        )
        assertEquals(listOf(9), freePlan.replacedPeriods)
        assertEquals("S102B", freePlan.overrides.first().room)
        val resolvedTue = TimetableOverrideResolver.resolveDaySlots(
            baseSlots = slots.filter { it.dayOfWeek == "TUE" },
            overrides = freeOvrDao.getForDate("2026-12-22"),
            dayKey = "TUE"
        ).map { it.slot }
        val freeProgress = TimetableClockHelper.computeLiveProgress(
            todayDate = LocalDate.of(2026, 12, 22),
            nowTime = LocalTime.of(16, 36),
            periods = com.notitia.app.data.timetable.TimetableHeaderMetadata.defaultPeriods(),
            todaySlots = resolvedTue,
            selectedElective = null,
            todayDayKey = "TUE"
        )
        assertTrue(freeProgress.roomGuidanceText.orEmpty().contains("S102B"))

        // 4) After 50% of a regular class (Tue P1 Code Hr 9:00-9:50 at 9:30 AM), Head To switches to next class (P2 IAM A206)
        val tueResolvedBase = slots.filter { it.dayOfWeek == "TUE" }
        val progressAfterHalf = TimetableClockHelper.computeLiveProgress(
            todayDate = LocalDate.of(2026, 12, 22),
            nowTime = LocalTime.of(9, 30),
            periods = com.notitia.app.data.timetable.TimetableHeaderMetadata.defaultPeriods(),
            todaySlots = tueResolvedBase,
            selectedElective = null,
            todayDayKey = "TUE"
        )
        assertTrue(progressAfterHalf.roomGuidanceText.orEmpty().contains("A206"))
        assertTrue(progressAfterHalf.roomGuidanceLabel.orEmpty().contains("Up next"))
    }
}
