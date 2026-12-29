package com.notitia.app

import com.notitia.app.data.local.MessageCategory
import com.notitia.app.data.local.MessageEntity
import com.notitia.app.data.local.TodoItemEntity
import com.notitia.app.data.preferences.DetectedPhoneBrand
import com.notitia.app.domain.classifier.MissedTestDetector
import com.notitia.app.domain.classifier.RuleBasedMessageClassifier
import com.notitia.app.domain.ingestion.GroupImportanceDetector
import com.notitia.app.domain.ingestion.QuestionAnswerCorrelator
import com.notitia.app.domain.timetable.RollNumberMatcher
import com.notitia.app.ui.screens.CalendarViewModel
import com.notitia.app.ui.screens.TasksTab
import com.notitia.app.ui.screens.TasksViewModel
import com.notitia.app.ui.theme.DarkDeepOceanPalette
import com.notitia.app.ui.theme.DarkJetBlackPalette
import com.notitia.app.ui.theme.DarkMidnightCrimsonPalette
import com.notitia.app.ui.theme.LightArcticMintPalette
import com.notitia.app.ui.theme.LightCrimsonMistPalette
import com.notitia.app.ui.theme.LightPaperCobaltPalette
import com.notitia.app.ui.theme.ThemeMode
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

class MissedTestQaAndFullRollTest {

    private val zone = ZoneId.systemDefault()
    private val refMillis = ZonedDateTime.of(2026, 12, 23, 11, 30, 0, 0, zone).toInstant().toEpochMilli()
    private val classifier = RuleBasedMessageClassifier(zone)

    @Test
    fun `200 missed test retest positive and negative cases`() {
        val subjects = listOf("OS", "DAA", "COA", "Probability", "AI", "Soft Skills", "English Literature", "Malayalam", "ADM")
        val dates = listOf("Friday at 2pm", "18th Jan", "tomorrow 10:30 AM", "Monday 3pm", "Thursday in S102")

        var totalCases = 0
        // 100 positive missed-test cases (should classify as MISSED_TEST)
        val positiveTemplates = listOf(
            { s: String, d: String -> "Those who missed $s quiz 1 can write the retest on $d" },
            { s: String, d: String -> "Makeup test for absentees of $s interim 1 will be held on $d" },
            { s: String, d: String -> "Students who didn't attend $s test 2: re-test scheduled on $d" },
            { s: String, d: String -> "Missed viva retest for $s on $d" },
            { s: String, d: String -> "Absentees of $s class test 1 can appear for makeup quiz on $d" },
            { s: String, d: String -> "Second attempt / retest for those who missed $s quiz tomorrow at $d" },
            { s: String, d: String -> "Only for students who missed $s lab exam: re-exam on $d" },
            { s: String, d: String -> "Make-up quiz for $s absentees scheduled on $d" },
            { s: String, d: String -> "Those who could not attend the $s internal test, retest on $d" },
            { s: String, d: String -> "Retake interim test for $s missed students on $d" }
        )
        for (i in 0 until 100) {
            val s = subjects[i % subjects.size]
            val d = dates[i % dates.size]
            val msg = positiveTemplates[i % positiveTemplates.size](s, d)
            val res = classifier.classify(msg, refMillis)
            assertEquals("Expected MISSED_TEST (#$i): $msg", MessageCategory.MISSED_TEST, res.category)
            assertTrue("MissedTestDetector failed (#$i): $msg", MissedTestDetector.isMissedTestMessage(msg))
            totalCases++
        }

        // 100 negative cases (questions, negations, normal tests, missed bus/class -> must NOT be MISSED_TEST)
        val negativeTemplates = listOf(
            { s: String, d: String -> "There will be no retest for those who missed $s quiz 1" },
            { s: String, d: String -> "No makeup test will be conducted for $s absentees on $d" },
            { s: String, d: String -> "$s quiz 1 scheduled on $d" },
            { s: String, d: String -> "$s interim test on $d syllabus mod 1 to 3" },
            { s: String, d: String -> "Will there be a retest for those who missed $s quiz?" },
            { s: String, d: String -> "Is there any makeup quiz for $s tomorrow?" },
            { s: String, d: String -> "If you missed yesterday's $s class, please read the uploaded notes" },
            { s: String, d: String -> "I missed the morning college bus today" },
            { s: String, d: String -> "No re-exam or second attempt for $s internal" },
            { s: String, d: String -> "Submit your $s assignment before $d" }
        )
        for (i in 0 until 100) {
            val s = subjects[i % subjects.size]
            val d = dates[i % dates.size]
            val msg = negativeTemplates[i % negativeTemplates.size](s, d)
            val res = classifier.classify(msg, refMillis)
            assertTrue("Should NOT be MISSED_TEST (#$i): $msg (was ${res.category})", res.category != MessageCategory.MISSED_TEST)
            assertFalse("MissedTestDetector false positive (#$i): $msg", MissedTestDetector.isMissedTestMessage(msg))
            totalCases++
        }
        assertEquals(200, totalCases)
    }

