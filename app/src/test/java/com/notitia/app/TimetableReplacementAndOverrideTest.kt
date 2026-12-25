package com.notitia.app

import com.notitia.app.data.local.ClassCancellationDao
import com.notitia.app.data.local.ClassCancellationEntity
import com.notitia.app.data.local.DateSlotOverrideDao
import com.notitia.app.data.local.DateSlotOverrideEntity
import com.notitia.app.data.local.MessageCategory
import com.notitia.app.data.local.MessageEntity
import com.notitia.app.data.local.TimetableDao
import com.notitia.app.data.local.TimetableSlotEntity
import com.notitia.app.data.timetable.TimetableDocumentJson
import com.notitia.app.domain.timetable.SubjectMatcher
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

class TimetableReplacementAndOverrideTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    private val json = Json { ignoreUnknownKeys = true }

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
    fun coaTomorrowReplacementAndPreponedMoveUpdateTimetableLive() = runTest {
        val slots = loadDefaultSlots()
        val timetableDao = FakeReplTimetableDao(slots)
        val overrideDao = FakeDateSlotOverrideDao()
        val cancelDao = FakeReplCancellationDao()
        val engine = TimetableReplacementEngine(timetableDao, overrideDao, cancelDao, zone)

        // Wednesday 23 Dec 2026 -> tomorrow is Thursday 24 Dec 2026
        val wedTs = ZonedDateTime.of(2026, 12, 23, 18, 0, 0, 0, zone).toInstant().toEpochMilli()
        val coaMsg = MessageEntity(
            id = 100L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "COA on 6th hour tomorrow",
            timestamp = wedTs,
            category = MessageCategory.CLASS_REPLACED,
            dedupHash = "r1"
        )
        val plan = engine.processReplacementMessage(coaMsg, null)
        assertEquals("2026-12-24", plan.targetDate.toString())
        assertEquals(listOf(6), plan.replacedPeriods)
        assertEquals("23CSE213", plan.subjectCode)

        val thuResolved = TimetableOverrideResolver.resolveDaySlots(
            baseSlots = slots.filter { it.dayOfWeek == "THU" },
            overrides = overrideDao.getForDate("2026-12-24"),
            dayKey = "THU"
        )
        val p6 = thuResolved.first { it.slot.startPeriod == 6 }
        assertEquals("23CSE213", p6.slot.subjectCode)
        assertTrue(p6.isReplaced)
        assertTrue(p6.isTheory)
        assertFalse(p6.isLab)

        // Move "4th hr preponed to 1st hr" on Tuesday (P4 is Soft Skills -> P1)
        val monEvening = ZonedDateTime.of(2026, 12, 21, 20, 0, 0, 0, zone).toInstant().toEpochMilli()
        val moveMsg = MessageEntity(
            id = 101L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "Tomorrow's 4th hr preponed to 1st hr",
            timestamp = monEvening,
            category = MessageCategory.CLASS_REPLACED,
            dedupHash = "r2"
        )
        val movePlan = engine.processReplacementMessage(moveMsg, null)
        assertEquals("2026-12-22", movePlan.targetDate.toString())
        assertEquals(listOf(1), movePlan.replacedPeriods)
        assertEquals(listOf(4), movePlan.cancelledSourcePeriods)
    }

    @Test
    fun theoryReplacingLabExpandsAcrossRestOfLabUnlessTimeConstrained() = runTest {
        val slots = loadDefaultSlots()
        val timetableDao = FakeReplTimetableDao(slots)
        val overrideDao = FakeDateSlotOverrideDao()
        val cancelDao = FakeReplCancellationDao()
        val engine = TimetableReplacementEngine(timetableDao, overrideDao, cancelDao, zone)

        // Monday 21 Dec 2026 has OS Lab on P3-4 (10:50 - 12:30)
        val monTs = ZonedDateTime.of(2026, 12, 21, 9, 0, 0, 0, zone).toInstant().toEpochMilli()

        // Without time constraint: "Probability theory on 3rd hour" replaces P3 AND P4
        val fullLabReplace = MessageEntity(
            id = 200L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "Probability theory on 3rd hour",
            timestamp = monTs,
            category = MessageCategory.CLASS_REPLACED,
            dedupHash = "r3"
        )
        val fullPlan = engine.processReplacementMessage(fullLabReplace, null)
        assertEquals(listOf(3, 4), fullPlan.replacedPeriods)

        val monResolvedFull = TimetableOverrideResolver.resolveDaySlots(
            baseSlots = slots.filter { it.dayOfWeek == "MON" },
            overrides = overrideDao.getForDate("2026-12-21"),
            dayKey = "MON"
        )
        val mergedTheory = monResolvedFull.first { it.slot.startPeriod == 3 }
        assertEquals(2, mergedTheory.slot.span)
        assertEquals("23MAT216", mergedTheory.slot.subjectCode)
        assertTrue(mergedTheory.isTheory)
        assertFalse(mergedTheory.isLab)

        // Now clear and test WITH time constraint: "Probability theory on 3rd hour till 11:40" -> ONLY P3!
        overrideDao.deleteBySourceMessageId(200L)
        val constrainedReplace = MessageEntity(
            id = 201L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "Probability theory on 3rd hour till 11:40",
            timestamp = monTs,
            category = MessageCategory.CLASS_REPLACED,
            dedupHash = "r4"
        )
        val constrainedPlan = engine.processReplacementMessage(constrainedReplace, null)
        assertEquals(listOf(3), constrainedPlan.replacedPeriods)

        val monResolvedPartial = TimetableOverrideResolver.resolveDaySlots(
            baseSlots = slots.filter { it.dayOfWeek == "MON" },
            overrides = overrideDao.getForDate("2026-12-21"),
            dayKey = "MON"
        )
        val p3 = monResolvedPartial.first { it.slot.startPeriod == 3 }
        val p4 = monResolvedPartial.first { it.slot.startPeriod == 4 }
        assertEquals("23MAT216", p3.slot.subjectCode)
        assertTrue(p3.isTheory)
        assertEquals("23CSE214", p4.slot.subjectCode)
        assertTrue(p4.isLab)
        assertTrue(SubjectMatcher.isSlotLab(slots.first { it.dayOfWeek == "MON" && it.startPeriod == 3 }))
    }

    @Test
    fun noOsTheoryReplacedByMathsAndMathsSixthHourSaturday() = runTest {
        val slots = loadDefaultSlots()
        val timetableDao = FakeReplTimetableDao(slots)
        val overrideDao = FakeDateSlotOverrideDao()
        val cancelDao = FakeReplCancellationDao()
        val engine = TimetableReplacementEngine(timetableDao, overrideDao, cancelDao, zone)
        val classifier = com.notitia.app.domain.classifier.RuleBasedMessageClassifier(zone)

        // Thursday 24 Dec 2026 evening -> Saturday 26 Dec 2026 (working day with MON timetable)
        val thuEvening = ZonedDateTime.of(2026, 12, 24, 21, 6, 0, 0, zone).toInstant().toEpochMilli()
        val satOverride = com.notitia.app.data.local.HolidayOverrideEntity(
            dateIso = "2026-12-26",
            isHoliday = false,
            title = "Working Day",
            timetableTemplateDayKey = "MON",
            batchId = "B"
        )

        val replaceText = "no os theory class on saturday, its replaced by maths"
        assertEquals(
            MessageCategory.CLASS_REPLACED,
            classifier.classify(replaceText, thuEvening).category
        )
        val replaceMsg = MessageEntity(
            id = 500L,
            groupName = "S4 CSE B Official",
            sender = "Class Rep",
            text = replaceText,
            timestamp = thuEvening,
            category = MessageCategory.CLASS_REPLACED,
            dedupHash = "sat_rep_1"
        )
        val replacePlan = engine.processReplacementMessage(
            message = replaceMsg,
            mappedGroupSubjectCode = null,
            holidayOverrides = listOf(satOverride)
        )
        assertEquals("2026-12-26", replacePlan.targetDate.toString())
        assertEquals(listOf(7), replacePlan.replacedPeriods)
        assertEquals("23MAT216", replacePlan.subjectCode)
        assertTrue(replacePlan.cancelledSourcePeriods.isEmpty())

        val maths6Text = "maths 6th hour saturday"
        assertEquals(
            MessageCategory.CLASS_REPLACED,
            classifier.classify(maths6Text, thuEvening).category
        )
        val maths6Msg = MessageEntity(
            id = 501L,
            groupName = "S4 CSE B Official",
            sender = "Class Rep",
            text = maths6Text,
            timestamp = thuEvening + 1_000L,
            category = MessageCategory.CLASS_REPLACED,
            dedupHash = "sat_rep_2"
        )
        val maths6Plan = engine.processReplacementMessage(
            message = maths6Msg,
            mappedGroupSubjectCode = null,
            holidayOverrides = listOf(satOverride)
        )
        assertEquals("2026-12-26", maths6Plan.targetDate.toString())
        assertEquals(listOf(6), maths6Plan.replacedPeriods)
        assertEquals("23MAT216", maths6Plan.subjectCode)
        assertTrue(maths6Plan.cancelledSourcePeriods.isEmpty())
    }

    @Test
    fun allSixSaturdayFacultyTutorialLabAndElectiveReplacementCases() = runTest {
        val slots = loadDefaultSlots()
        val timetableDao = FakeReplTimetableDao(slots)
        val overrideDao = FakeDateSlotOverrideDao()
        val cancelDao = FakeReplCancellationDao()
        val engine = TimetableReplacementEngine(timetableDao, overrideDao, cancelDao, zone)
        val classifier = com.notitia.app.domain.classifier.RuleBasedMessageClassifier(zone)
        val malayalam = com.notitia.app.domain.timetable.ElectiveCatalog.findById("23MAL230")

        val thuEvening = ZonedDateTime.of(2026, 12, 24, 21, 18, 0, 0, zone).toInstant().toEpochMilli()
        val satOverride = com.notitia.app.data.local.HolidayOverrideEntity(
            dateIso = "2026-12-26",
            isHoliday = false,
            title = "Working Day",
            timetableTemplateDayKey = "MON",
            batchId = "B"
        )

        // 1. "adm class on saturday cancelled its being taken by deepthi miss" -> only P9 replaced with OS (23CSE214)
        val admText = "adm class on saturday cancelled its being taken by deepthi miss"
        assertEquals(MessageCategory.CLASS_REPLACED, classifier.classify(admText, thuEvening).category)
        val admPlan = engine.processReplacementMessage(
            MessageEntity(id = 601L, groupName = "S4 CSE B", sender = "CR", text = admText, timestamp = thuEvening, category = MessageCategory.CLASS_REPLACED, dedupHash = "s1"),
            mappedGroupSubjectCode = null,
            holidayOverrides = listOf(satOverride)
        )
        assertEquals(listOf(9), admPlan.replacedPeriods)
        assertEquals("23CSE214", admPlan.subjectCode)
        assertTrue(admPlan.cancelledSourcePeriods.isEmpty())

        // 2. "tutorial hour on saturday is being taken by sreeja miss" -> first TUTORIAL (P6) replaced with Probability (23MAT216)
        overrideDao.deleteBySourceMessageId(601L)
        val tutFacultyText = "tutorial hour on saturday is being taken by sreeja miss"
        assertEquals(MessageCategory.CLASS_REPLACED, classifier.classify(tutFacultyText, thuEvening).category)
        val tutPlan = engine.processReplacementMessage(
            MessageEntity(id = 602L, groupName = "S4 CSE B", sender = "CR", text = tutFacultyText, timestamp = thuEvening, category = MessageCategory.CLASS_REPLACED, dedupHash = "s2"),
            mappedGroupSubjectCode = null,
            holidayOverrides = listOf(satOverride)
        )
        assertEquals(listOf(6), tutPlan.replacedPeriods)
        assertEquals("23MAT216", tutPlan.subjectCode)

        // 3. "probability lab on saturday is code hour" -> spans full 2-hour lab (P1-P2) as Code Hr
        overrideDao.deleteBySourceMessageId(602L)
        val codeHrText = "probability lab on saturday is code hour"
        assertEquals(MessageCategory.CLASS_REPLACED, classifier.classify(codeHrText, thuEvening).category)
        val codeHrPlan = engine.processReplacementMessage(
            MessageEntity(id = 603L, groupName = "S4 CSE B", sender = "CR", text = codeHrText, timestamp = thuEvening, category = MessageCategory.CLASS_REPLACED, dedupHash = "s3"),
            mappedGroupSubjectCode = null,
            holidayOverrides = listOf(satOverride)
        )
        assertEquals(listOf(1, 2), codeHrPlan.replacedPeriods)
        assertEquals("23LSE211", codeHrPlan.subjectCode)
        assertEquals("Code Hr", codeHrPlan.overrides.first().title)

        // 4. "os lab on saturday is now daa lab" -> CLASS_REPLACED (not ASSIGNMENT), clamped to OS Lab's 2-hour span (P3-P4)
        overrideDao.deleteBySourceMessageId(603L)
        val daaLabText = "os lab on saturday is now daa lab"
        assertEquals(MessageCategory.CLASS_REPLACED, classifier.classify(daaLabText, thuEvening).category)
        val daaLabPlan = engine.processReplacementMessage(
            MessageEntity(id = 604L, groupName = "S4 CSE B", sender = "CR", text = daaLabText, timestamp = thuEvening, category = MessageCategory.CLASS_REPLACED, dedupHash = "s4"),
            mappedGroupSubjectCode = null,
            holidayOverrides = listOf(satOverride)
        )
        assertEquals(listOf(3, 4), daaLabPlan.replacedPeriods)
        assertEquals("23CSE211", daaLabPlan.subjectCode)

        // 5. "tutorial hour on saturday is free" -> CLASS_CANCELLED
        val tutFreeText = "tutorial hour on saturday is free"
        assertEquals(MessageCategory.CLASS_CANCELLED, classifier.classify(tutFreeText, thuEvening).category)

        // 6. "os theory on saturday is free elective" -> only OS Theory (P7) replaced with user's selected elective
        overrideDao.deleteBySourceMessageId(604L)
        val feText = "os theory on saturday is free elective"
        assertEquals(MessageCategory.CLASS_REPLACED, classifier.classify(feText, thuEvening).category)
        val fePlan = engine.processReplacementMessage(
            MessageEntity(id = 605L, groupName = "S4 CSE B", sender = "CR", text = feText, timestamp = thuEvening, category = MessageCategory.CLASS_REPLACED, dedupHash = "s5"),
            mappedGroupSubjectCode = null,
            selectedElective = malayalam,
            holidayOverrides = listOf(satOverride)
        )
        assertEquals(listOf(7), fePlan.replacedPeriods)
        assertEquals("23MAL230", fePlan.subjectCode)
    }

    @Test
    fun noHolidayWithTillCutoffAndSaturdayClassAreOnlyTill() = runTest {
        val slots = loadDefaultSlots()
        val timetableDao = FakeReplTimetableDao(slots)
        val overrideDao = FakeDateSlotOverrideDao()
        val cancelDao = FakeReplCancellationDao()
        val cancelEngine = TimetableCancellationEngine(timetableDao, cancelDao, zone, overrideDao)
        val classifier = com.notitia.app.domain.classifier.RuleBasedMessageClassifier(zone)

        val thuEvening = ZonedDateTime.of(2026, 12, 24, 21, 0, 0, 0, zone).toInstant().toEpochMilli()

        // 1. "there is class tomorrow till 12:30" -> NO_HOLIDAY + cutoff at 12:30 (cancels afternoon P6..P9)
        val msg1 = "there is class tomorrow till 12:30"
        assertEquals(MessageCategory.NO_HOLIDAY, classifier.classify(msg1, thuEvening).category)
        assertEquals(java.time.LocalTime.of(12, 30), cancelEngine.extractCancellationCutoffTime(msg1))
        val plan1 = cancelEngine.processCancellationMessage(
            message = MessageEntity(id = 701L, groupName = "S4 CSE B", sender = "CR", text = msg1, timestamp = thuEvening, category = MessageCategory.NO_HOLIDAY, dedupHash = "nh1"),
            mappedGroupSubjectCode = null
        )
        assertTrue(plan1.cancellations.isNotEmpty())
        assertTrue(plan1.cancellations.all { (it.periodNumber ?: 0) >= 5 })

        // 2. "on saturday class are only till 1:20pm" -> CLASS_CANCELLED + cutoff at 13:20
        val msg2 = "on saturday class are only till 1:20pm"
        assertEquals(MessageCategory.CLASS_CANCELLED, classifier.classify(msg2, thuEvening).category)
        assertEquals(java.time.LocalTime.of(13, 20), cancelEngine.extractCancellationCutoffTime(msg2))
        val satOverride = com.notitia.app.data.local.HolidayOverrideEntity(
            dateIso = "2026-12-26",
            isHoliday = false,
            title = "Working Day",
            timetableTemplateDayKey = "MON",
            batchId = "B"
        )
        val plan2 = cancelEngine.processCancellationMessage(
            message = MessageEntity(id = 702L, groupName = "S4 CSE B", sender = "CR", text = msg2, timestamp = thuEvening, category = MessageCategory.CLASS_CANCELLED, dedupHash = "nh2"),
            mappedGroupSubjectCode = null,
            holidayOverrides = listOf(satOverride)
        )
        assertTrue(plan2.cancellations.isNotEmpty())
        assertTrue(plan2.cancellations.all { (it.periodNumber ?: 0) >= 6 })
    }

    @Test
    fun ordinalSubjectTargetingMoveToTutorialBadgesGuidanceAndNotificationTextsWork() = runTest {
        val slots = loadDefaultSlots()
        val timetableDao = FakeReplTimetableDao(slots)
        val overrideDao = FakeDateSlotOverrideDao()
        val cancelDao = FakeReplCancellationDao()
        val replEngine = TimetableReplacementEngine(timetableDao, overrideDao, cancelDao, zone)
        val cancelEngine = TimetableCancellationEngine(timetableDao, cancelDao, zone, overrideDao)
        val classifier = com.notitia.app.domain.classifier.RuleBasedMessageClassifier(zone)

        // Friday 2026-12-18 (non-holiday!): has TWO COA slots (P3 & P6), Tutorial at P8
        val friMorning = ZonedDateTime.of(2026, 12, 18, 9, 5, 0, 0, zone).toInstant().toEpochMilli()

        // 1. "2nd COA replaced by OS" -> ONLY P6 (NOT P3!)
        val repText = "2nd COA replaced by OS"
        assertEquals(MessageCategory.CLASS_REPLACED, classifier.classify(repText, friMorning).category)
        val repPlan = replEngine.processReplacementMessage(
            MessageEntity(id = 801L, groupName = "S4 CSE B", sender = "CR", text = repText, timestamp = friMorning, category = MessageCategory.CLASS_REPLACED, dedupHash = "o1"),
            mappedGroupSubjectCode = null
        )
        assertEquals(listOf(6), repPlan.replacedPeriods)
        assertEquals("23CSE214", repPlan.subjectCode)
        assertEquals("23CSE213", repPlan.replacedFromByPeriod[6])

        // Check REPLACED tag vs ADDED tag in TimetableOverrideResolver
        val friBase = slots.filter { it.dayOfWeek == "FRI" }
        val resolvedRep = TimetableOverrideResolver.resolveDaySlots(friBase, repPlan.overrides, "FRI")
        val p6Resolved = resolvedRep.first { it.slot.startPeriod == 6 }
        assertTrue(p6Resolved.replacedNonFreeSlot)

        // Check replacement notification text
        val repNotif = com.notitia.app.domain.reminder.ClassCancelledNotifier.formatReplacementSummary(
            repPlan.overrides, repPlan.sourceCancellations, repPlan.replacedFromByPeriod
        )
        assertEquals("COA was replaced by Operating Systems for 6th Hour", repNotif)

        // 2. "1st COA replaced by DAA" -> ONLY P3 (NOT both!)
        overrideDao.deleteBySourceMessageId(801L)
        val rep1Plan = replEngine.processReplacementMessage(
            MessageEntity(id = 802L, groupName = "S4 CSE B", sender = "CR", text = "1st COA replaced by DAA", timestamp = friMorning, category = MessageCategory.CLASS_REPLACED, dedupHash = "o2"),
            mappedGroupSubjectCode = null
        )
        assertEquals(listOf(3), rep1Plan.replacedPeriods)
        assertEquals("23CSE211", rep1Plan.subjectCode)

        // 3. "2nd COA cancelled" -> ONLY P6 (NOT P3!)
        overrideDao.deleteBySourceMessageId(802L)
        val cancel2Plan = cancelEngine.processCancellationMessage(
            MessageEntity(id = 803L, groupName = "S4 CSE B", sender = "CR", text = "2nd COA cancelled", timestamp = friMorning, category = MessageCategory.CLASS_CANCELLED, dedupHash = "o3"),
            mappedGroupSubjectCode = null
        )
        assertEquals(listOf(6), cancel2Plan.cancellations.mapNotNull { it.periodNumber })
        val cancelNotif = com.notitia.app.domain.reminder.ClassCancelledNotifier.formatCancellationSummary(cancel2Plan.cancellations)
        assertEquals("COA on 6th Hour was cancelled", cancelNotif)

        // 4. "3rd daa moved to tutorial hour" -> CLASS_REPLACED, sees previously-added 3rd DAA and moves to P8 (Tutorial)
        // First set up Thursday (which has DAA P1-P3 and add 2 more DAA slots? Use Friday: base has 1 DAA at P1, add P2 and P7 DAA overrides = 3 DAAs, Tutorial at P8)
        cancelDao.deleteBySourceMessageId(803L)
        overrideDao.insert(com.notitia.app.data.local.DateSlotOverrideEntity(id = 9001L, dateIso = "2026-12-18", periodNumber = 2, subjectCode = "23CSE211", title = "DAA", room = "S-102", colorHex = "#C7F0C7", isLabOverride = false, sourceMessageId = 810L, createdAt = friMorning - 60_000L, batchId = "B"))
        overrideDao.insert(com.notitia.app.data.local.DateSlotOverrideEntity(id = 9002L, dateIso = "2026-12-18", periodNumber = 7, subjectCode = "23CSE211", title = "DAA", room = "S-102", colorHex = "#C7F0C7", isLabOverride = false, sourceMessageId = 811L, createdAt = friMorning - 50_000L, batchId = "B"))

        val moveTutText = "3rd daa moved to tutorial hour"
        assertEquals(MessageCategory.CLASS_REPLACED, classifier.classify(moveTutText, friMorning).category)
        val moveTutPlan = replEngine.processReplacementMessage(
            MessageEntity(id = 812L, groupName = "S4 CSE B", sender = "CR", text = moveTutText, timestamp = friMorning, category = MessageCategory.CLASS_REPLACED, dedupHash = "o4"),
            mappedGroupSubjectCode = null
        )
        assertEquals(listOf(8), moveTutPlan.replacedPeriods)
        assertEquals("23CSE211", moveTutPlan.subjectCode)
        assertEquals(listOf(7), moveTutPlan.cancelledSourcePeriods)

        // Check ADDED tag when replacing a free TUTORIAL hour (P8)
        val resolvedTut = TimetableOverrideResolver.resolveDaySlots(friBase, moveTutPlan.overrides, "FRI")
        val p8Resolved = resolvedTut.first { it.slot.startPeriod == 8 }
        assertTrue(p8Resolved.isMovedOverride)
        assertTrue(!p8Resolved.replacedNonFreeSlot)

        // 5. Head-to guidance shows subject NAME + (Theory)/(Lab), not raw code
        val codeOnlySlot = friBase.first { it.subjectCode == "23CSE213" && it.startPeriod == 3 }
        assertEquals("COA (Theory)", com.notitia.app.domain.timetable.TimetableClockHelper.resolveSlotGuidanceDisplay(codeOnlySlot, null, "FRI"))
        val monLabSlot = slots.first { it.dayOfWeek == "MON" && it.subjectCode == "23CSE214" && it.span == 2 }
        assertEquals("OS Lab", com.notitia.app.domain.timetable.TimetableClockHelper.resolveSlotGuidanceDisplay(monLabSlot, null, "MON"))

        // Verify live progress Now / Next use readable names (never raw subject codes like 23CSE213)
        val liveProg = com.notitia.app.domain.timetable.TimetableClockHelper.computeLiveProgress(
            todayDate = java.time.LocalDate.of(2026, 12, 18),
            nowTime = java.time.LocalTime.of(9, 15),
            periods = com.notitia.app.data.timetable.TimetableHeaderMetadata.defaultPeriods(),
            todaySlots = friBase,
            selectedElective = null,
            todayDayKey = "FRI"
        )
        assertTrue("Expected readable name in Now headline, got: ${liveProg.headline}", liveProg.headline.contains("DAA") && !liveProg.headline.contains("23CSE211"))
        assertTrue("Expected readable name in Next label, got: ${liveProg.nextHourLabel}", liveProg.nextHourLabel.contains("Operating Systems") && !liveProg.nextHourLabel.contains("23CSE214"))
    }

    @Test
    fun bringItemsClassifyAsAlertOnlyAndNeverMergeAsExtensions() {
        val classifier = com.notitia.app.domain.classifier.RuleBasedMessageClassifier(zone)
        val refMillis = ZonedDateTime.of(2026, 12, 18, 10, 0, 0, 0, zone).toInstant().toEpochMilli()

        assertEquals(MessageCategory.BRING_ITEM, classifier.classify("bring laptop for lab", refMillis).category)
        assertEquals(MessageCategory.BRING_ITEM, classifier.classify("bring lab copy for probability", refMillis).category)
        assertEquals(MessageCategory.BRING_ITEM, classifier.classify("Bring OS lab manual tomorrow", refMillis).category)
        assertEquals(MessageCategory.BRING_ITEM, classifier.classify("Don't forget to bring laptop and charger tomorrow", refMillis).category)
        assertEquals(MessageCategory.BRING_ITEM, classifier.classify("No laptop, no lab tomorrow", refMillis).category)

        // Combined bring + real submission/assignment must still stay ASSIGNMENT
        assertEquals(
            MessageCategory.ASSIGNMENT,
            classifier.classify("Bring OS lab manual and submit assignment 3 tomorrow", refMillis).category
        )

        // Safeguard in AssignmentMerger: bring-only phrasing never merges into an existing item
        val existingTodo = com.notitia.app.data.local.TodoItemEntity(
            id = 1L,
            groupName = "S4 CSE B",
            category = MessageCategory.ASSIGNMENT,
            title = "bring laptop for lab",
            createdAt = refMillis - 60_000L,
            batchId = "B"
        )
        val match = com.notitia.app.domain.ingestion.AssignmentMerger.findMatch(
            incomingText = "bring lab copy for probability",
            incomingGroup = "S4 CSE B",
            incomingSubject = "23MAT216",
            isReminder = false,
            existingAssignments = listOf(existingTodo)
        )
        assertEquals(null, match)
    }

    @Test
    fun trainingEdgeCasesMultiClauseEveningFallbackMoveOverCancelFirstLabAndAdvisoryWork() = runTest {
        val slots = loadDefaultSlots()
        val timetableDao = FakeReplTimetableDao(slots)
        val overrideDao = FakeDateSlotOverrideDao()
        val cancelDao = FakeReplCancellationDao()
        val replEngine = TimetableReplacementEngine(timetableDao, overrideDao, cancelDao, zone)
        val cancelEngine = TimetableCancellationEngine(timetableDao, cancelDao, zone, overrideDao)

        // 1. Evening message (9:41 PM on Wed 23 Dec) without day -> assumes next day (Thu 24 Dec);
        // "Literature on 8th hour and daa class on 7th hour tomorrow" -> BOTH visible, DAA is THEORY (not LAB), ADDED tag!
        val wedNight = ZonedDateTime.of(2026, 12, 23, 21, 41, 0, 0, zone).toInstant().toEpochMilli()
        val splitMsg = MessageEntity(
            id = 300L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "Literature on 8th hour and daa class on 7th hour tomorrow",
            timestamp = wedNight,
            category = MessageCategory.CLASS_REPLACED,
            dedupHash = "tr1"
        )
        replEngine.processReplacementMessage(splitMsg, null)
        val thuResolved = TimetableOverrideResolver.resolveDaySlots(
            baseSlots = slots.filter { it.dayOfWeek == "THU" },
            overrides = overrideDao.getForDate("2026-12-24"),
            dayKey = "THU"
        )
        val p7 = thuResolved.first { it.slot.startPeriod == 7 }
        val p8 = thuResolved.first { it.slot.startPeriod == 8 }
        assertEquals("23CSE211", p7.slot.subjectCode)
        assertEquals(1, p7.slot.span)
        assertTrue(p7.isTheory)
        assertFalse(p7.isLab)
        assertFalse(p7.isMovedOverride)
        assertEquals("23ENG232", p8.slot.subjectCode)
        assertEquals(1, p8.slot.span)
        assertTrue(p8.isTheory)
        assertFalse(p8.isMovedOverride)

        // 2. Evening "OS Lab on 7th and 8th hour" without day -> assumes tomorrow (Thu 24 Dec) & overwrites P7-8 as latest!
        val osLabNight = MessageEntity(
            id = 301L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "OS Lab on 7th and 8th hour",
            timestamp = wedNight + 60_000L,
            category = MessageCategory.CLASS_REPLACED,
            dedupHash = "tr2"
        )
        replEngine.processReplacementMessage(osLabNight, null)
        val thuUpdated = TimetableOverrideResolver.resolveDaySlots(
            baseSlots = slots.filter { it.dayOfWeek == "THU" },
            overrides = overrideDao.getForDate("2026-12-24"),
            dayKey = "THU"
        )
        val p78 = thuUpdated.first { it.slot.startPeriod == 7 }
        assertEquals("23CSE214", p78.slot.subjectCode)
        assertEquals(2, p78.slot.span)
        assertTrue(p78.isLab)
        assertFalse(p78.isMovedOverride)

        // 3. Cancellation followed by newer Move onto that cancelled class: "Daa class cancelled tomorrow" -> "Daa theory moved to 1st hour tomorrow"
        val cancelThuDaa = MessageEntity(
            id = 302L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "Daa class cancelled tomorrow",
            timestamp = wedNight + 120_000L,
            category = MessageCategory.CLASS_CANCELLED,
            dedupHash = "tr3"
        )
        cancelEngine.processCancellationMessage(cancelThuDaa, null)
        assertTrue(cancelDao.getActiveForDate("2026-12-24").any { it.periodNumber == 1 })

        val moveDaaP1 = MessageEntity(
            id = 303L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "Daa theory moved to 1st hour tomorrow",
            timestamp = wedNight + 180_000L,
            category = MessageCategory.CLASS_REPLACED,
            dedupHash = "tr4"
        )
        replEngine.processReplacementMessage(moveDaaP1, null)
        // P1 cancellation MUST be cleared so moved Daa theory renders live, and P1 has MOVED + THEORY!
        assertFalse(cancelDao.getActiveForDate("2026-12-24").any { it.periodNumber == 1 })
        val thuAfterMove = TimetableOverrideResolver.resolveDaySlots(
            baseSlots = slots.filter { it.dayOfWeek == "THU" },
            overrides = overrideDao.getForDate("2026-12-24"),
            dayKey = "THU"
        )
        val p1Moved = thuAfterMove.first { it.slot.startPeriod == 1 }
        assertEquals("23CSE211", p1Moved.slot.subjectCode)
        assertTrue(p1Moved.isMovedOverride)
        assertTrue(p1Moved.isTheory)

        // 4. Cross-day multi-clause move: "Today's 6th hr COA is postponed to Tuesday 6th hr.\nAnd 7th hr Maths is postponed to Monday 6th hr."
        val satMorning = ZonedDateTime.of(2026, 12, 26, 11, 51, 0, 0, zone).toInstant().toEpochMilli()
        val crossDayMsg = MessageEntity(
            id = 304L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "Today's 6th hr COA is postponed to Tuesday 6th hr.\nAnd 7th hr Maths is postponed to Monday 6th hr.",
            timestamp = satMorning,
            category = MessageCategory.CLASS_REPLACED,
            dedupHash = "tr5"
        )
        replEngine.processReplacementMessage(crossDayMsg, null)
        assertEquals("23CSE213", overrideDao.getForDate("2026-12-29").first { it.periodNumber == 6 }.subjectCode)
        assertEquals("23MAT216", overrideDao.getForDate("2026-12-28").first { it.periodNumber == 6 }.subjectCode)

        // 5. Shifted clock range: "7th hour (23MAT216) preponed to 1:30 - 2:20" -> moves to P6 (1:20-2:10) & cancels P7
        val wedMorning = ZonedDateTime.of(2026, 12, 23, 10, 6, 0, 0, zone).toInstant().toEpochMilli()
        val preponeMsg = MessageEntity(
            id = 305L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "7th hour (23MAT216) preponed to 1:30 - 2:20",
            timestamp = wedMorning,
            category = MessageCategory.CLASS_REPLACED,
            dedupHash = "tr6"
        )
        val preponePlan = replEngine.processReplacementMessage(preponeMsg, null)
        assertEquals(listOf(6), preponePlan.replacedPeriods)
        assertEquals(listOf(7), preponePlan.cancelledSourcePeriods)

        // 6. Generic "lab cancelled today" without subject -> cancels the entire FIRST lab block on Wed (P1 & P2)
        val genericLabMsg = MessageEntity(
            id = 306L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "Lab cancelled today",
            timestamp = wedMorning + 10_000L,
            category = MessageCategory.CLASS_CANCELLED,
            dedupHash = "tr7"
        )
        val labPlan = cancelEngine.processCancellationMessage(genericLabMsg, null)
        assertEquals(listOf(1, 2), labPlan.cancellations.mapNotNull { it.periodNumber }.sorted())

        // 7. "Advisory meeting tmrw at 12:30" -> places Advisory Meeting at P5 (12:30-1:20) tomorrow
        val advMsg = MessageEntity(
            id = 307L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "Advisory meeting tmrw at 12:30",
            timestamp = wedMorning + 20_000L,
            category = MessageCategory.CLASS_REPLACED,
            dedupHash = "tr8"
        )
        val advPlan = replEngine.processReplacementMessage(advMsg, null)
        assertEquals("2026-12-24", advPlan.targetDate.toString())
        assertEquals(listOf(5), advPlan.replacedPeriods)
        assertEquals("ADVISORY", advPlan.subjectCode)
    }
}

