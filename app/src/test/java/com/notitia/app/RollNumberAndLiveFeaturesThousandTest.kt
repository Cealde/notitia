package com.notitia.app

import android.app.Notification
import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import com.notitia.app.data.local.BringReminderDao
import com.notitia.app.data.local.BringReminderEntity
import com.notitia.app.data.local.ClassCancellationDao
import com.notitia.app.data.local.ClassCancellationEntity
import com.notitia.app.data.local.DateSlotOverrideDao
import com.notitia.app.data.local.DateSlotOverrideEntity
import com.notitia.app.data.local.HolidayOverrideDao
import com.notitia.app.data.local.HolidayOverrideEntity
import com.notitia.app.data.local.MessageCategory
import com.notitia.app.data.local.MessageDao
import com.notitia.app.data.local.MessageEntity
import com.notitia.app.data.local.TimetableDao
import com.notitia.app.data.local.TimetableSlotEntity
import com.notitia.app.data.local.TodoDao
import com.notitia.app.data.local.TodoItemEntity
import com.notitia.app.data.local.WatchedGroupDao
import com.notitia.app.data.local.WatchedGroupEntity
import com.notitia.app.data.preferences.LiveProgressDisplayMode
import com.notitia.app.data.timetable.TimetableDocumentJson
import com.notitia.app.data.timetable.TimetableHeaderMetadata
import com.notitia.app.domain.classifier.RuleBasedMessageClassifier
import com.notitia.app.domain.reminder.LiveProgressNotifier
import com.notitia.app.domain.timetable.BringItemParser
import com.notitia.app.domain.timetable.HallEventParser
import com.notitia.app.domain.timetable.LiveScheduleProgress
import com.notitia.app.domain.timetable.RollNumberMatcher
import com.notitia.app.domain.timetable.SemesterFilter
import com.notitia.app.domain.timetable.TeacherAlertParser
import com.notitia.app.domain.timetable.TestExamParser
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class RollNumberAndLiveFeaturesThousandTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    private val classifier = RuleBasedMessageClassifier(zone)

    @Test
    fun threeDigitBatchEncodingAndRangesMatchPrecisely() {
        // B batch roll 40 -> 140 matches; 340 (D batch 40) & 040 (A batch 40) do NOT match
        assertEquals("140", RollNumberMatcher.formatThreeDigitCode("B", 40))
        assertEquals("056", RollNumberMatcher.formatThreeDigitCode("A", 56))
        assertEquals("215", RollNumberMatcher.formatThreeDigitCode("C", 15))
        assertEquals("340", RollNumberMatcher.formatThreeDigitCode("D", 40))

        val r140 = RollNumberMatcher.evaluate("Roll no 140 meet me asap", activeBatchId = "B", userRollNumber = 40)
        assertTrue(r140.hasRollTargeting)
        assertTrue(r140.matchesUser)

        val r340 = RollNumberMatcher.evaluate("Roll no 340 meet me asap", activeBatchId = "B", userRollNumber = 40)
        assertTrue(r340.hasRollTargeting)
        assertFalse(r340.matchesUser)

        // Roll range 2 to 10 -> Roll 8 included, Roll 12 excluded
        val r2to10User8 = RollNumberMatcher.evaluate("Roll no 2 to 10 submit DAA assignment by Friday", "B", 8)
        assertTrue(r2to10User8.matchesUser)
        val r2to10User12 = RollNumberMatcher.evaluate("Roll no 2 to 10 submit DAA assignment by Friday", "B", 12)
        assertFalse(r2to10User12.matchesUser)

        // Real Amrita 5-digit IDs from DSA chat: am.sc.u4cse25130 -> Batch B roll 30
        val amrita = RollNumberMatcher.evaluate(
            "am.sc.u4cse25130, am.sc.u4cse25155, am.sc.u4cse25161 meet me during 3 pm break time at 1st floor lab",
            activeBatchId = "B",
            userRollNumber = 30
        )
        assertTrue(amrita.matchesUser)
        assertFalse(
            RollNumberMatcher.evaluate(
                "am.sc.u4cse25130, am.sc.u4cse25155 meet me during 3 pm",
                activeBatchId = "A",
                userRollNumber = 30
            ).matchesUser
        )
    }

    @Test
    fun teacherMeetAlertsBatchFilterAndOneHourExpiryWorkAccurately() {
        val ts = ZonedDateTime.of(2026, 12, 10, 10, 0, 0, 0, zone).toInstant().toEpochMilli()

        // "roll no 9 meet me A batch 12:30" -> alerts A batch 9, ignores B batch 9, expires at 1:30 PM
        val aAlert = TeacherAlertParser.parse(
            text = "roll no 9 meet me A batch 12:30",
            groupName = "23CSE211 - DAA",
            sender = "Dr Remya S",
            mappedSubjectCode = "23CSE211",
            selectedElective = null,
            referenceTimestampMillis = ts,
            activeBatchId = "A",
            userRollNumber = 9,
            zoneId = zone
        )
        assertNotNull(aAlert)
        val expTime = Instant.ofEpochMilli(aAlert!!.expiresAtMillis).atZone(zone).toLocalTime()
        assertEquals(LocalTime.of(13, 30), expTime)

        val bAlert = TeacherAlertParser.parse(
            text = "roll no 9 meet me A batch 12:30",
            groupName = "23CSE211 - DAA",
            sender = "Dr Remya S",
            mappedSubjectCode = "23CSE211",
            selectedElective = null,
            referenceTimestampMillis = ts,
            activeBatchId = "B",
            userRollNumber = 9,
            zoneId = zone
        )
        assertNull(bAlert)

        // When batch is NOT mentioned ("roll no 10 come to A204"), alerts roll 10 in user's batch
        val noBatchRoll10 = TeacherAlertParser.parse(
            text = "roll no 10 come to A204",
            groupName = "23MAT216 Probability",
            sender = "Dr Sreeja V K",
            mappedSubjectCode = "23MAT216",
            selectedElective = null,
            referenceTimestampMillis = ts,
            activeBatchId = "B",
            userRollNumber = 10,
            zoneId = zone
        )
        assertNotNull(noBatchRoll10)
        assertTrue(noBatchRoll10!!.title.contains("A204"))
        assertTrue(noBatchRoll10.title.contains("Probability"))

        val noBatchRoll11 = TeacherAlertParser.parse(
            text = "roll no 10 come to A204",
            groupName = "23MAT216 Probability",
            sender = "Dr Sreeja V K",
            mappedSubjectCode = "23MAT216",
            selectedElective = null,
            referenceTimestampMillis = ts,
            activeBatchId = "B",
            userRollNumber = 11,
            zoneId = zone
        )
        assertNull(noBatchRoll11)
    }

    @Test
    fun rollScopedHallDirectivesOnlyAffectIncludedRolls() {
        val hallMsg = "Roll no 2 to 10 head to Amba hall from 1:20 to 3:00"
        val cls = classifier.classify(hallMsg, 0L)
        assertEquals(MessageCategory.CLASS_CANCELLED, cls.category)

        val user8Hall = HallEventParser.parseHallSession(
            text = hallMsg,
            activeBatchId = "B",
            userRollNumber = 8
        )
        assertNotNull(user8Hall)
        assertEquals("Amba Hall", user8Hall!!.hallName)
        assertTrue(user8Hall.coveredPeriods.containsAll(listOf(6, 7)))

        val user15Hall = HallEventParser.parseHallSession(
            text = hallMsg,
            activeBatchId = "B",
            userRollNumber = 15
        )
        assertNull(user15Hall)
    }

    @Test
    fun morningBringItemConsolidationFormatsCombinedReminder() {
        val ts = ZonedDateTime.of(2026, 12, 10, 20, 0, 0, 0, zone).toInstant().toEpochMilli()

        val msg1 = BringItemParser.parse(
            text = "Bring OS Lab Manual tomorrow",
            groupName = "23CSE214 OS",
            mappedSubjectCode = "23CSE214",
            selectedElective = null,
            referenceTimestampMillis = ts,
            zoneId = zone
        )
        assertNotNull(msg1)
        assertEquals(LocalDate.of(2026, 12, 11), msg1!!.targetDate)
        assertTrue(msg1.items.contains("OS Lab Manual"))

        val msg2 = BringItemParser.parse(
            text = "Gentle reminder: Please bring your laptops for tomorrow's Probability lab",
            groupName = "23MAT216 Probability",
            mappedSubjectCode = "23MAT216",
            selectedElective = null,
            referenceTimestampMillis = ts,
            zoneId = zone
        )
        assertNotNull(msg2)
        assertEquals(LocalDate.of(2026, 12, 11), msg2!!.targetDate)
        assertTrue(msg2.items.contains("Laptop"))

        val consolidated = BringItemParser.formatConsolidatedText(
            entries = listOf(
                BringReminderEntity(dateIso = "2026-12-11", itemText = msg1.items.first(), subjectName = msg1.subjectName),
                BringReminderEntity(dateIso = "2026-12-11", itemText = msg2.items.first(), subjectName = msg2.subjectName)
            ),
            isToday = true
        )
        assertEquals("Bring OS Lab Manual and Laptop for Probability Today", consolidated)
    }

    @Test
    fun thousandMessageTrainingFromThreeRealChatsAndRollEdgeCasesPasses() {
        val baseTs = ZonedDateTime.of(2026, 12, 7, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        var total = 0
        var passed = 0
        val sampleErrors = mutableListOf<String>()

        fun check(label: String, msg: String, ok: Boolean, detail: String = "") {
            total++
            if (ok) {
                passed++
            } else if (sampleErrors.size < 10) {
                sampleErrors.add("[$label] '$msg' -> $detail")
            }
        }

        // 1) 250 3-digit & range roll-number match/non-match tests (user: Batch B, Roll 40 -> ID 140)
        for (i in 0 until 250) {
            val shouldMatch = i % 2 == 0
            val text = when (i % 6) {
                0 -> "Roll no 140 meet me asap at N204K"
                1 -> "Roll no 340 meet me asap at N204K" // D batch 40 -> ignore for B 40
                2 -> "Roll no 35 to 45 submit assignment tomorrow #$i"
                3 -> "Roll no 2 to 10 submit assignment tomorrow #$i" // 40 outside 2..10
                4 -> "am.sc.u4cse25140, am.sc.u4cse25155 meet me during 3 pm break"
                else -> "roll no 40 meet me A batch 12:30" // Explicit A batch -> ignore for B 40
            }
            val eval = RollNumberMatcher.evaluate(text, activeBatchId = "B", userRollNumber = 40)
            check("Roll3Digit", text, eval.matchesUser == shouldMatch, "expected=$shouldMatch got=${eval.matchesUser}")
        }

        // 2) 250 Real chat Teacher Call-ins & Attendance Noise guards (current S4 faculty only)
        val teachers = listOf("Dr Sreeja V K", "Dr Lekshmi S Nair", "Dr Deepthi L R", "Ms Vidya Vijayan")
        for (i in 0 until 250) {
            val teacher = teachers[i % teachers.size]
            when (i % 5) {
                0 -> {
                    val t = "Roll no 132 meet me asap ($i)"
                    val cls = classifier.classify(t, baseTs)
                    val alert = TeacherAlertParser.parse(t, "DSA", teacher, "23CSE211", null, baseTs, "B", 32, zone)
                    check("MeetAsap", t, cls.category == MessageCategory.TEACHER_ALERT && alert != null, "cat=${cls.category} alert=$alert")
                }
                1 -> {
                    val t = "roll no 9 meet me B batch 12:30"
                    val cls = classifier.classify(t, baseTs)
                    val alert = TeacherAlertParser.parse(t, "OS", teacher, "23CSE214", null, baseTs, "B", 9, zone)
                    val expOk = alert != null && Instant.ofEpochMilli(alert.expiresAtMillis).atZone(zone).toLocalTime() == LocalTime.of(13, 30)
                    check("Meet1230", t, cls.category == MessageCategory.TEACHER_ALERT && expOk, "cat=${cls.category} alert=$alert")
                }
                2 -> {
                    val t = "roll no 10 come to A204 #$i"
                    val cls = classifier.classify(t, baseTs)
                    val alert = TeacherAlertParser.parse(t, "COA", teacher, "23CSE213", null, baseTs, "D", 10, zone)
                    check("ComeRoomNoBatch", t, cls.category == MessageCategory.TEACHER_ALERT && alert != null, "cat=${cls.category} alert=$alert")
                }
                3 -> {
                    val t = "Absentees: 2,5,6,12,18,24,40,65 #$i"
                    val cls = classifier.classify(t, baseTs)
                    check("AbsenteesGuard", t, cls.category == MessageCategory.OTHER, "cat=${cls.category}")
                }
                else -> {
                    val t = "Roll no 40 / I was present yesterday #$i"
                    val cls = classifier.classify(t, baseTs)
                    check("PresentGuard", t, cls.category == MessageCategory.OTHER, "cat=${cls.category}")
                }
            }
        }

        // 3) 250 Bring copies / laptops / manuals / calculators (inspired by MAT206 & DSA chats)
        for (i in 0 until 250) {
            val t = when (i % 5) {
                0 -> "Please bring your laptops for tomorrow's lab (#$i)"
                1 -> "Bring OS Lab Manual tomorrow (#$i)"
                2 -> "B batch: Reminder to bring a tutorial notebook tomorrow (#$i)"
                3 -> "Tomorrow we will have both theory and lab, bring laptops as well as calculators #$i"
                else -> "You must bring spiral binded record tomorrow #$i"
            }
            val parsed = BringItemParser.parse(t, "23MAT216 Probability", "23CSE214", null, baseTs, zone)
            check("BringItems", t, parsed != null && parsed.items.isNotEmpty(), "parsed=$parsed")
        }

        // 4) 250 Mixed Real Patterns from S4 CSE chats + Test/Interim dates + Old-semester exclusion
        for (i in 0 until 250) {
            when (i % 5) {
                0 -> {
                    val t = "Operating Systems class test on 18/02/2027 at 9:50 AM #$i"
                    val cls = classifier.classify(t, baseTs).category
                    val info = TestExamParser.parse(t, "23CSE214 OS", "23CSE214", null, "B", baseTs, zone)
                    check("TestOS", t, cls == MessageCategory.TEST_EXAM && info.calendarTitle == "Operating Systems Test" && info.dueAtMillis != null, "cat=$cls info=$info")
                }
                1 -> {
                    val t = "AI Fundamentals interim exam\nCSE A and C: 10/02/2027 10:15 AM\nCSE B and D: 11/02/2027 9:00 AM"
                    val cls = classifier.classify(t, baseTs).category
                    val bInfo = TestExamParser.parse(t, "23CSE401 AI", "23CSE401", null, "B", baseTs, zone)
                    val bDate = bInfo.dueAtMillis?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
                    check("InterimBatch", t, cls == MessageCategory.TEST_EXAM && bInfo.calendarTitle == "Fundamentals of AI Interim" && bDate == LocalDate.of(2027, 2, 11), "cat=$cls bDate=$bDate title=${bInfo.calendarTitle}")
                }
                2 -> {
                    val t = "No DSA class today for B batch (#$i)"
                    check("CancelS4", t, classifier.classify(t, baseTs).category == MessageCategory.CLASS_CANCELLED)
                }
                3 -> {
                    val oldMsg = "Dr Sreedeep: Optimization Techniques 23MAT206 interim test on Friday #$i"
                    val ignored = SemesterFilter.isOldSemesterOnly(oldMsg, "B 23MAT206 Optimization Techniques")
                    check("IgnoreOldSem", oldMsg, ignored, "ignored=$ignored")
                }
                else -> {
                    val t = "If you have any doubts regarding portions, feel free to come to my cabin #$i"
                    check("OptionalInvite", t, classifier.classify(t, baseTs).category == MessageCategory.OTHER)
                }
            }
        }

        assertEquals(1000, total)
        assertEquals(
            "Expected all 1000 roll/teacher/bring/chat cases to pass. Samples:\n${sampleErrors.joinToString("\n")}",
            1000,
            passed
        )
    }
}