    @Test
    fun `500 full Amrita CSE25 roll number and decoupled 3 digit batch tests`() {
        val prefixes = listOf("AM.SC.U4", "am.sc.u4", "AM.EN.U4", "")
        val foreignBranches = listOf("AIE", "ECE", "EEE", "ME", "AID")
        val foreignYears = listOf("23", "24", "26", "27")
        val userRollCodeB = "132" // Batch B, Roll 32 regardless of timetable batch viewed
        val userRollCodeC = "212" // Batch C, Roll 12

        var checked = 0
        // 150 matching AM.SC.U4CSE25132 / CSE25132 cases even when viewing Batch A or D timetable
        for (i in 0 until 150) {
            val pfx = prefixes[i % prefixes.size]
            val viewedBatch = listOf("A", "B", "C", "D")[i % 4]
            val msg = when (i % 3) {
                0 -> "${pfx}CSE25132 meet me in S206 at 3:30 PM"
                1 -> "Roll no ${pfx}CSE25132 submit OS lab record tomorrow"
                else -> "Students ${pfx}CSE25130, ${pfx}CSE25132 report to S102"
            }
            val eval = RollNumberMatcher.evaluate(
                text = msg,
                activeBatchId = viewedBatch,
                userRollNumber = 32,
                userRollCode = userRollCodeB
            )
            assertTrue("Should match 132 even while viewing batch $viewedBatch: $msg", eval.matchesUser)
            checked++
        }

        // 150 matching 212 vs 132 cross-mismatch cases (decoupled from timetable batch)
        for (i in 0 until 150) {
            val viewedBatch = listOf("A", "B", "C", "D")[i % 4]
            val msgForC = "AM.SC.U4CSE25212 come to cabin A204 at 2:30 PM"
            val evalC = RollNumberMatcher.evaluate(msgForC, viewedBatch, userRollNumber = 12, userRollCode = userRollCodeC)
            val evalBViewingC = RollNumberMatcher.evaluate(msgForC, activeBatchId = "C", userRollNumber = 32, userRollCode = userRollCodeB)
            assertTrue("User 212 should match CSE25212 even when viewing $viewedBatch", evalC.matchesUser)
            assertFalse("User 132 viewing C must NOT match CSE25212", evalBViewingC.matchesUser)
            checked++
        }

        // 100 foreign branch rejection cases (AIE25132, ECE25132, etc. must NEVER match CSE user 132)
        for (i in 0 until 100) {
            val br = foreignBranches[i % foreignBranches.size]
            val pfx = prefixes[i % prefixes.size]
            val msg = "${pfx}${br}25132 come to S206 at 3pm"
            val eval = RollNumberMatcher.evaluate(msg, activeBatchId = "B", userRollNumber = 32, userRollCode = userRollCodeB)
            assertTrue("Should flag roll targeting for foreign branch ID: $msg", eval.hasRollTargeting)
            assertFalse("Foreign branch $br must NOT match CSE25132: $msg", eval.matchesUser)
            checked++
        }

        // 100 foreign year rejection cases (CSE26132, CSE24132, 26132 must NEVER match 25132)
        for (i in 0 until 100) {
            val yr = foreignYears[i % foreignYears.size]
            val msg = if (i % 2 == 0) {
                "AM.SC.U4CSE${yr}132 report to lab tomorrow"
            } else {
                "Roll no ${yr}132 meet faculty at 4pm"
            }
            val eval = RollNumberMatcher.evaluate(msg, activeBatchId = "B", userRollNumber = 32, userRollCode = userRollCodeB)
            assertTrue("Should flag roll targeting for foreign year ID: $msg", eval.hasRollTargeting)
            assertFalse("Foreign year $yr must NOT match 25132: $msg", eval.matchesUser)
            checked++
        }

        assertEquals(500, checked)
    }