internal class FakeReplTimetableDao(initial: List<TimetableSlotEntity>) : TimetableDao {
    private val flow = MutableStateFlow(initial)
    override fun observeAll(): Flow<List<TimetableSlotEntity>> = flow
    override suspend fun getSlotsForDay(dayOfWeek: String): List<TimetableSlotEntity> =
        flow.value.filter { it.dayOfWeek == dayOfWeek }.sortedBy { it.startPeriod }
    override suspend fun getAllSnapshot(): List<TimetableSlotEntity> = flow.value
    override suspend fun count(): Int = flow.value.size
    override suspend fun insertAll(slots: List<TimetableSlotEntity>) { flow.value = slots }
    override suspend fun update(slot: TimetableSlotEntity) {
        flow.value = flow.value.map { if (it.id == slot.id) slot else it }
    }
    override suspend fun countForBatch(batchId: String): Int = flow.value.count { it.batchId == batchId }
    override suspend fun clearBatch(batchId: String) { flow.value = flow.value.filter { it.batchId != batchId } }
    override suspend fun clearAll() { flow.value = emptyList() }
}

internal class FakeDateSlotOverrideDao : DateSlotOverrideDao {
    private val list = mutableListOf<DateSlotOverrideEntity>()
    private val flow = MutableStateFlow<List<DateSlotOverrideEntity>>(emptyList())
    private var nextId = 1L

