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
import com.notitia.app.data.local.TodoItemEntity
import com.notitia.app.data.timetable.TimetableDocumentJson
import com.notitia.app.domain.classifier.RuleBasedMessageClassifier
import com.notitia.app.domain.ingestion.GroupImportanceDetector
import com.notitia.app.domain.timetable.ElectiveCatalog
import com.notitia.app.domain.timetable.HolidayOverrideEngine
import com.notitia.app.domain.timetable.SubjectMatcher
import com.notitia.app.domain.timetable.TimetableCancellationEngine
import com.notitia.app.domain.timetable.TimetableOverrideResolver
import com.notitia.app.domain.timetable.TimetableReplacementEngine
import com.notitia.app.service.ParsedWhatsAppMessage
import com.notitia.app.ui.screens.TasksViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class FiveHundredEdgeCaseStressTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    private val classifier = RuleBasedMessageClassifier(zone)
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
    fun stressTest500EdgeAndSuperEdgeCasesAcrossEntirePipeline() = runTest {
        val monMorning = ZonedDateTime.of(2026, 12, 21, 9, 15, 0, 0, zone).toInstant().toEpochMilli()
        val monNight = ZonedDateTime.of(2026, 12, 21, 21, 30, 0, 0, zone).toInstant().toEpochMilli()
        val failures = mutableListOf<String>()
        var totalCases = 0

        // 1. Classifier Super Edge + Edge Cases (~220 cases)
        val classifierCases = buildClassifierEdgeCases(monMorning)
        for ((idx, triple) in classifierCases.withIndex()) {
            totalCases++
            val (text, expected, tag) = triple
            val actual = classifier.classify(text, monMorning).category
            if (actual != expected) {
                failures += "[CLS#$idx $tag] '$text' -> expected $expected, got $actual"
            }
        }

        // 2. Subject, Slang, Half-Word & Elective Filtering Cases (~120 cases)
        val malayalam = ElectiveCatalog.findById("23MAL230")!!
        val literature = ElectiveCatalog.findById("23ENG232_S103")!!
        val subjectCases = listOf(
            Triple("23MAT216 class off", "23MAT216", false),
            Triple("prp quiz Friday", "23MAT216", false),
            Triple("probab assignment tomorrow", "23MAT216", false),
            Triple("sreeja ma'am won't take 2nd hr", "23MAT216", false),
            Triple("os lab postponed", "23CSE214", false),
            Triple("deepthi mam cancelled", "23CSE214", false),
            Triple("operating sys record due", "23CSE214", false),
            Triple("daa theory shifted to 6th hr", "23CSE211", false),
            Triple("dsa lab submission Monday", "23CSE211", false),
            Triple("algorit tutorial 4 due", "23CSE211", false),
            Triple("remya ma'am class off", "23CSE211", false),
            Triple("coa viva tomorrow", "23CSE213", false),
            Triple("sethulekshmi ma'am absent", "23CSE213", false),
            Triple("organiz class cancelled", "23CSE213", false),
            Triple("fai class on 5th period", "23CSE401", false),
            Triple("artific intel quiz", "23CSE401", false),
            Triple("geethu ma'am on leave", "23CSE401", false),
            Triple("apti cancelled tomorrow", "23LSE211", false),
            Triple("verbal hr off today", "23LSE211", false),
            Triple("coding hr moved to 8th hr", "23LSE211", false),
            Triple("soft skill assignment", "23LSE211", false),
            Triple("adm combined cancelled", "ADM", false),
            Triple("ramayana class today", "ADM", false),
            Triple("iam hour cancelled", "IAM", false)
        )
        val slangSuffixes = listOf("today", "tomorrow", "by 5pm", "at 10:30 am", "on Friday")
        for (base in subjectCases) {
            for (suffix in slangSuffixes) {
                totalCases++
                val text = "${base.first} $suffix"
                val analysis = SubjectMatcher.analyze(text, null, malayalam)
                if (!analysis.subjectCodes.contains(base.second) || analysis.isOnlyUnselectedElective != base.third) {
                    failures += "[SUBJ] '$text' -> got codes=${analysis.subjectCodes}, unselected=${analysis.isOnlyUnselectedElective}"
                }
            }
        }
        // Elective isolation edge cases
        val electiveCrossCases = listOf(
            Triple("Sanskrit assignment due tomorrow", malayalam, true),
            Triple("Bhagavad Gita class cancelled today", malayalam, true),
            Triple("Business communication homework due", literature, true),
            Triple("Regional short stories class cancelled", literature, true),
            Triple("Literature homework submission on 1st jan", literature, false),
            Triple("Literat class on 4th hour", literature, false),
            Triple("Malayalam class off tomorrow", malayalam, false),
            Triple("Sanskrit & DAA classes cancelled", malayalam, false)
        )
        for ((text, elec, expectUnselected) in electiveCrossCases) {
            totalCases++
            val res = SubjectMatcher.analyze(text, null, elec)
            if (res.isOnlyUnselectedElective != expectUnselected) {
                failures += "[ELEC ${elec.code}] '$text' -> expected unselected=$expectUnselected, got ${res.isOnlyUnselectedElective}"
            }
        }

        // 3. Group Importance + Subject Name Popup Gate (~60 cases)
        val popupCases = buildGroupPopupEdgeCases(monMorning)
        for ((groupName, msgText, expectPopup) in popupCases) {
            totalCases++
            val actual = GroupImportanceDetector.shouldPromptGroupWatch(
                groupName = groupName,
                messages = listOf(ParsedWhatsAppMessage("Sender", msgText, monMorning)),
                classifier = classifier
            )
            if (actual != expectPopup) {
                failures += "[POPUP] group='$groupName' msg='$msgText' -> expected=$expectPopup, got=$actual"
            }
        }

        // 4. Timetable Engines (Cancellation, Replacement, Cutoff, Holiday, Rollover) (~80 cases)
        val baseSlots = loadDefaultSlots()
        val timetableDao = FakeEdgeTimetableDao(baseSlots)
        val overrideDao = FakeEdgeDateSlotOverrideDao()
        val cancelDao = FakeEdgeCancellationDao()
        val holidayDao = FakeEdgeHolidayOverrideDao()
        val cancelEngine = TimetableCancellationEngine(timetableDao, cancelDao, zone, overrideDao)
        val replEngine = TimetableReplacementEngine(timetableDao, overrideDao, cancelDao, zone)
        val holidayEngine = HolidayOverrideEngine(holidayDao, zone)

        val engineChecks = buildEngineEdgeCases(
            monMorning, monNight, timetableDao, overrideDao, cancelDao, holidayDao, cancelEngine, replEngine, holidayEngine
        )
        totalCases += engineChecks.first
        failures += engineChecks.second

        // 5. Task Priority Sorting & Due Date Ordering (~30 checks)
        val baseNow = ZonedDateTime.of(2026, 12, 24, 11, 0, 0, 0, zone).toInstant().toEpochMilli()
        for (offsetHour in 1..20) {
            totalCases++
            val soonDue = TodoItemEntity(1L, null, "OS", MessageCategory.ASSIGNMENT, "Soon", dueAtMillis = baseNow + offsetHour * 3_600_000L, createdAt = 100L)
            val laterDue = TodoItemEntity(2L, null, "DAA", MessageCategory.ASSIGNMENT, "Later", dueAtMillis = baseNow + (offsetHour + 24) * 3_600_000L, createdAt = 200L)
            val undated = TodoItemEntity(3L, null, "COA", MessageCategory.ASSIGNMENT, "NoDate", dueAtMillis = null, createdAt = 300L)
            val expired = TodoItemEntity(4L, null, "PRP", MessageCategory.ASSIGNMENT, "Expired", dueAtMillis = baseNow - 3_600_000L, createdAt = 400L)
            val doneEarly = TodoItemEntity(5L, null, "AI", MessageCategory.ASSIGNMENT, "Done", dueAtMillis = baseNow + 1_800_000L, isDone = true, createdAt = 500L)

            val sorted = TasksViewModel.sortAssignmentsForDisplay(
                listOf(doneEarly, expired, undated, laterDue, soonDue),
                nowMillis = baseNow
            )
            val order = sorted.map { it.id }
            val expectedOrder = listOf(1L, 2L, 3L, 4L, 5L)
            if (order != expectedOrder) {
                failures += "[SORT #$offsetHour] expected $expectedOrder, got $order"
            }
        }
        // Optimistic 2s hold: committed isDone=false keeps position even while optimistic override is true
        totalCases++
        run {
            val itemA = TodoItemEntity(10L, null, "OS", MessageCategory.ASSIGNMENT, "A", dueAtMillis = baseNow + 10_000L, isDone = true)
            val itemB = TodoItemEntity(11L, null, "DAA", MessageCategory.ASSIGNMENT, "B", dueAtMillis = baseNow + 20_000L, isDone = false)
            val sortedOptimistic = TasksViewModel.sortAssignmentsForDisplay(
                listOf(itemA, itemB),
                committedDoneById = mapOf(10L to false, 11L to false),
                nowMillis = baseNow
            )
            if (sortedOptimistic.map { it.id } != listOf(10L, 11L)) {
                failures += "[SORT OPTIMISTIC] itemA jumped before 2s delay!"
            }
        }

        assertTrue("Expected >= 500 edge/super-edge cases, ran only $totalCases", totalCases >= 500)
        assertTrue(
            "${failures.size}/$totalCases edge failures:\n${failures.take(40).joinToString("\n")}",
            failures.isEmpty()
        )
    }

    private fun buildClassifierEdgeCases(ts: Long): List<Triple<String, MessageCategory, String>> {
        val list = mutableListOf<Triple<String, MessageCategory, String>>()

        val questions = listOf(
            "Is OS lab cancelled tomorrow?",
            "is 4th hr DAA cancelled?",
            "Are classes off today due to rain?",
            "Will COA lecture happen on 3rd period?",
            "Did Deepthi ma'am cancel class?",
            "Does anyone know if tomorrow is holiday?",
            "Do we have advisory today?",
            "Can someone send DAA assignment 2 questions?",
            "Could you check if labsheet 4 deadline extended?",
            "Anyone submitted OS record yet?",
            "What is the due date for probability homework?",
            "When is DSA viva?",
            "Where is today's COA class?",
            "How many questions in math tutorial?",
            "Why is 6th hr cancelled?",
            "OS class cancelled today??",
            "Tomorrow holiday?",
            "Lab today?",
            "No class after 1:20?",
            "Submission extended to Monday?",
            "Guys is there class on Saturday?"
        )
        questions.forEach { list += Triple(it, MessageCategory.QUESTION, "QUESTION") }

        val cancellations = listOf(
            "2nd hr is cancelled",
            "Today's 8th hr is cancelled",
            "Tomorrow's 6th hr (probability) & 8th hr (aptitude) is cancelled",
            "Tomorrow's 4th hour DAA cancelled",
            "Tomorrow's 7th hour verbal cancelled",
            "No OS class today",
            "No lecture for DAA tomorrow morning",
            "No lab session today afternoon",
            "No tutorial hour on Friday",
            "Deepthi ma'am won't be taking class today",
            "Remya mam won't take DAA lecture tomorrow",
            "Sethulekshmi sir is absent today",
            "Geethu ma'am is on leave tomorrow",
            "Prof is sick, 3rd period called off",
            "Classes cancelled after 10:40",
            "All classes off after 1:20 pm today",
            "No classes after 12:30",
            "Classes only till 10:40 today",
            "College till 12:30 only",
            "5th hr will be free today",
            "Tomorrow 8th period is free",
            "Advisory hour is cancelled today",
            "OS lecture called off",
            "First period cancelled",
            "Last hour is cancelled tomorrow"
        )
        cancellations.forEach { list += Triple(it, MessageCategory.CLASS_CANCELLED, "CANCEL") }

        val replacements = listOf(
            "COA on 6th hour tomorrow",
            "Daa theory moved to 9th hour tomorrow",
            "Os theory moved to 8th hour",
            "Literature class on 4th hour",
            "OS Lab on 7th and 8th hour",
            "OS Lab on 7th and 8th hour tomorrow",
            "Literature on 8th hour and daa class on 7th hour tomorrow",
            "Today's 6th hr COA is postponed to Tuesday 6th hr.\nAnd 7th hr Maths is postponed to Monday 6th hr.",
            "Probability theory on 3rd hr instead of OS lab",
            "3rd hour replaced with DAA",
            "AI shifted to 4th period today",
            "COA preponed to 1st hour",
            "Maths extra class at 4:00 pm",
            "DSA lab tomorrow from 10:50 to 12:30",
            "Deepthi ma'am will take the 6th hour today",
            "Advisory meeting at 8th hr today",
            "OS lab postponed to Friday 3rd and 4th hr",
            "Daa class cancelled tomorrow\nDaa theory moved to 1st hour tomorrow"
        )
        replacements.forEach { list += Triple(it, MessageCategory.CLASS_REPLACED, "REPLACE") }

        val assignments = listOf(
            "Probability lab 5 due tomorrow",
            "Literature homework submission on 1st jan",
            "Coa submission tomorrow",
            "Daa assignment extended to 7th jan",
            "OS lab report upload on canvas by Friday 5 pm",
            "AI assignment 2 deadline tomorrow 11:59 pm",
            "DSA labsheet 4 submit before Monday",
            "Submit math tutorial 3 by tonight",
            "HW for tomorrow: solve 5 problems on Bayes theorem",
            "Reminder: upload OS record on classroom by 6 pm",
            "Gentle reminder: DAA homework deadline is today",
            "Submission extended till Friday 10 am",
            "New deadline for labsheet is 28th Dec",
            "OS viva tomorrow at 2 pm",
            "AI project writeup due Monday",
            "Probability quiz tomorrow during 7th period",
            "Don't forget to submit observation record tomorrow",
            "Work out all 10 problems from module 2 before Friday",
            "Last date for submission of COA assignment is Saturday"
        )
        assignments.forEach { list += Triple(it, MessageCategory.ASSIGNMENT, "ASSIGN") }

        val holidays = listOf(
            "Holiday tomorrow",
            "Tomorrow is a holiday due to strike",
            "Official holiday declared on Friday",
            "College closed on 26th",
            "No classes tomorrow",
            "No classes on Monday",
            "Campus is closed tomorrow"
        )
        holidays.forEach { list += Triple(it, MessageCategory.HOLIDAY, "HOLIDAY") }

        val noHolidays = listOf(
            "No holiday tomorrow",
            "Not a holiday on Saturday",
            "Holiday is cancelled this Saturday",
            "Classes on 26th",
            "There is class on coming Saturday",
            "Classes will be held tomorrow as per Monday timetable",
            "Saturday is a working day, Friday timetable",
            "Classes are on Sunday, follow Wednesday timetable"
        )
        noHolidays.forEach { list += Triple(it, MessageCategory.NO_HOLIDAY, "NO_HOLIDAY") }

        val others = listOf(
            "24 present",
            "Attendance will be taken in 5 min",
            "Sit in OS lab S304A",
            "Meet in COA room N203",
            "OS lab is not cancelled today",
            "DAA class still on tomorrow",
            "Prob lecture will be held as scheduled",
            "Won't be possible to cancel OS lab today",
            "Good morning everyone",
            "Happy birthday Arjun!",
            "Check your roll numbers on notice board",
            "Library books due? No just return anytime",
            "Lunch break extended? Wait no",
            "See you in S-102"
        )
        others.forEach { list += Triple(it, MessageCategory.OTHER, "OTHER") }

        // Expand parameterized variations across days, hours, and greetings to exceed 220 classifier cases
        val prefixes = listOf("Guys, ", "Note: ", "Update - ")
        val extraCancel = listOf("3rd hr cancelled", "5th period called off", "No DAA lecture today")
        val extraAssign = listOf("OS assignment due Friday", "Maths homework submission tomorrow", "COA labsheet 2 deadline Monday")
        val extraOther = listOf("31 present", "Attendance marked", "Join S304A")
        for (p in prefixes) {
            for (c in extraCancel) list += Triple("$p$c", MessageCategory.CLASS_CANCELLED, "VAR_CANCEL")
            for (a in extraAssign) list += Triple("$p$a", MessageCategory.ASSIGNMENT, "VAR_ASSIGN")
            for (o in extraOther) list += Triple("$p$o", MessageCategory.OTHER, "VAR_OTHER")
        }
        // Additional super edge cases
        list += Triple("Tomorrow's 1st & 2nd period Probability called off", MessageCategory.CLASS_CANCELLED, "EDGE_MULTI_CANCEL")
        list += Triple("Lab 3 report must be uploaded to Moodle by Wednesday 8 pm", MessageCategory.ASSIGNMENT, "EDGE_LAB_REPORT")
        list += Triple("Tutorial sheet 2 solve exercises before Thursday", MessageCategory.ASSIGNMENT, "EDGE_TUTORIAL_HW")
        list += Triple("No classes after 10:40 am today due to convocation", MessageCategory.CLASS_CANCELLED, "EDGE_CUTOFF_CONVO")
        list += Triple("OS lab till 10:40 today, then DAA", MessageCategory.CLASS_REPLACED, "EDGE_LAB_TILL_TIME")
        list += Triple("Classes only till 1:20 today", MessageCategory.CLASS_CANCELLED, "EDGE_CLASSES_TILL")
        list += Triple("No holiday next Saturday, Tuesday timetable will be followed", MessageCategory.NO_HOLIDAY, "EDGE_SAT_TUE_TT")

        // Super-edge cross-matrix: noisy wrappers, mixed casing, negatives, tricky punctuation, time-window moves, and dates
        val superEdgePairs = listOf(
            "IS OS LAB CANCELLED?" to MessageCategory.QUESTION,
            "Anyone knows DAA assignment due date?" to MessageCategory.QUESTION,
            "Will tomorrow's 3rd hr happen?" to MessageCategory.QUESTION,
            "Can I submit labsheet 3 late?" to MessageCategory.QUESTION,
            "did ma'am extend the deadline?" to MessageCategory.QUESTION,
            "What's on 6th period tomorrow?" to MessageCategory.QUESTION,
            "Please confirm if 4th hr cancelled?" to MessageCategory.QUESTION,
            "Not cancelled, 2nd hr probability will be held" to MessageCategory.OTHER,
            "Won't be possible to cancel OS lab today" to MessageCategory.OTHER,
            "COA class is still on at N203" to MessageCategory.OTHER,
            "Meet at S304A for OS lab right now" to MessageCategory.OTHER,
            "Bring observation notebook tomorrow" to MessageCategory.BRING_ITEM,
            "34 present sir" to MessageCategory.OTHER,
            "Attendance link closing in 2 mins" to MessageCategory.OTHER,
            "Probability lab postponed till 3rd Jan" to MessageCategory.ASSIGNMENT,
            "HW deadline extended to Monday 9 am" to MessageCategory.ASSIGNMENT,
            "Friendly reminder: submit AI record before 5pm" to MessageCategory.ASSIGNMENT,
            "Upload DAA writeup on Teams tonight" to MessageCategory.ASSIGNMENT,
            "Tutorial 4 problems due by Wednesday" to MessageCategory.ASSIGNMENT,
            "OS viva evaluation on Friday 2:10 pm" to MessageCategory.ASSIGNMENT,
            "Verbal aptitude quiz tomorrow 8th period" to MessageCategory.ASSIGNMENT,
            "DAA assignment extended to next Monday" to MessageCategory.ASSIGNMENT,
            "All afternoon classes off after 12:30" to MessageCategory.CLASS_CANCELLED,
            "Classes cancelled after 2:10 pm today" to MessageCategory.CLASS_CANCELLED,
            "4th & 5th hr cancelled tomorrow" to MessageCategory.CLASS_CANCELLED,
            "No tutorial session today" to MessageCategory.CLASS_CANCELLED,
            "Geethu ma'am won't be taking AI today" to MessageCategory.CLASS_CANCELLED,
            "Deepthi ma'am is sick, no OS class" to MessageCategory.CLASS_CANCELLED,
            "6th period will be free today" to MessageCategory.CLASS_CANCELLED,
            "Prob theory shifted to 4th hr tomorrow" to MessageCategory.CLASS_REPLACED,
            "COA pre-poned to 2nd hour today" to MessageCategory.CLASS_REPLACED,
            "DAA class moved to 9th period tomorrow" to MessageCategory.CLASS_REPLACED,
            "AI extra class on Friday 8th hr" to MessageCategory.CLASS_REPLACED,
            "OS theory instead of tutorial today 6th hr" to MessageCategory.CLASS_REPLACED,
            "2nd hr replaced with Maths" to MessageCategory.CLASS_REPLACED,
            "Tomorrow is declared holiday" to MessageCategory.HOLIDAY,
            "No classes on 28th due to bandh" to MessageCategory.HOLIDAY,
            "Campus closed on Thursday" to MessageCategory.HOLIDAY,
            "Holiday cancelled on 26th, follow Friday timetable" to MessageCategory.NO_HOLIDAY,
            "Classes on 3rd, Wednesday timetable" to MessageCategory.NO_HOLIDAY,
            "Saturday working day as per Monday schedule" to MessageCategory.NO_HOLIDAY
        )
        val wrappers = listOf("", "FYI: ", "Attention! ")
        for (w in wrappers) {
            for ((msg, cat) in superEdgePairs) {
                list += Triple("$w$msg", cat, "SUPER_EDGE")
            }
        }

        return list
    }

    private fun buildGroupPopupEdgeCases(ts: Long): List<Triple<String, String, Boolean>> {
        val importantSubjects = listOf(
            "OS Lab S4 CSE B",
            "23CSE211 DAA Group",
            "Probability & Random Processes",
            "COA S4 B Official",
            "AI Theory 23CSE401",
            "Malayalam Elective",
            "English Literature Class",
            "Life Skills LSE211",
            "Soft Skills S4",
            "Verbal & Aptitude Batch B"
        )
        val importantTexts = listOf(
            "Tomorrow's 3rd hr is cancelled",
            "Assignment 2 submission deadline Friday 5pm",
            "Important notice: class moved to room N203"
        )
        val nonImportantTexts = listOf(
            "haha okay",
            "good night bro",
            "Happy birthday!"
        )
        val nonSubjectGroups = listOf(
            "S4 CSE B Memes",
            "Hostel Floor 3",
            "Family Group",
            "Cricket Weekend",
            "Hackathon Team",
            "College Bus Route 4",
            "Combined Photos Drive",
            "Coding Club General"
        )

        val out = mutableListOf<Triple<String, String, Boolean>>()
        for (g in importantSubjects) {
            for (t in importantTexts) out += Triple(g, t, true)
            for (t in nonImportantTexts) out += Triple(g, t, false)
        }
        for (g in nonSubjectGroups) {
            for (t in importantTexts) out += Triple(g, t, false)
        }
        return out
    }

    private suspend fun buildEngineEdgeCases(
        monMorning: Long,
        monNight: Long,
        timetableDao: FakeEdgeTimetableDao,
        overrideDao: FakeEdgeDateSlotOverrideDao,
        cancelDao: FakeEdgeCancellationDao,
        holidayDao: FakeEdgeHolidayOverrideDao,
        cancelEngine: TimetableCancellationEngine,
        replEngine: TimetableReplacementEngine,
        holidayEngine: HolidayOverrideEngine
    ): Pair<Int, List<String>> {
        var count = 0
        val errs = mutableListOf<String>()
        val wedMorning = ZonedDateTime.of(2026, 12, 23, 9, 10, 0, 0, zone).toInstant().toEpochMilli()

        // Helper to reset DB cleanly between checks
        fun reset() {
            overrideDao.clearAll()
            cancelDao.clearAll()
            holidayDao.clearAll()
        }

        // Check 1: Monday 2nd hr cancelled (no subject named) -> cancels 23MAT216 period 2 on 2026-12-21
        reset()
        count++
        val c1 = cancelEngine.processCancellationMessage(
            MessageEntity(1, "S4 CSE B", "CR", "2nd hr is cancelled", monMorning, MessageCategory.CLASS_CANCELLED, null, null, "e1"),
            null
        )
        if (c1.targetDate != LocalDate.of(2026, 12, 21) || c1.cancellations.mapNotNull { it.periodNumber } != listOf(2)) {
            errs += "[ENG1] 2nd hr cancel -> ${c1.targetDate} ${c1.cancellations.map { it.periodNumber }}"
        }

        // Check 2: After classes end at 21:30 on Mon, "DAA class cancelled" -> targets Tuesday 2026-12-22 period 6
        reset()
        count++
        val c2 = cancelEngine.processCancellationMessage(
            MessageEntity(2, "S4 CSE B", "CR", "DAA class cancelled", monNight, MessageCategory.CLASS_CANCELLED, "23CSE211", null, "e2"),
            null
        )
        if (c2.targetDate != LocalDate.of(2026, 12, 22) || c2.cancellations.none { it.subjectCode == "23CSE211" && it.periodNumber == 6 }) {
            errs += "[ENG2] after-hours DAA cancel -> ${c2.targetDate} ${c2.cancellations}"
        }

        // Check 3: "Classes cancelled after 10:40" on Monday -> cancels periods 3..9
        reset()
        count++
        val c3 = cancelEngine.processCancellationMessage(
            MessageEntity(3, "S4 CSE B", "CR", "Classes cancelled after 10:40", monMorning, MessageCategory.CLASS_CANCELLED, null, null, "e3"),
            null
        )
        val p3 = c3.cancellations.mapNotNull { it.periodNumber }.toSet()
        if (!p3.containsAll(listOf(3, 4, 6, 7, 8, 9)) || p3.contains(1) || p3.contains(2)) {
            errs += "[ENG3] cutoff after 10:40 -> periods $p3"
        }

        // Check 4: "Literature on 8th hour and daa class on 7th hour tomorrow" on Mon -> Tue 7 = 23CSE211, Tue 8 = 23ENG232
        reset()
        count++
        val lit = ElectiveCatalog.findById("23ENG232_S103")!!
        val r4 = replEngine.processReplacementMessage(
            MessageEntity(4, "S4 CSE B", "CR", "Literature on 8th hour and daa class on 7th hour tomorrow", monMorning, MessageCategory.CLASS_REPLACED, null, null, "e4"),
            null,
            selectedElective = lit
        )
        val map4 = r4.overrides.associateBy { it.periodNumber }
        if (map4[7]?.subjectCode != "23CSE211" || map4[8]?.subjectCode != "23ENG232") {
            errs += "[ENG4] lit 8th & daa 7th -> p7=${map4[7]?.subjectCode} p8=${map4[8]?.subjectCode}"
        }

        // Check 5: "DSA lab moved to Friday 2nd hr" -> inherits 3-hr span (p2, p3, p4? Wait: Friday p4 is LB break! Let's check span/placement)
        reset()
        count++
        val r5 = replEngine.processReplacementMessage(
            MessageEntity(5, "S4 CSE B", "CR", "DSA lab moved to Friday 1st hr", monMorning, MessageCategory.CLASS_REPLACED, "23CSE211", null, "e5"),
            null
        )
        val dsaLabCount = r5.overrides.count { it.subjectCode == "23CSE211" && it.isLabOverride == true && it.dateIso == "2026-12-25" }
        if (dsaLabCount != 3) {
            errs += "[ENG5] DSA lab span on Friday -> count=$dsaLabCount overrides=${r5.overrides.map { "${it.dateIso} P${it.periodNumber} ${it.subjectCode}" }}"
        }

        // Check 6: Generic "Lab cancelled today" on Wed -> cancels first full lab block on Wed (AI Lab 23CSE401 p1,p2)
        reset()
        count++
        val c6 = cancelEngine.processCancellationMessage(
            MessageEntity(6, "S4 CSE B", "CR", "Lab is cancelled today", wedMorning, MessageCategory.CLASS_CANCELLED, null, null, "e6"),
            null
        )
        val p6 = c6.cancellations.filter { it.subjectCode == "23CSE401" }.mapNotNull { it.periodNumber }.toSet()
        if (c6.targetDate != LocalDate.of(2026, 12, 23) || p6 != setOf(1, 2)) {
            errs += "[ENG6] generic Lab cancel Wed -> ${c6.targetDate} $p6"
        }

        // Check 7: "No holiday on coming Saturday, Monday timetable" -> 2026-12-26 isHoliday=false, template="MON"
        reset()
        count++
        val satDate = holidayEngine.processNoHolidayMessage(
            MessageEntity(7, "S4 CSE B", "CR", "No holiday on coming Saturday, Monday timetable", monMorning, MessageCategory.NO_HOLIDAY, null, null, "e7")
        )
        val hol7 = holidayDao.getAllSnapshot().firstOrNull { it.dateIso == satDate.toString() }
        if (satDate != LocalDate.of(2026, 12, 26) || hol7?.isHoliday != false || hol7.timetableTemplateDayKey != "MON") {
            errs += "[ENG7] Saturday MON timetable -> date=$satDate hol=$hol7"
        }

        // Check 8: Ordinal date rollover: on Dec 24, "Classes on 2nd" -> Jan 2, 2027 (month rollover!)
        reset()
        count++
        val dec24 = ZonedDateTime.of(2026, 12, 24, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        val jan2 = holidayEngine.processNoHolidayMessage(
            MessageEntity(8, "S4 CSE B", "CR", "Classes on 2nd", dec24, MessageCategory.NO_HOLIDAY, null, null, "e8")
        )
        if (jan2 != LocalDate.of(2027, 1, 2)) {
            errs += "[ENG8] month rollover 'Classes on 2nd' from Dec 24 -> got $jan2"
        }

        // Check 9: Theory replacing first hour of a lab block ("Probability theory on 3rd hr today" replaces Mon p3..p4 OS Lab? Check behavior!)
        reset()
        count++
        val r9 = replEngine.processReplacementMessage(
            MessageEntity(9, "S4 CSE B", "CR", "Probability theory on 3rd hr", monMorning, MessageCategory.CLASS_REPLACED, "23MAT216", null, "e9"),
            null
        )
        val p9Map = r9.overrides.associateBy { it.periodNumber }
        if (p9Map[3]?.subjectCode != "23MAT216" || p9Map[3]?.isLabOverride == true) {
            errs += "[ENG9] Prob theory replacing 3rd hr -> p3=${p9Map[3]}"
        }

        // Check 10: Conflicting back-to-back edits on same period -> latest timestamp wins in TimetableOverrideResolver
        reset()
        count++
        replEngine.processReplacementMessage(
            MessageEntity(10, "S4 CSE B", "CR", "COA on 6th hour tomorrow", monMorning, MessageCategory.CLASS_REPLACED, "23CSE213", null, "e10"),
            null
        )
        replEngine.processReplacementMessage(
            MessageEntity(11, "S4 CSE B", "CR", "AI moved to 6th hour tomorrow", monMorning + 60_000L, MessageCategory.CLASS_REPLACED, "23CSE401", null, "e11"),
            null
        )
        val tueBase = timetableDao.getSlotsForDay("TUE")
        val tueOverrides = overrideDao.getForDate("2026-12-22")
        val resolvedTue = TimetableOverrideResolver.resolveDaySlots(tueBase, tueOverrides, "TUE")
        val slot6 = resolvedTue.firstOrNull { it.slot.startPeriod == 6 }
        if (slot6?.slot?.subjectCode != "23CSE401") {
            errs += "[ENG10] latest conflicting override on Tue P6 -> got ${slot6?.slot?.subjectCode}"
        }

        // Check 11..40: Weekday resolution & cancellation across 30 different hour/subject combinations
        val periodTargets = listOf(1, 2, 3, 4, 6, 7, 8, 9)
        for (p in periodTargets) {
            for ((dIdx, dayWord) in listOf("today", "tomorrow", "Wednesday").withIndex()) {
                reset()
                count++
                val res = cancelEngine.processCancellationMessage(
                    MessageEntity(100L + p * 10 + dIdx, "S4 CSE B", "CR", "${p}th hr is cancelled $dayWord", wedMorning, MessageCategory.CLASS_CANCELLED, null, null, "ep_${p}_$dIdx"),
                    null
                )
                if (res.cancellations.none { it.periodNumber == p }) {
                    errs += "[ENG_P_${p}_$dayWord] missing P$p in ${res.cancellations}"
                }
            }
        }

        return count to errs
    }

    private class FakeEdgeTimetableDao(initial: List<TimetableSlotEntity>) : TimetableDao {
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

    private class FakeEdgeDateSlotOverrideDao : DateSlotOverrideDao {
        private val list = mutableListOf<DateSlotOverrideEntity>()
        private val flow = MutableStateFlow<List<DateSlotOverrideEntity>>(emptyList())
        private var nextId = 1L

        override fun observeAll(): Flow<List<DateSlotOverrideEntity>> = flow
        override suspend fun getForDate(dateIso: String): List<DateSlotOverrideEntity> =
            list.filter { it.dateIso == dateIso }.sortedBy { it.periodNumber }
        override suspend fun insert(override: DateSlotOverrideEntity): Long {
            val id = nextId++
            list.removeAll { it.dateIso == override.dateIso && it.periodNumber == override.periodNumber }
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
        fun clearAll() {
            list.clear()
            flow.value = emptyList()
        }
    }

    private class FakeEdgeCancellationDao : ClassCancellationDao {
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
        fun clearAll() {
            list.clear()
            flow.value = emptyList()
        }
    }

    private class FakeEdgeHolidayOverrideDao : HolidayOverrideDao {
        private val map = linkedMapOf<String, HolidayOverrideEntity>()
        private val flow = MutableStateFlow<List<HolidayOverrideEntity>>(emptyList())

        override fun observeAll(): Flow<List<HolidayOverrideEntity>> = flow
        override suspend fun getAllSnapshot(): List<HolidayOverrideEntity> = map.values.toList()
        override suspend fun insert(override: HolidayOverrideEntity) {
            map[override.dateIso] = override
            flow.value = map.values.toList()
        }
        override suspend fun deleteByBatchAndDate(batchId: String, dateIso: String) {
            map.remove(dateIso)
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
        fun clearAll() {
            map.clear()
            flow.value = emptyList()
        }
    }
}