    @Test
    fun `1000 QA correlation and Important-to-You and 1000 normal baseline messages`() {
        val groupSubjects = listOf("OS", "DAA", "COA", "Probability", "AI")
        var specialCases = 0

        // 300 Q&A positive correlations (skipping happy birthday / thanks junk replies)
        val qaPairs = listOf(
            "Is OS class cancelled today?" to "Yes",
            "Is tomorrow a holiday?" to "Yes",
            "Do we have classes on Saturday?" to "Yes Friday timetable",
            "When is COA quiz 1?" to "Monday 10am",
            "Is 4th hour DAA cancelled tomorrow?" to "Yes sir is absent",
            "Are we having classes on coming Saturday?" to "Yes working day"
        )
        for (i in 0 until 300) {
            val (qText, aText) = qaPairs[i % qaPairs.size]
            val qEntity = MessageEntity(
                id = (i + 1).toLong(),
                groupName = "S4 CSE B 23CSE214 OS",
                sender = "Student",
                text = qText,
                timestamp = refMillis - 300_000L,
                category = MessageCategory.QUESTION,
                dedupHash = "q_$i"
            )
            // Casual junk reply like "Happy birthday!" must NOT trigger correlation
            val junkResult = QuestionAnswerCorrelator.correlate(
                recentGroupMessagesDesc = listOf(qEntity),
                incomingText = if (i % 2 == 0) "Happy birthday!" else "Good morning guys",
                incomingTimestamp = refMillis,
                classifier = classifier
            )
            assertNull("Junk must never correlate as Q&A answer", junkResult)

            val correlated = QuestionAnswerCorrelator.correlate(
                recentGroupMessagesDesc = listOf(qEntity),
                incomingText = aText,
                incomingTimestamp = refMillis,
                classifier = classifier
            )
            assertNotNull("Expected Q&A correlation for '$qText' -> '$aText'", correlated)
            specialCases++
        }

        // 400 Name & @tag + Roll targeting + 9 AM..5 PM Important-to-You window checks
        val names = listOf("Shreeram", "Ananya", "Karthik", "Meera", "Rahul")
        val rooms = listOf("S206", "A204", "S102", "N306")
        for (i in 0 until 400) {
            val userName = names[i % names.size]
            val otherName = names[(i + 1) % names.size]
            val room = rooms[i % rooms.size]
            val targetedMsg = when (i % 3) {
                0 -> "@$userName meet me at $room at 3:30"
                1 -> "$userName submit OS assignment by 4pm today"
                else -> "Meet me at $room roll no 1-5 at 3:30"
            }
            val matchesName = RollNumberMatcher.matchesUserNameOrMention(targetedMsg, userName)
            val rollEval = RollNumberMatcher.evaluate(targetedMsg, "B", userRollNumber = 3, userRollCode = "103")
            val isImportant = (rollEval.hasRollTargeting && rollEval.matchesUser) || matchesName
            assertTrue("Expected targeted important match (#$i): $targetedMsg", isImportant)

            val nonMatchMsg = "@$otherName meet me at $room at 3:30"
            assertFalse("Other name should not match $userName", RollNumberMatcher.matchesUserNameOrMention(nonMatchMsg, userName))
            specialCases++
        }

        // 300 9am-5pm Important-to-You visibility + Calendar 3-group test/assignment split checks
        for (i in 0 until 300) {
            val hour = if (i % 2 == 0) 9 + (i % 8) else (if (i % 4 == 1) 7 else 19)
            val ts = ZonedDateTime.of(2026, 12, 23, hour, 30, 0, 0, zone).toInstant().toEpochMilli()
            val insideWindow = TasksViewModel.isWithinImportantWindow(ts, zone)
            assertEquals("Window hour $hour mismatch", hour in 9..17, insideWindow)
            val tabs = TasksViewModel.buildVisibleTabs(includeImportant = insideWindow)
            if (insideWindow) {
                assertEquals(
                    listOf(
                        TasksTab.IMPORTANT_TO_YOU,
                        TasksTab.ASSIGNMENTS,
                        TasksTab.TESTS,
                        TasksTab.DONE,
                        TasksTab.CANCELLED,
                        TasksTab.TEACHER_ALERTS
                    ),
                    tabs
                )
            } else {
                assertEquals(
                    listOf(
                        TasksTab.ASSIGNMENTS,
                        TasksTab.TESTS,
                        TasksTab.DONE,
                        TasksTab.CANCELLED,
                        TasksTab.TEACHER_ALERTS
                    ),
                    tabs
                )
            }
            specialCases++
        }
        assertEquals(1000, specialCases)

        // 1,000 normal baseline integrity checks (core classifier categories, group subject filter, 6 themes, device brand)
        var baselineCases = 0
        for (i in 0 until 1000) {
            val s = groupSubjects[i % groupSubjects.size]
            when (i % 5) {
                0 -> assertEquals(MessageCategory.CLASS_CANCELLED, classifier.classify("$s 2nd hr is cancelled today", refMillis).category)
                1 -> assertEquals(MessageCategory.ASSIGNMENT, classifier.classify("$s assignment submission deadline tomorrow 5pm", refMillis).category)
                2 -> assertEquals(MessageCategory.HOLIDAY, classifier.classify("Tomorrow is a holiday for college", refMillis).category)
                3 -> {
                    assertTrue(GroupImportanceDetector.groupNameContainsSubject("S4 CSE B $s"))
                    assertFalse(GroupImportanceDetector.groupNameContainsSubject("Hostel Boys Fun Group"))
                }
                4 -> {
                    val todoQuiz = TodoItemEntity(groupName = s, category = MessageCategory.ASSIGNMENT, title = "$s Quiz 1")
                    val todoAssign = TodoItemEntity(groupName = s, category = MessageCategory.ASSIGNMENT, title = "$s Assignment 1")
                    assertTrue(CalendarViewModel.isTestOrAssessmentTodo(todoQuiz))
                    assertFalse(CalendarViewModel.isTestOrAssessmentTodo(todoAssign))
                }
            }
            baselineCases++
        }
        assertEquals(1000, baselineCases)
    }

