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
import com.notitia.app.domain.timetable.AcademicCalendar
import com.notitia.app.domain.timetable.ElectiveCatalog
import com.notitia.app.domain.timetable.ElectiveOption
import com.notitia.app.domain.timetable.HolidayOverrideEngine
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
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class MassStressSimulationTest {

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

    private data class ClassifierCase(
        val id: String,
        val text: String,
        val expected: MessageCategory,
        val timestampMillis: Long
    )

    private data class TimetableCheck(
        val dateIso: String,
        val dayKey: String,
        val expectedPeriodSubject: Map<Int, String> = emptyMap(),
        val expectedPeriodIsLab: Map<Int, Boolean> = emptyMap(),
        val expectedPeriodIsMoved: Map<Int, Boolean> = emptyMap(),
        val expectedPeriodSpan: Map<Int, Int> = emptyMap(),
        val expectedCancelledPeriods: Set<Int> = emptySet(),
        val expectedNotCancelledPeriods: Set<Int> = emptySet()
    )

    private data class SequentialScenario(
        val name: String,
        val selectedElective: ElectiveOption? = null,
        val messages: List<Pair<String, Long>>,
        val expectedCategorySequence: List<MessageCategory>,
        val check: TimetableCheck
    )

    @Test
    fun stressTestOver2000MessagesIncluding100SuperEdgeCases() {
        val monMorning = ZonedDateTime.of(2026, 12, 21, 9, 15, 0, 0, zone).toInstant().toEpochMilli()
        val cases = build100SuperEdgeCases(monMorning) + build1900GeneratedCases(monMorning)
        assertTrue("Expected > 2000 test cases, got ${cases.size}", cases.size > 2000)

        val failures = mutableListOf<String>()
        for (c in cases) {
            val actual = classifier.classify(c.text, c.timestampMillis).category
            if (actual != c.expected) {
                failures.add("[${c.id}] '${c.text.replace("\n", "\\n")}' -> expected ${c.expected}, got $actual")
            }
        }
        assertTrue(
            "${failures.size}/${cases.size} classifier failures:\n${failures.take(35).joinToString("\n")}",
            failures.isEmpty()
        )
    }

    @Test
    fun stressTestBackToBackConflictingTimetableAndCalendarEdits() = runTest {
        val baseSlots = loadDefaultSlots()
        val timetableDao = FakeMassTimetableDao(baseSlots)
        val overrideDao = FakeMassDateSlotOverrideDao()
        val cancelDao = FakeMassCancellationDao()
        val holidayDao = FakeMassHolidayOverrideDao()

        val cancelEngine = TimetableCancellationEngine(timetableDao, cancelDao, zone, overrideDao)
        val replEngine = TimetableReplacementEngine(timetableDao, overrideDao, cancelDao, zone)
        val holidayEngine = HolidayOverrideEngine(holidayDao, zone)

        val scenarios = buildSequentialConflictScenarios()
        val totalSeqMessages = scenarios.sumOf { it.messages.size }
        assertTrue("Expected >= 100 sequential conflict messages, got $totalSeqMessages", totalSeqMessages >= 100)

        val failures = mutableListOf<String>()
        var msgId = 1000L

        for (sc in scenarios) {
            overrideDao.clearAll()
            cancelDao.clearAll()
            holidayDao.clearAll()

            sc.messages.forEachIndexed { idx, (text, ts) ->
                val cat = classifier.classify(text, ts).category
                val expCat = sc.expectedCategorySequence[idx]
                if (cat != expCat) {
                    failures.add("[${sc.name} step $idx] '$text' expected category $expCat, got $cat")
                }

                val analysis = SubjectMatcher.analyze(text, null, sc.selectedElective)
                val msg = MessageEntity(
                    id = msgId++,
                    groupName = "S4 CSE B",
                    sender = "CR",
                    text = text,
                    timestamp = ts,
                    category = cat,
                    detectedSubjectCode = analysis.subjectCodes.firstOrNull(),
                    dedupHash = "mass_$msgId"
                )
                if (!analysis.isOnlyUnselectedElective) {
                    val allHolOverrides = holidayDao.getAllSnapshot()
                    when (cat) {
                        MessageCategory.HOLIDAY -> holidayEngine.processHolidayMessage(msg)
                        MessageCategory.NO_HOLIDAY -> holidayEngine.processNoHolidayMessage(msg)
                        MessageCategory.CLASS_CANCELLED -> cancelEngine.processCancellationMessage(
                            message = msg,
                            mappedGroupSubjectCode = null,
                            selectedElective = sc.selectedElective,
                            holidayOverrides = allHolOverrides
                        )
                        MessageCategory.CLASS_REPLACED -> replEngine.processReplacementMessage(
                            message = msg,
                            mappedGroupSubjectCode = null,
                            selectedElective = sc.selectedElective,
                            holidayOverrides = allHolOverrides
                        )
                        else -> Unit
                    }
                }
            }

            // Verify resulting timetable state for the target date
            val holOvrs = holidayDao.getAllSnapshot()
            val holDateOvr = holOvrs.firstOrNull { it.dateIso == sc.check.dateIso && !it.isHoliday }
            val effectiveDayKey = holDateOvr?.timetableTemplateDayKey ?: sc.check.dayKey

            val resolved = TimetableOverrideResolver.resolveDaySlots(
                baseSlots = baseSlots.filter { it.dayOfWeek == effectiveDayKey },
                overrides = overrideDao.getForDate(sc.check.dateIso),
                dayKey = effectiveDayKey
            )
            val activeCancels = cancelDao.getActiveForDate(sc.check.dateIso)
                .mapNotNull { it.periodNumber }
                .toSet()

            sc.check.expectedPeriodSubject.forEach { (period, expectedCode) ->
                val slot = resolved.firstOrNull { period >= it.slot.startPeriod && period < it.slot.startPeriod + it.slot.span }
                if (slot?.slot?.subjectCode != expectedCode) {
                    failures.add("[${sc.name}] P$period subject expected=$expectedCode got=${slot?.slot?.subjectCode}")
                }
            }
            sc.check.expectedPeriodIsLab.forEach { (period, expectedLab) ->
                val slot = resolved.firstOrNull { period >= it.slot.startPeriod && period < it.slot.startPeriod + it.slot.span }
                if (slot?.isLab != expectedLab) {
                    failures.add("[${sc.name}] P$period isLab expected=$expectedLab got=${slot?.isLab}")
                }
            }
            sc.check.expectedPeriodIsMoved.forEach { (period, expectedMoved) ->
                val slot = resolved.firstOrNull { period >= it.slot.startPeriod && period < it.slot.startPeriod + it.slot.span }
                if (slot?.isMovedOverride != expectedMoved) {
                    failures.add("[${sc.name}] P$period isMoved expected=$expectedMoved got=${slot?.isMovedOverride}")
                }
            }
            sc.check.expectedPeriodSpan.forEach { (period, expectedSpan) ->
                val slot = resolved.firstOrNull { it.slot.startPeriod == period }
                if (slot?.slot?.span != expectedSpan) {
                    failures.add("[${sc.name}] P$period span expected=$expectedSpan got=${slot?.slot?.span}")
                }
            }
            sc.check.expectedCancelledPeriods.forEach { p ->
                if (p !in activeCancels) {
                    failures.add("[${sc.name}] P$p expected CANCELLED but activeCancels=$activeCancels")
                }
            }
            sc.check.expectedNotCancelledPeriods.forEach { p ->
                if (p in activeCancels) {
                    failures.add("[${sc.name}] P$p expected NOT CANCELLED but was in activeCancels=$activeCancels")
                }
            }
        }

        assertTrue(
            "Sequential timetable stress failures (${failures.size}):\n${failures.take(30).joinToString("\n")}",
            failures.isEmpty()
        )
    }

    private fun build100SuperEdgeCases(ts: Long): List<ClassifierCase> {
        val raw = listOf(
            // Questions disguised like statements/cancellations/replacements (1..15)
            "is 2nd hr cancelled today?" to MessageCategory.QUESTION,
            "are classes cancelled after 10:40?" to MessageCategory.QUESTION,
            "will coa be on 6th hour tomorrow?" to MessageCategory.QUESTION,
            "did mam say os lab is postponed?" to MessageCategory.QUESTION,
            "can we skip advisory meeting today?" to MessageCategory.QUESTION,
            "anyone knows when daa assignment is due?" to MessageCategory.QUESTION,
            "what is the deadline for labsheet 4?" to MessageCategory.QUESTION,
            "when is probability tutorial submission?" to MessageCategory.QUESTION,
            "where is tomorrow's extra class?" to MessageCategory.QUESTION,
            "how many questions in homework?" to MessageCategory.QUESTION,
            "is saturday a holiday?" to MessageCategory.QUESTION,
            "do we have class on 26th?" to MessageCategory.QUESTION,
            "could 3rd hour be cancelled today?" to MessageCategory.QUESTION,
            "does dsa lab start at 9?" to MessageCategory.QUESTION,
            "2nd hr cancelled?" to MessageCategory.QUESTION,

            // Negative cancellations & confusing cutoff phrasings (16..35)
            "OS lab is NOT cancelled today" to MessageCategory.OTHER,
            "Probability class still on today" to MessageCategory.OTHER,
            "DAA lecture will be held as usual" to MessageCategory.OTHER,
            "OS lab class till 10:40" to MessageCategory.OTHER,
            "Prob class till 12:30" to MessageCategory.OTHER,
            "COA session until 4:00 pm" to MessageCategory.OTHER,
            "It wont be possible to cancel the lab hour for tomm............. So tomm class only till 10:40" to MessageCategory.CLASS_CANCELLED,
            "Cannot cancel morning lab, so classes only till 11:40" to MessageCategory.CLASS_CANCELLED,
            "College off after 12:30 today" to MessageCategory.CLASS_CANCELLED,
            "No classes after 1:20 pm tomorrow" to MessageCategory.CLASS_CANCELLED,
            "Classes cancelled after 2:10" to MessageCategory.CLASS_CANCELLED,
            "Classes only till 10:40 tomorrow" to MessageCategory.CLASS_CANCELLED,
            "Lectures upto 12:30 today" to MessageCategory.CLASS_CANCELLED,
            "All classes cancelled after 3:00 pm" to MessageCategory.CLASS_CANCELLED,
            "No class after 10.40 today" to MessageCategory.CLASS_CANCELLED,
            "Wont be taking OS lab today" to MessageCategory.CLASS_CANCELLED,
            "Deepthi ma'am is on leave today" to MessageCategory.CLASS_CANCELLED,
            "Remya mam not coming today" to MessageCategory.CLASS_CANCELLED,
            "Sreeja sir absent today, free period" to MessageCategory.CLASS_CANCELLED,
            "Last hour will be free today" to MessageCategory.CLASS_CANCELLED,

            // Tricky multi-period & mixed cancel/replace (36..55)
            "1st, 2nd & 3rd hr cancelled" to MessageCategory.CLASS_CANCELLED,
            "Periods 3, 4 and 6 cancelled tomorrow" to MessageCategory.CLASS_CANCELLED,
            "P1, P2, P4 cancelled" to MessageCategory.CLASS_CANCELLED,
            "1st to 3rd hr cancelled today" to MessageCategory.CLASS_CANCELLED,
            "periods 6-8 cancelled tomorrow" to MessageCategory.CLASS_CANCELLED,
            "Tomorrow's 6th hr (prob) & 8th hr (apti) cancelled" to MessageCategory.CLASS_CANCELLED,
            "First hour cancelled today" to MessageCategory.CLASS_CANCELLED,
            "3rd hr cancelled.\n4th hr will be COA" to MessageCategory.CLASS_REPLACED,
            "Today's 6th hr OS cancelled.\n7th hr COA moved to 6th hr" to MessageCategory.CLASS_REPLACED,
            "Tomorrow's 8th hour will be COA, and the last hour will be free." to MessageCategory.CLASS_REPLACED,
            "Literature on 8th hour and daa class on 7th hour tomorrow" to MessageCategory.CLASS_REPLACED,
            "Today's 6th hr COA is postponed to Tuesday 6th hr.\nAnd 7th hr Maths is postponed to Monday 6th hr." to MessageCategory.CLASS_REPLACED,
            "First hour COA and second hour DAA tomorrow" to MessageCategory.CLASS_REPLACED,
            "OS Lab on 7th and 8th hour tomorrow" to MessageCategory.CLASS_REPLACED,
            "DSA lab on 6th hour tomorrow" to MessageCategory.CLASS_REPLACED,
            "DSA lab on 6th hour for 2 hours tomorrow" to MessageCategory.CLASS_REPLACED,
            "DSA lab on 6th hour only" to MessageCategory.CLASS_REPLACED,
            "Probability theory on 3rd hour" to MessageCategory.CLASS_REPLACED,
            "Probability theory on 3rd hour till 11:40" to MessageCategory.CLASS_REPLACED,
            "7th hour (23MAT216) preponed to 1:30 - 2:20" to MessageCategory.CLASS_REPLACED,

            // Tricky replacements, electives, advisory, & moves (56..75)
            "Soft skills instead of tutorial tomorrow" to MessageCategory.CLASS_REPLACED,
            "OS replaced with COA on 6th hr" to MessageCategory.CLASS_REPLACED,
            "Advisory meeting tmrw at 12:30" to MessageCategory.CLASS_REPLACED,
            "Advisory hour today" to MessageCategory.CLASS_REPLACED,
            "Advisory meeting cancelled today" to MessageCategory.CLASS_CANCELLED,
            "Today's last hour is also COA" to MessageCategory.CLASS_REPLACED,
            "3rd hr preponed to 1st hr" to MessageCategory.CLASS_REPLACED,
            "4th hr DSA postponed to 7th hour" to MessageCategory.CLASS_REPLACED,
            "2nd hr shifted to 8th hour tomorrow" to MessageCategory.CLASS_REPLACED,
            "Class cancelled for Insights into life through English lit tomorrow (for cse A and B)" to MessageCategory.CLASS_CANCELLED,
            "literat class cancelled today" to MessageCategory.CLASS_CANCELLED,
            "probab lecture postponed" to MessageCategory.CLASS_CANCELLED,
            "Lab cancelled today" to MessageCategory.CLASS_CANCELLED,
            "Lab postponed tomorrow" to MessageCategory.CLASS_CANCELLED,
            "Class on Saturday is cancelled" to MessageCategory.CLASS_CANCELLED,
            "OS Lab on 3rd hr is cancelled" to MessageCategory.CLASS_CANCELLED,
            "Tutorial hour is cancelled" to MessageCategory.CLASS_CANCELLED,
            "Code hr postponed to 8th hour" to MessageCategory.CLASS_REPLACED,
            "Verbal class moved to 9th hour" to MessageCategory.CLASS_REPLACED,
            "Business comm on 4th hour tomorrow" to MessageCategory.CLASS_REPLACED,

            // Tricky holidays, working days, & ordinal dates (76..88)
            "Holiday tomorrow" to MessageCategory.HOLIDAY,
            "College closed on Friday" to MessageCategory.HOLIDAY,
            "No classes day after tomorrow" to MessageCategory.HOLIDAY,
            "Declared holiday on 2nd" to MessageCategory.HOLIDAY,
            "No holiday tomorrow" to MessageCategory.NO_HOLIDAY,
            "Holiday is cancelled on 26th" to MessageCategory.NO_HOLIDAY,
            "There are classes on 26th" to MessageCategory.NO_HOLIDAY,
            "Classes on 2nd" to MessageCategory.NO_HOLIDAY,
            "No holiday next Saturday, Friday timetable" to MessageCategory.NO_HOLIDAY,
            "Saturday is a working day, follow Monday timetable" to MessageCategory.NO_HOLIDAY,
            "There is class on coming Saturday" to MessageCategory.NO_HOLIDAY,
            "Class is on next Saturday" to MessageCategory.NO_HOLIDAY,
            "Classes will be held on 26th following Wednesday schedule" to MessageCategory.NO_HOLIDAY,

            // Tricky assignments, extensions, reminders, & noise (89..100)
            "Daa assignment extended to 7th jan" to MessageCategory.ASSIGNMENT,
            "Submission postponed to tomorrow 5 pm" to MessageCategory.ASSIGNMENT,
            "Lab report deadline shifted to Monday" to MessageCategory.ASSIGNMENT,
            "Probability lab 5 due tomorrow" to MessageCategory.ASSIGNMENT,
            "Upload labsheet 3 on Canvas" to MessageCategory.ASSIGNMENT,
            "Tutorial 2 is due tomorrow" to MessageCategory.ASSIGNMENT,
            "Work out atleast 10 q this week\n5 linear arrangement+ 5 circular arrangement questions" to MessageCategory.ASSIGNMENT,
            "DSA viva on Monday" to MessageCategory.ASSIGNMENT,
            "Gentle reminder: submit OS record tonight" to MessageCategory.ASSIGNMENT,
            "Attendance will be taken in 5 min" to MessageCategory.OTHER,
            "24 present" to MessageCategory.OTHER,
            "Everyone should be present" to MessageCategory.OTHER
        )
        assertEquals(100, raw.size)
        return raw.mapIndexed { idx, (text, cat) ->
            ClassifierCase("EDGE_${idx + 1}", text, cat, ts)
        }
    }

    private fun build1900GeneratedCases(ts: Long): List<ClassifierCase> {
        val out = mutableListOf<ClassifierCase>()
        val subjects = listOf("OS", "DAA", "COA", "Prob", "AI", "Malayalam", "Sanskrit", "Literature", "Soft skills", "Verbal", "Aptitude", "ADM", "Bcomm")
        val dayWords = listOf("today", "tomorrow", "tomm", "tmrw", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "day after tomorrow")
        val periods = listOf("1st", "2nd", "3rd", "4th", "6th", "7th", "8th", "9th")
        val hrUnits = listOf("hr", "hour", "period")
        val dueDates = listOf("tomorrow", "Friday", "by 5 pm", "tomorrow by 7 pm", "on 7th jan", "by 11:59 pm", "day after tomorrow")

        var id = 1

        // 1. Single & multi-period cancellations (~400 cases)
        for (p in periods) {
            for (u in hrUnits) {
                for (d in dayWords.take(6)) {
                    out.add(ClassifierCase("GEN_${id++}", "$p $u cancelled $d", MessageCategory.CLASS_CANCELLED, ts))
                    out.add(ClassifierCase("GEN_${id++}", "${d}'s $p $u is cancelled", MessageCategory.CLASS_CANCELLED, ts))
                }
            }
        }
        // Multi-period cancellations (~140 cases)
        for (i in 0 until periods.size - 1) {
            for (s in subjects.take(7)) {
                out.add(ClassifierCase("GEN_${id++}", "${periods[i]} & ${periods[i + 1]} hr ($s) cancelled tomorrow", MessageCategory.CLASS_CANCELLED, ts))
                out.add(ClassifierCase("GEN_${id++}", "Today's ${periods[i]}, ${periods[i + 1]} periods cancelled", MessageCategory.CLASS_CANCELLED, ts))
            }
        }
        // Subject-only cancellations (~130 cases)
        for (s in subjects) {
            for (d in dayWords) {
                out.add(ClassifierCase("GEN_${id++}", "$s class cancelled $d", MessageCategory.CLASS_CANCELLED, ts))
            }
        }

        // 2. Class replacements & moves (~420 cases)
        for (s in subjects) {
            for (p in periods) {
                for (d in listOf("today", "tomorrow", "tomm", "Monday")) {
                    out.add(ClassifierCase("GEN_${id++}", "$s on $p hour $d", MessageCategory.CLASS_REPLACED, ts))
                }
                out.add(ClassifierCase("GEN_${id++}", "$s moved to $p hr tomorrow", MessageCategory.CLASS_REPLACED, ts))
            }
        }
        for (i in 0 until 6) {
            for (s1 in listOf("COA", "DAA", "OS", "Prob", "AI")) {
                for (s2 in listOf("Literature", "Verbal", "ADM")) {
                    out.add(ClassifierCase("GEN_${id++}", "$s1 on ${periods[i]} hour and $s2 on ${periods[i + 1]} hour tomorrow", MessageCategory.CLASS_REPLACED, ts))
                }
            }
        }
        val moveVerbs = listOf("preponed", "postponed", "shifted", "moved")
        for (v in moveVerbs) {
            for (i in 0 until periods.size - 1) {
                for (s in listOf("COA", "DAA", "Prob", "OS", "AI")) {
                    out.add(ClassifierCase("GEN_${id++}", "${periods[i]} hr $s $v to ${periods[i + 1]} hr", MessageCategory.CLASS_REPLACED, ts))
                }
            }
        }

        // 3. Cutoff cancellations & safeguards (~120 cases)
        val cutoffs = listOf("10:40", "11:40", "12:30", "1:20", "2:10", "3:00 pm", "10.40 am")
        for (c in cutoffs) {
            for (d in listOf("today", "tomorrow", "tomm", "")) {
                out.add(ClassifierCase("GEN_${id++}", "Classes cancelled after $c $d".trim(), MessageCategory.CLASS_CANCELLED, ts))
                out.add(ClassifierCase("GEN_${id++}", "Classes only till $c $d".trim(), MessageCategory.CLASS_CANCELLED, ts))
            }
            for (s in listOf("OS lab", "COA", "Probability", "AI", "DSA lab")) {
                out.add(ClassifierCase("GEN_${id++}", "$s class till $c", MessageCategory.OTHER, ts))
            }
        }

        // 4. Assignments, extensions, reminders (~350 cases)
        val taskNouns = listOf("assignment", "homework", "labsheet 3", "lab 4", "tutorial 2", "lab report", "record")
        for (s in subjects.take(7)) {
            for (noun in taskNouns) {
                for (due in dueDates.take(5)) {
                    out.add(ClassifierCase("GEN_${id++}", "Submit $s $noun $due", MessageCategory.ASSIGNMENT, ts))
                    out.add(ClassifierCase("GEN_${id++}", "$s $noun extended till $due", MessageCategory.ASSIGNMENT, ts))
                }
            }
        }
        for (s in subjects.take(10)) {
            for (due in dueDates) {
                out.add(ClassifierCase("GEN_${id++}", "Reminder: upload $s assignment on Canvas $due", MessageCategory.ASSIGNMENT, ts))
            }
        }

        // 5. Questions (~220 cases)
        val qStarters = listOf("Is", "Are", "Will", "Did", "Does", "Do", "Can", "Could", "Anyone know if", "What time")
        for (q in qStarters) {
            for (s in subjects.take(11)) {
                out.add(ClassifierCase("GEN_${id++}", "$q $s class cancelled today", MessageCategory.QUESTION, ts))
                out.add(ClassifierCase("GEN_${id++}", "$q $s on 6th hour?", MessageCategory.QUESTION, ts))
            }
        }

        // 6. Holidays & Working days (~140 cases)
        val ordinals = listOf("2nd", "5th", "12th", "18th", "24th", "26th", "30th")
        for (o in ordinals) {
            out.add(ClassifierCase("GEN_${id++}", "Classes on $o", MessageCategory.NO_HOLIDAY, ts))
            out.add(ClassifierCase("GEN_${id++}", "There are classes on $o", MessageCategory.NO_HOLIDAY, ts))
            out.add(ClassifierCase("GEN_${id++}", "No holiday on $o", MessageCategory.NO_HOLIDAY, ts))
            out.add(ClassifierCase("GEN_${id++}", "Holiday on $o", MessageCategory.HOLIDAY, ts))
        }
        for (wd in listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday")) {
            for (o in ordinals) {
                out.add(ClassifierCase("GEN_${id++}", "No holiday on $o, $wd timetable", MessageCategory.NO_HOLIDAY, ts))
                out.add(ClassifierCase("GEN_${id++}", "Classes on $o following $wd timetable", MessageCategory.NO_HOLIDAY, ts))
            }
            out.add(ClassifierCase("GEN_${id++}", "College closed on $wd", MessageCategory.HOLIDAY, ts))
            out.add(ClassifierCase("GEN_${id++}", "Holiday declared on $wd", MessageCategory.HOLIDAY, ts))
        }

        // 7. Noise / OTHER messages (~220 cases)
        val noiseTemplates = listOf(
            "present", "present sir", "present mam", "roll number present", "marked present",
            "attendance will be taken in %d min", "good morning", "ok thank you", "noted ma'am",
            "everyone join class", "link shared in group", "check mail", "sir is coming in %d mins",
            "not cancelled today", "still on as scheduled"
        )
        for (roll in 1..40) {
            out.add(ClassifierCase("GEN_${id++}", "$roll present", MessageCategory.OTHER, ts))
        }
        for (tpl in noiseTemplates) {
            for (n in 1..12) {
                val txt = if (tpl.contains("%d")) tpl.format(n) else "$tpl #$n"
                out.add(ClassifierCase("GEN_${id++}", txt, MessageCategory.OTHER, ts))
            }
        }

        return out
    }

    private fun buildSequentialConflictScenarios(): List<SequentialScenario> {
        val scenarios = mutableListOf<SequentialScenario>()
        val baseMon = ZonedDateTime.of(2026, 12, 21, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val tue = ZonedDateTime.of(2026, 12, 22, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val wedNight = ZonedDateTime.of(2026, 12, 23, 21, 10, 0, 0, zone).toInstant().toEpochMilli()

        // Scenario 1: Back-to-back cancellation -> moved class onto cancelled hour -> another override -> later cancellation on different period (10 messages)
        scenarios.add(
            SequentialScenario(
                name = "ConflictingMoveOverCancelAndMultiOverride",
                messages = listOf(
                    "Daa class cancelled tomorrow" to (wedNight + 1_000L),
                    "Daa theory moved to 1st hour tomorrow" to (wedNight + 2_000L),
                    "Literature on 8th hour and daa class on 7th hour tomorrow" to (wedNight + 3_000L),
                    "COA on 7th hour tomorrow" to (wedNight + 4_000L), // overwrites P7 from DAA to COA while leaving P8 Literature!
                    "9th hour is cancelled tomorrow" to (wedNight + 5_000L),
                    "Advisory meeting tmrw at 12:30" to (wedNight + 6_000L),
                    "24 present" to (wedNight + 7_000L),
                    "Is COA on 7th hour tomorrow?" to (wedNight + 8_000L),
                    "Attendance will be taken in 5 min" to (wedNight + 9_000L),
                    "Daa assignment extended to 7th jan" to (wedNight + 10_000L)
                ),
                expectedCategorySequence = listOf(
                    MessageCategory.CLASS_CANCELLED,
                    MessageCategory.CLASS_REPLACED,
                    MessageCategory.CLASS_REPLACED,
                    MessageCategory.CLASS_REPLACED,
                    MessageCategory.CLASS_CANCELLED,
                    MessageCategory.CLASS_REPLACED,
                    MessageCategory.OTHER,
                    MessageCategory.QUESTION,
                    MessageCategory.OTHER,
                    MessageCategory.ASSIGNMENT
                ),
                check = TimetableCheck(
                    dateIso = "2026-12-24",
                    dayKey = "THU",
                    expectedPeriodSubject = mapOf(
                        1 to "23CSE211",
                        5 to "ADVISORY",
                        7 to "23CSE213",
                        8 to "23ENG232"
                    ),
                    expectedPeriodIsLab = mapOf(1 to false, 5 to false, 7 to false, 8 to false),
                    expectedPeriodIsMoved = mapOf(1 to true, 7 to false, 8 to false),
                    expectedCancelledPeriods = setOf(2, 3, 9),
                    expectedNotCancelledPeriods = setOf(1, 5, 7, 8)
                )
            )
        )

        // Scenario 2: Out-of-order rescan conflict (newer message ingested BEFORE older cancellation) (8 messages)
        scenarios.add(
            SequentialScenario(
                name = "OutOfOrderLatestTimestampWins",
                messages = listOf(
                    "COA on 6th hour tomorrow" to (wedNight + 50_000L),
                    "6th hour cancelled tomorrow" to (wedNight + 10_000L), // older -> must NOT wipe newer COA override!
                    "OS Lab on 3rd hour tomorrow" to (wedNight + 20_000L),  // 2h OS Lab -> P3, P4
                    "Probability theory on 3rd hour tomorrow till 11:40" to (wedNight + 60_000L), // newer -> replaces P3 ONLY, leaves P4 OS Lab!
                    "OS lab class till 10:40" to (wedNight + 70_000L), // safeguard -> OTHER
                    "Today's 8th hr is cancelled" to (tue + 10_000L),
                    "2nd hr cancelled" to (tue + 12_000L),
                    "Submit OS record tomorrow" to (tue + 15_000L)
                ),
                expectedCategorySequence = listOf(
                    MessageCategory.CLASS_REPLACED,
                    MessageCategory.CLASS_CANCELLED,
                    MessageCategory.CLASS_REPLACED,
                    MessageCategory.CLASS_REPLACED,
                    MessageCategory.OTHER,
                    MessageCategory.CLASS_CANCELLED,
                    MessageCategory.CLASS_CANCELLED,
                    MessageCategory.ASSIGNMENT
                ),
                check = TimetableCheck(
                    dateIso = "2026-12-24",
                    dayKey = "THU",
                    expectedPeriodSubject = mapOf(
                        3 to "23MAT216",
                        4 to "23CSE214",
                        6 to "23CSE213"
                    ),
                    expectedPeriodIsLab = mapOf(3 to false, 4 to true, 6 to false),
                    expectedNotCancelledPeriods = setOf(3, 4, 6)
                )
            )
        )

        // Scenario 3: Usual lab-block expansion (DSA 3h) overridden by explicit 2h lab, then theory replacing rest of lab (8 messages)
        scenarios.add(
            SequentialScenario(
                name = "LabDurationAndTheoryTakeover",
                messages = listOf(
                    "DSA lab on 6th hour" to (wedNight + 1_000L), // evening Wed -> Thu P6, P7, P8 (3h!)
                    "OS lab on 1st hour" to (wedNight + 2_000L),  // evening Wed -> Thu P1, P2 (2h!)
                    "AI theory on 1st hour" to (wedNight + 3_000L), // replaces P1-2? Wait: base THU P1-3 is DSA Lab! Without time constraint, replaces P1-3!
                    "DSA lab on 6th hour for 2 hours" to (wedNight + 4_000L), // shrinks 6-8? Wait: P6,P7 become DSA lab (P8 stays prior DSA unless cleared; test P6-7)
                    "8th hour cancelled" to (wedNight + 5_000L), // evening Wed -> cancels Thu P8!
                    "9th hour will be free" to (wedNight + 6_000L),
                    "24 present" to (wedNight + 7_000L),
                    "Anyone done lab 4?" to (wedNight + 8_000L)
                ),
                expectedCategorySequence = listOf(
                    MessageCategory.CLASS_REPLACED,
                    MessageCategory.CLASS_REPLACED,
                    MessageCategory.CLASS_REPLACED,
                    MessageCategory.CLASS_REPLACED,
                    MessageCategory.CLASS_CANCELLED,
                    MessageCategory.CLASS_CANCELLED,
                    MessageCategory.OTHER,
                    MessageCategory.QUESTION
                ),
                check = TimetableCheck(
                    dateIso = "2026-12-24",
                    dayKey = "THU",
                    expectedPeriodSubject = mapOf(
                        1 to "23CSE401",
                        2 to "23CSE401",
                        3 to "23CSE401",
                        6 to "23CSE211",
                        7 to "23CSE211"
                    ),
                    expectedPeriodIsLab = mapOf(1 to false, 6 to true, 7 to true),
                    expectedPeriodSpan = mapOf(1 to 3, 6 to 2),
                    expectedCancelledPeriods = setOf(8, 9),
                    expectedNotCancelledPeriods = setOf(1, 2, 3, 6, 7)
                )
            )
        )

        // Scenario 4: Holiday -> No holiday with Friday timetable -> cancel 2nd hr on that working Saturday -> move COA to 2nd hr (8 messages)
        scenarios.add(
            SequentialScenario(
                name = "WorkingSaturdayTemplateAndMoveConflict",
                messages = listOf(
                    "Holiday on 26th" to baseMon,
                    "Classes on 26th, Friday timetable" to (baseMon + 1_000L),
                    "2nd hr cancelled on Saturday" to (baseMon + 2_000L),
                    "COA moved to 2nd hour Saturday" to (baseMon + 3_000L),
                    "1st hr cancelled on Saturday" to (baseMon + 4_000L),
                    "8th hour will be free on Saturday" to (baseMon + 5_000L),
                    "No holiday on 26th, Friday timetable" to (baseMon + 6_000L),
                    "Coa submission tomorrow" to (baseMon + 7_000L)
                ),
                expectedCategorySequence = listOf(
                    MessageCategory.HOLIDAY,
                    MessageCategory.NO_HOLIDAY,
                    MessageCategory.CLASS_CANCELLED,
                    MessageCategory.CLASS_REPLACED,
                    MessageCategory.CLASS_CANCELLED,
                    MessageCategory.CLASS_CANCELLED,
                    MessageCategory.NO_HOLIDAY,
                    MessageCategory.ASSIGNMENT
                ),
                check = TimetableCheck(
                    dateIso = "2026-12-26",
                    dayKey = "FRI",
                    expectedPeriodSubject = mapOf(2 to "23CSE213"),
                    expectedPeriodIsMoved = mapOf(2 to true),
                    expectedCancelledPeriods = setOf(1, 8),
                    expectedNotCancelledPeriods = setOf(2)
                )
            )
        )

        // Scenario 5: Cutoff time cancellation + replacement override after cutoff (10 messages)
        scenarios.add(
            SequentialScenario(
                name = "CutoffAfter1040ThenSpecialExtraClass",
                messages = listOf(
                    "It wont be possible to cancel the lab hour for tomm............. So tomm class only till 10:40" to (baseMon + 1_000L),
                    "COA on 6th hour tomorrow" to (baseMon + 2_000L), // newer addition puts COA at Tue P6 while P7-9 stay cancelled!
                    "DAA class cancelled today" to (baseMon + 3_000L),
                    "OS lab class till 10:40" to (baseMon + 4_000L),
                    "Is Tuesday cancelled after 10:40?" to (baseMon + 5_000L),
                    "35 present" to (baseMon + 6_000L),
                    "Work out atleast 10 q this week\n5 linear arrangement+ 5 circular arrangement questions" to (baseMon + 7_000L),
                    "Today's 8th hour will be DAA" to (baseMon + 8_000L),
                    "Today's last hour is also COA" to (baseMon + 9_000L),
                    "Reminder: submit labsheet 2 tomorrow" to (baseMon + 10_000L)
                ),
                expectedCategorySequence = listOf(
                    MessageCategory.CLASS_CANCELLED,
                    MessageCategory.CLASS_REPLACED,
                    MessageCategory.CLASS_CANCELLED,
                    MessageCategory.OTHER,
                    MessageCategory.QUESTION,
                    MessageCategory.OTHER,
                    MessageCategory.ASSIGNMENT,
                    MessageCategory.CLASS_REPLACED,
                    MessageCategory.CLASS_REPLACED,
                    MessageCategory.ASSIGNMENT
                ),
                check = TimetableCheck(
                    dateIso = "2026-12-22",
                    dayKey = "TUE",
                    expectedPeriodSubject = mapOf(6 to "23CSE213"),
                    expectedCancelledPeriods = setOf(3, 4, 7, 8),
                    expectedNotCancelledPeriods = setOf(1, 2, 6, 9)
                )
            )
        )

        // Generate 8 more systematic multi-message back-to-back scenarios (56+ messages -> total > 100 sequential messages!)
        val extraPairs = listOf(
            "COA" to "23CSE213",
            "DAA" to "23CSE211",
            "Probability" to "23MAT216",
            "AI" to "23CSE401",
            "OS" to "23CSE214",
            "Verbal" to "23LSE211",
            "ADM" to "ADM",
            "Soft skills" to "23LSE211"
        )
        extraPairs.forEachIndexed { idx, (subjName, subjCode) ->
            val p = (idx % 4) + 6 // P6..P9 on Tuesday 22 Dec 2026
            val t0 = baseMon + (idx + 1) * 100_000L
            scenarios.add(
                SequentialScenario(
                    name = "BackToBackSwap_$subjName",
                    messages = listOf(
                        "${p}th hr cancelled tomorrow" to (t0 + 1_000L),
                        "$subjName on ${p}th hour tomorrow" to (t0 + 2_000L),
                        "1st, 2nd & 3rd hr cancelled tomorrow" to (t0 + 3_000L),
                        "Tomorrow's 4th hr preponed to 1st hr" to (t0 + 4_000L),
                        "Is ${p}th hr $subjName?" to (t0 + 5_000L),
                        "40 present" to (t0 + 6_000L),
                        "$subjName homework submission on 1st jan" to (t0 + 7_000L)
                    ),
                    expectedCategorySequence = listOf(
                        MessageCategory.CLASS_CANCELLED,
                        MessageCategory.CLASS_REPLACED,
                        MessageCategory.CLASS_CANCELLED,
                        MessageCategory.CLASS_REPLACED,
                        MessageCategory.QUESTION,
                        MessageCategory.OTHER,
                        MessageCategory.ASSIGNMENT
                    ),
                    check = TimetableCheck(
                        dateIso = "2026-12-22",
                        dayKey = "TUE",
                        expectedPeriodSubject = mapOf(p to subjCode, 1 to "23LSE211"),
                        expectedPeriodIsMoved = mapOf(p to false, 1 to true),
                        expectedCancelledPeriods = setOf(2, 3, 4),
                        expectedNotCancelledPeriods = setOf(1, p)
                    )
                )
            )
        }

        return scenarios
    }
}

private class FakeMassTimetableDao(initial: List<TimetableSlotEntity>) : TimetableDao {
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

private class FakeMassDateSlotOverrideDao : DateSlotOverrideDao {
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
    fun clearAll() {
        list.clear()
        flow.value = emptyList()
    }
}

private class FakeMassCancellationDao : ClassCancellationDao {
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

private class FakeMassHolidayOverrideDao : HolidayOverrideDao {
    private val map = linkedMapOf<String, HolidayOverrideEntity>()
    private val flow = MutableStateFlow<List<HolidayOverrideEntity>>(emptyList())

    override fun observeAll(): Flow<List<HolidayOverrideEntity>> = flow
    override suspend fun getAllSnapshot(): List<HolidayOverrideEntity> = map.values.toList()
    override suspend fun insert(override: HolidayOverrideEntity) {
        map["${override.batchId}|${override.dateIso}"] = override
        flow.value = map.values.toList()
    }
    override suspend fun deleteByBatchAndDate(batchId: String, dateIso: String) {
        map.remove("$batchId|$dateIso")
        flow.value = map.values.toList()
    }
    override suspend fun deleteByDate(dateIso: String) {
        map.entries.removeAll { it.value.dateIso == dateIso }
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