    override fun observeAll(): Flow<List<DateSlotOverrideEntity>> = flow
    override suspend fun getForDate(dateIso: String): List<DateSlotOverrideEntity> =
        list.filter { it.dateIso == dateIso }.sortedBy { it.periodNumber }
    override suspend fun insert(override: DateSlotOverrideEntity): Long {
        val id = nextId++
        list.add(override.copy(id = id))
        flow.value = list.toList()
        return id
    }
    override suspend fun deleteByBatchDateAndPeriod(batchId: String, dateIso: String, periodNumber: Int) {
        list.removeAll { it.batchId == batchId && it.dateIso == dateIso && it.periodNumber == periodNumber }
        flow.value = list.toList()
    }
    override suspend fun deleteByDateAndPeriod(dateIso: String, periodNumber: Int) {
        list.removeAll { it.dateIso == dateIso && it.periodNumber == periodNumber }
        flow.value = list.toList()
    }
    override suspend fun deleteBySourceMessageId(messageId: Long) {
        list.removeAll { it.sourceMessageId == messageId }
        flow.value = list.toList()
    }
}

internal class FakeReplCancellationDao : ClassCancellationDao {
    private val list = mutableListOf<ClassCancellationEntity>()
    private val flow = MutableStateFlow<List<ClassCancellationEntity>>(emptyList())
    private var nextId = 1L