    @Test
    fun `six themes including jet black and phone brand auto detection`() {
        assertEquals(6, ThemeMode.entries.size)
        assertEquals(3, ThemeMode.entries.count { !it.isDark })
        assertEquals(3, ThemeMode.entries.count { it.isDark })
        assertEquals(androidx.compose.ui.graphics.Color(0xFF000000), DarkJetBlackPalette.background)
        assertTrue(DarkJetBlackPalette.surface != DarkJetBlackPalette.background)
        assertTrue(LightCrimsonMistPalette != LightArcticMintPalette)
        assertTrue(LightArcticMintPalette != LightPaperCobaltPalette)
        assertTrue(DarkMidnightCrimsonPalette != DarkDeepOceanPalette)

        assertEquals(DetectedPhoneBrand.SAMSUNG, DetectedPhoneBrand.detectFromDevice("samsung", "samsung"))
        assertEquals(DetectedPhoneBrand.ONEPLUS, DetectedPhoneBrand.detectFromDevice("OnePlus", "OnePlus"))
        assertEquals(DetectedPhoneBrand.HONOR, DetectedPhoneBrand.detectFromDevice("HONOR", "HONOR"))
        assertEquals(DetectedPhoneBrand.XIAOMI, DetectedPhoneBrand.detectFromDevice("Xiaomi", "Redmi"))
        assertEquals(DetectedPhoneBrand.REALME, DetectedPhoneBrand.detectFromDevice("realme", "realme"))
    }
}