    override fun observeActive(): Flow<List<ClassCancellationEntity>> = flow
    override suspend fun getActiveForDate(dateIso: String): List<ClassCancellationEntity> =
        list.filter { it.dateIso == dateIso && it.isActive }
    override suspend fun insert(cancellation: ClassCancellationEntity): Long {
        val id = nextId++
        list.add(cancellation.copy(id = id))
        flow.value = list.filter { it.isActive }
        return id
    }
    override suspend fun setActive(id: Long, active: Boolean) {
        val idx = list.indexOfFirst { it.id == id }
        if (idx >= 0) {
            list[idx] = list[idx].copy(isActive = active)
            flow.value = list.filter { it.isActive }
        }
    }
    override suspend fun deleteBySourceMessageId(messageId: Long) {
        list.removeAll { it.sourceMessageId == messageId }
        flow.value = list.filter { it.isActive }
    }
    override suspend fun deleteByDateAndPeriod(dateIso: String, periodNumber: Int) {
        list.removeAll { it.dateIso == dateIso && it.periodNumber == periodNumber }
        flow.value = list.filter { it.isActive }
    }
    override suspend fun deleteByBatchDateAndPeriod(batchId: String, dateIso: String, periodNumber: Int) {
        list.removeAll { it.batchId == batchId && it.dateIso == dateIso && it.periodNumber == periodNumber }
        flow.value = list.filter { it.isActive }
    }
    override suspend fun deleteMatchingForBatch(batchId: String, dateIso: String, subjectCode: String, periodNumber: Int?) {
        list.removeAll { it.batchId == batchId && it.dateIso == dateIso && it.subjectCode == subjectCode && it.periodNumber == periodNumber }
        flow.value = list.filter { it.isActive }
    }
    override suspend fun deleteMatching(dateIso: String, subjectCode: String, periodNumber: Int?) {
        list.removeAll { it.dateIso == dateIso && it.subjectCode == subjectCode && it.periodNumber == periodNumber }
        flow.value = list.filter { it.isActive }
    }
}
