package com.notitia.app

import android.content.Context
import android.content.ContextWrapper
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
import com.notitia.app.data.preferences.CseBatch
import com.notitia.app.data.preferences.UserPreferences
import com.notitia.app.data.timetable.TimetableDocumentJson
import com.notitia.app.domain.classifier.RuleBasedMessageClassifier
import com.notitia.app.domain.ingestion.IngestOutcome
import com.notitia.app.domain.ingestion.MessageIngestionCoordinator
import com.notitia.app.domain.reminder.DeadlineReminderScheduler
import com.notitia.app.domain.timetable.HolidayOverrideEngine
import com.notitia.app.domain.timetable.TimetableCancellationEngine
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

class ScreenshotJunkAndImportantStressTest {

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
    fun test1000ScreenshotDerivedJunkMessagesDoNotFalselyTrigger() {
        val refMillis = ZonedDateTime.of(2026, 12, 5, 11, 30, 0, 0, zone).toInstant().toEpochMilli()

        val exactScreenshotJunk = listOf(
            // Screenshot 1: ACIP Dual Degree promo
            """
            Amrita Integrated Degree Programs - 2026 / 2027
            Study Abroad | Earn Dual Degrees | Expand Your Global Opportunities
            The Amrita Center for International Programs (ACIP) is pleased to announce Integrated Degree Programs in collaboration with prestigious universities across the USA, Europe, and New Zealand.
            These programs are open to undergraduate students currently in their third year of study in Engineering or B.Sc.(Physics)
            List of Universities offering Integrated Programs:
            """.trimIndent(),
            // Screenshot 2: GATE/CAT/GRE voluntary survey
            """
            Microsoft Forms
            https://forms.cloud.microsoft
            The Department is collecting information about your participation in competitive examinations such as GATE, CAT, GRE, GMAT, CUET-PG and other relevant entrance examinations, as well as your future examination interests.
            All students are requested to fill out the following form with accurate details.
            """.trimIndent(),
            // Screenshot 3: Qiskit Fall Fest
            """
            Qiskit Fall Fest 2026 is Here!
            Amrita School of Engineering, Amritapuri, in collaboration with IBM Quantum and Qiskit, invites you to a three-day quantum learning, building, and innovation fest!
            Whether you're completely new to quantum computing or ready to put your skills to the test, this is your chance to learn from experts, build with Qiskit, and compete for exciting prizes.
            What's in Store?
            Day 1 - Lecture Series: Expert talks from industry and academia on quantum computing, plus interactive quizzes
            Day 2 - Hands-On Workshop: A guided, practical journey building with Qiskit
            Day 3 - Quantum Odyssey: A multi-domain quantum hackathon
            """.trimIndent(),
            // Screenshot 4: DAAD Germany Webinar
            """
            Dear All,
            Warm greetings from the Amrita Center for International Programs (ACIP).
            We are pleased to share two upcoming online information sessions organized by DAAD (German Academic Exchange Service) tailored for our Engineering students (B.Tech, M.Tech, and Ph.D.) across all Amrita campuses:
            Engineering Your Future: Online Session with German Universities
            Date & Time: Wednesday, 18 November 2026 | 3:00 PM – 4:00 PM IST
            Focus: Exploring engineering master's and research programs across German universities with live university interaction.
            Building a Life in Germany After Graduation
            """.trimIndent(),
            // Screenshot 5: CIR Panel Event Details
            """
            Event Details:
            Topic: From Campus to Corporate: Bridging the Gap Between Academia and Industry.
            Date: Saturday, 19th December 2026
            Time: 10:00 AM – 11:00 AM
            Venue: E-Learning Studio in WNA building (near Biotech canteen), Amritapuri Campus
            Moderator: Ms. Darshana, CIR
            Panel Members:
            Mr. Ratheesh Raveendran – Sales Solution Manager, Nokia, United Kingdom
            """.trimIndent()
        )

        val junkMessages = mutableListOf<String>()
        junkMessages.addAll(exactScreenshotJunk)

        // Generate >= 1000 tricky junk messages modeled on the screenshots + chat chatter
        val greetings = listOf("", "Namah Shivaya All,\n", "Dear Students,\n", "Warm greetings,\n", "Hi guys, ")
        val eventTopics = listOf(
            "AI & Quantum Computing", "Operating Systems Open Source Meetup", "Algorithms Career Prep",
            "Global Engineering Study Abroad", "Generative AI Bootcamp", "Cloud Architecture Symposium",
            "Placement Readiness Webinar", "Research Paper Colloquium", "Robotics Innovation Conclave",
            "Cybersecurity & AI Ethics Forum"
        )
        val timeSlots = listOf(
            "10:00 AM - 11:00 AM", "3:00 PM - 4:00 PM IST", "2:00 PM - 3:30 PM", "4:15 PM - 5:30 PM", "9:30 AM - 10:30 AM"
        )
        val dateLabels = listOf(
            "Saturday, 19th December 2026", "Wednesday, 18 November 2026", "Friday, 11th December 2026", "December 10 - 12, 2026"
        )
        val eventBodies = listOf(
            "invites you to an online information session with expert talks and interactive quizzes",
            "Event Details: Panel Members and Moderator will share insights on industry careers, exciting prizes!",
            "Hands-On Workshop and hackathon where you can test your skills and win goodies. Register now!",
            "is pleased to announce Dual Degrees and International Programs open to B.Tech AI and CSE students.",
            "collecting information about competitive examinations such as GATE, CAT, GRE, GMAT. Fill out the form if interested."
        )

        // 5 * 10 * 5 * 4 = 1000 generated promo/event/survey junk messages
        for (g in greetings) {
            for (topic in eventTopics) {
                for (slot in timeSlots) {
                    for (idx in dateLabels.indices) {
                        val body = eventBodies[(idx + topic.length) % eventBodies.size]
                        junkMessages += "${g}$topic\nDate: ${dateLabels[idx]}\nTime: $slot\nVenue: Amriteswari Hall\n$body"
                    }
                }
            }
        }

        // Extra casual non-keyword / attendance / room messages
        val chatter = listOf(
            "Hi guys", "Hey all", "Good morning", "Ok sir", "Thanks ma'am", "24 present",
            "35 present", "Attendance will be taken in 5 min", "Sit in S304A", "Meet at N203",
            "Not cancelled, OS lab is still on",
            "Happy weekend everyone", "Link in bio", "Check WhatsApp status"
        )
        junkMessages.addAll(chatter)

        assertTrue("Expected >= 1000 junk cases, got ${junkMessages.size}", junkMessages.size >= 1000)

        val failures = mutableListOf<String>()
        for ((idx, text) in junkMessages.withIndex()) {
            val actual = classifier.classify(text, refMillis).category
            if (actual != MessageCategory.OTHER) {
                failures += "[JUNK#$idx] -> falsely classified as $actual | snippet='${text.replace("\n", " ").take(95)}'"
            }
        }

        assertTrue(
            "${failures.size}/${junkMessages.size} junk messages falsely triggered:\n${failures.take(30).joinToString("\n")}",
            failures.isEmpty()
        )
    }

    @Test
    fun test1000ImportantMessagesMaintainFullAlgorithmIntegrity() = runTest {
        val refMillis = ZonedDateTime.of(2026, 12, 5, 11, 30, 0, 0, zone).toInstant().toEpochMilli()

        // Explicitly verify all 3 highlighted real screenshot messages!
        val workingDayMsg = """
            Namah Shivaya All,

            Please be informed that Saturday, 19 December 2026, will be observed as an Instructional Working Day for the School of Computing, Amritapuri.

            Classes will be conducted as per the Friday timetable.
        """.trimIndent()
        val workingRes = classifier.classify(workingDayMsg, refMillis)
        assertEquals(MessageCategory.NO_HOLIDAY, workingRes.category)
        val holidayDao = FakeTestHolidayDao()
        val holidayEngine = HolidayOverrideEngine(holidayDao, zone)
        val sat19Date = holidayEngine.processNoHolidayMessage(
            MessageEntity(1L, "S4 CSE B 2025 Batch", "Krishna Counselor", workingDayMsg, refMillis, workingRes.category, null, null, "h1")
        )
        assertEquals(LocalDate.of(2026, 12, 19), sat19Date)
        assertEquals("FRI", holidayDao.getAllSnapshot().first().timetableTemplateDayKey)
        assertFalse(holidayDao.getAllSnapshot().first().isHoliday)

        val facilitiesSurveyMsg = """
            Microsoft Forms
            Namah Shivaya,
            All S2 and S4 Advisors are requested to circulate the Institutional Facilities Survey among their respective batches (CSE, AI, AI & DS, QC, Cyber) and ensure that students submit their responses by 16 December 2026 .
            Survey Link: https://forms.cloud.microsoft/r/7S0qQDajq7
        """.trimIndent()
        val facultySurveyMsg = "Please complete the Institutional Faculty Survey by 16 December 2026."
        val s1Res = classifier.classify(facilitiesSurveyMsg, refMillis)
        val s2Res = classifier.classify(facultySurveyMsg, refMillis)
        assertEquals(MessageCategory.ASSIGNMENT, s1Res.category)
        assertEquals(MessageCategory.ASSIGNMENT, s2Res.category)
        assertEquals(LocalDate.of(2026, 12, 16), java.time.Instant.ofEpochMilli(s1Res.dueAtMillis!!).atZone(zone).toLocalDate())
        assertEquals(LocalDate.of(2026, 12, 16), java.time.Instant.ofEpochMilli(s2Res.dueAtMillis!!).atZone(zone).toLocalDate())

        val mandatoryCompetitionMsg = """
            Dear students,
            As part of the *Student Competitions and Achievements initiative under the Strategic Roles and Responsibilities for School Development and Quality Improvement*, all CSE and AI batches students are requested to complete the Google Form shared below
            *Submission is mandatory, and the deadline is 16 December 2026.*
            Google Form: https://docs.google.com/forms/d/e/1FAIpQLSe/viewform
            The information collected is essential for student achievement documentation, record maintenance and school-level reporting.
            Kindly treat this as a priority and ensure timely completion by all students in your respective batches.
        """.trimIndent()
        val compRes = classifier.classify(mandatoryCompetitionMsg, refMillis)
        assertEquals(MessageCategory.ASSIGNMENT, compRes.category)
        assertEquals(LocalDate.of(2026, 12, 16), java.time.Instant.ofEpochMilli(compRes.dueAtMillis!!).atZone(zone).toLocalDate())

        // Now generate >= 1000 important messages across assignments, surveys, cancellations, replacements, holidays, working days, and questions
        val importantCases = mutableListOf<Pair<String, MessageCategory>>()
        val openers = listOf("Namah Shivaya All,\n", "Dear students,\n", "Attention:\n", "")
        val subjects = listOf("OS Lab", "DAA", "Probability", "COA", "Fundamentals of AI", "English Literature", "Soft Skills")
        val deadlines = listOf("by 16 December 2026", "tomorrow by 5 pm", "before Friday", "on 7th Jan")

        // Surveys & mandatory initiatives (28 * 4 = 112)
        val surveyForms = listOf(
            "All students must submit responses for the Institutional Faculty Survey",
            "Institutional Facilities Survey is live, complete responses",
            "Student Competitions and Achievements initiative form — submission is mandatory, deadline",
            "Mandatory feedback survey form submission deadline is"
        )
        for (o in openers) {
            for (sf in surveyForms) {
                for (dl in deadlines) {
                    importantCases += "${o}$sf $dl" to MessageCategory.ASSIGNMENT
                }
            }
        }

        // Academic Assignments, Extensions & Reminders (4 * 7 * 12 = 336)
        val assignTemplates = listOf(
            "Submit %s assignment %s",
            "%s labsheet submission deadline %s",
            "Reminder: %s record extended till %s",
            "%s homework & tutorial upload on Canvas %s"
        )
        for (o in openers) {
            for (subj in subjects) {
                for (tmpl in assignTemplates) {
                    for (dl in deadlines) {
                        importantCases += "${o}${tmpl.format(subj, dl)}" to MessageCategory.ASSIGNMENT
                    }
                }
            }
        }

        // Class cancellations & cutoffs (220+)
        val cancelHours = listOf("1st", "2nd", "3rd", "4th", "6th", "7th", "8th")
        for (o in openers) {
            for (hr in cancelHours) {
                for (subj in subjects) {
                    importantCases += "${o}Tomorrow's $hr hr ($subj) is cancelled" to MessageCategory.CLASS_CANCELLED
                }
                importantCases += "${o}$hr hour is cancelled today" to MessageCategory.CLASS_CANCELLED
            }
            importantCases += "${o}Classes cancelled after 10:40 today" to MessageCategory.CLASS_CANCELLED
            importantCases += "${o}No OS lecture tomorrow" to MessageCategory.CLASS_CANCELLED
        }

        // Class replacements & moves (200+)
        for (o in openers) {
            for (hr in cancelHours) {
                for (subj in subjects) {
                    importantCases += "${o}$subj moved to $hr hour tomorrow" to MessageCategory.CLASS_REPLACED
                }
            }
            importantCases += "${o}Literature on 8th hour and daa class on 7th hour tomorrow" to MessageCategory.CLASS_REPLACED
            importantCases += "${o}Probability theory on 3rd hr instead of OS lab" to MessageCategory.CLASS_REPLACED
        }

        // Working days, Holidays & Questions (150+)
        val weekdayTemplates = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday")
        for (o in openers) {
            for (wd in weekdayTemplates) {
                importantCases += "${o}Saturday, 19 December 2026 will be observed as an Instructional Working Day. Classes as per $wd timetable." to MessageCategory.NO_HOLIDAY
                importantCases += "${o}No holiday next Saturday, follow $wd timetable" to MessageCategory.NO_HOLIDAY
            }
            importantCases += "${o}Holiday tomorrow due to heavy rain" to MessageCategory.HOLIDAY
            importantCases += "${o}No classes on 28th due to bandh" to MessageCategory.HOLIDAY
            for (subj in subjects) {
                importantCases += "${o}Is $subj class cancelled tomorrow?" to MessageCategory.QUESTION
                importantCases += "${o}When is $subj assignment due?" to MessageCategory.QUESTION
            }
        }

        assertTrue("Expected >= 1000 important messages, got ${importantCases.size}", importantCases.size >= 1000)

        val failures = mutableListOf<String>()
        for ((idx, pair) in importantCases.withIndex()) {
            val actual = classifier.classify(pair.first, refMillis).category
            if (actual != pair.second) {
                failures += "[IMP#$idx] expected=${pair.second} got=$actual | '${pair.first.replace("\n", " ").take(95)}'"
            }
        }

        assertTrue(
            "${failures.size}/${importantCases.size} important messages failed:\n${failures.take(30).joinToString("\n")}",
            failures.isEmpty()
        )
    }

    @Test
    fun testFeedDropsUnimportantMessagesAndKeepsLongDeadlinesUntil4HoursPastDue() = runTest {
        val baseSlots = loadDefaultSlots()
        val tempCtx = DummyContext()
        val todoDao = FakeTestTodoDao()
        val groupDao = FakeTestGroupDao()
        val messageDao = FakeTestMessageDao { todoDao.items }
        val prefs = UserPreferences(tempCtx)
        val timetableDao = FakeTestTimetableDao(baseSlots)
        val cancelDao = FakeTestCancellationDao()
        val holidayDao = FakeTestHolidayDao()
        val overrideDao = FakeTestOverrideDao()

        val coordinator = MessageIngestionCoordinator(
            watchedGroupDao = groupDao,
            messageDao = messageDao,
            todoDao = todoDao,
            timetableDao = timetableDao,
            cancellationDao = cancelDao,
            holidayOverrideDao = holidayDao,
            dateSlotOverrideDao = overrideDao,
            userPreferences = prefs,
            classifier = classifier,
            cancellationEngine = TimetableCancellationEngine(timetableDao, cancelDao, zone, overrideDao),
            replacementEngine = TimetableReplacementEngine(timetableDao, overrideDao, cancelDao, zone),
            holidayOverrideEngine = HolidayOverrideEngine(holidayDao, zone),
            reminderScheduler = DeadlineReminderScheduler(tempCtx, todoDao, prefs)
        )

        val dec1 = ZonedDateTime.of(2026, 12, 1, 10, 0, 0, 0, zone).toInstant().toEpochMilli()

        // 1. Unimportant message ("Hi Guys" / promo flyer) is NOT added to the Feed
        val junkOut1 = coordinator.ingestMessage("S4 CSE B", "User", "Hi Guys", dec1, forceEnableGroup = true)
        assertEquals(IngestOutcome.IgnoredUnimportant, junkOut1)
        val junkOut2 = coordinator.ingestMessage("S4 CSE B", "User", "Qiskit Fall Fest 2026 hackathon interactive quiz register now!", dec1 + 1_000L, forceEnableGroup = true)
        assertEquals(IngestOutcome.IgnoredUnimportant, junkOut2)
        assertEquals(0, messageDao.getAllSnapshot().size)

        // 2. Assignment due in 15 days (Dec 16 23:59) > 7-day removal window
        val surveyText = "Institutional Facilities Survey: submit responses by 16 December 2026."
        val outLong = coordinator.ingestMessage("S4 CSE B", "Counselor", surveyText, dec1 + 2_000L, forceEnableGroup = true)
        assertTrue(outLong is IngestOutcome.Stored)
        val longMsgId = (outLong as IngestOutcome.Stored).message.id

        // Assignment due in 2 days (Dec 3 23:59) <= 7-day removal window
        val shortText = "OS assignment submit by 3 December 2026."
        val outShort = coordinator.ingestMessage("S4 CSE B", "CR", shortText, dec1 + 3_000L, forceEnableGroup = true)
        assertTrue(outShort is IngestOutcome.Stored)
        val shortMsgId = (outShort as IngestOutcome.Stored).message.id

        // Check Day 9 (Dec 10): Short message (> 7d & past deadline+4h) is pruned; Long message (> 7d old, deadline Dec 16 still ahead) SURVIVES
        val dec10 = ZonedDateTime.of(2026, 12, 10, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
        coordinator.pruneExpiredFeedMessages(dec10)
        val remainingDec10 = messageDao.getAllSnapshot().map { it.id }.toSet()
        assertFalse(shortMsgId in remainingDec10)
        assertTrue(longMsgId in remainingDec10)

        // Check 2 hours after Dec 16 23:59 (Dec 17 02:00): Long message STILL SURVIVES (within 4h grace)
        val dec17_2am = ZonedDateTime.of(2026, 12, 17, 2, 0, 0, 0, zone).toInstant().toEpochMilli()
        coordinator.pruneExpiredFeedMessages(dec17_2am)
        assertTrue(longMsgId in messageDao.getAllSnapshot().map { it.id })

        // Check 4 hours + 5 mins after Dec 16 23:59 (Dec 17 04:05): Long message is now PRUNED!
        val dec17_405am = ZonedDateTime.of(2026, 12, 17, 4, 5, 0, 0, zone).toInstant().toEpochMilli()
        coordinator.pruneExpiredFeedMessages(dec17_405am)
        assertTrue(messageDao.getAllSnapshot().isEmpty())
    }

    @Test
    fun testBatchIsolationScopesMessagesTodosAndTimetableUpdates() = runTest {
        val slotsA = json.decodeFromString<TimetableDocumentJson>(
            listOf(File("src/main/assets/timetable_s4_cse_a.json"), File("app/src/main/assets/timetable_s4_cse_a.json")).first { it.exists() }.readText()
        ).toEntities("A")
        val slotsB = loadDefaultSlots().map { it.copy(batchId = "B") }
        val tempCtx = DummyContext()
        val todoDao = FakeTestTodoDao()
        val groupDao = FakeTestGroupDao()
        val messageDao = FakeTestMessageDao { todoDao.items }
        val prefs = UserPreferences(tempCtx)
        val timetableDao = FakeTestTimetableDao(slotsA + slotsB)
        val cancelDao = FakeTestCancellationDao()
        val holidayDao = FakeTestHolidayDao()
        val overrideDao = FakeTestOverrideDao()

        val coordinator = MessageIngestionCoordinator(
            watchedGroupDao = groupDao,
            messageDao = messageDao,
            todoDao = todoDao,
            timetableDao = timetableDao,
            cancellationDao = cancelDao,
            holidayOverrideDao = holidayDao,
            dateSlotOverrideDao = overrideDao,
            userPreferences = prefs,
            classifier = classifier,
            cancellationEngine = TimetableCancellationEngine(timetableDao, cancelDao, zone, overrideDao),
            replacementEngine = TimetableReplacementEngine(timetableDao, overrideDao, cancelDao, zone),
            holidayOverrideEngine = HolidayOverrideEngine(holidayDao, zone),
            reminderScheduler = DeadlineReminderScheduler(tempCtx, todoDao, prefs)
        )

        val monMorning = ZonedDateTime.of(2026, 12, 21, 9, 10, 0, 0, zone).toInstant().toEpochMilli()

        // 1. Active batch is B -> ingest cancellation & assignment
        prefs.setSelectedBatch(CseBatch.B, markChosen = true)
        coordinator.ingestMessage("S4 CSE Official", "CR", "2nd hr is cancelled", monMorning, forceEnableGroup = true)
        coordinator.ingestMessage("S4 CSE Official", "CR", "OS assignment submit tomorrow", monMorning + 1_000L, forceEnableGroup = true)

        assertEquals(2, messageDao.getAllSnapshot().count { it.batchId == "B" })
        assertEquals(0, messageDao.getAllSnapshot().count { it.batchId == "A" })
        assertEquals(1, cancelDao.getActiveForDate("2026-12-21").count { it.batchId == "B" })
        assertEquals(0, cancelDao.getActiveForDate("2026-12-21").count { it.batchId == "A" })

        // 2. Switch to Batch A -> Batch A is completely fresh; messages sent under B remain B-only
        prefs.setSelectedBatch(CseBatch.A, markChosen = true)
        assertEquals(0, messageDao.getAllSnapshot().count { it.batchId == "A" })
        assertEquals(0, todoDao.getAllAssignmentsSnapshot().count { it.batchId == "A" })
        assertEquals(0, cancelDao.getActiveForDate("2026-12-21").count { it.batchId == "A" })

        // 3. Message arriving while Batch A is active updates ONLY Batch A
        coordinator.ingestMessage("S4 CSE Official", "CR", "4th hr is cancelled", monMorning + 2_000L, forceEnableGroup = true)
        val cancelsOnMon = cancelDao.getActiveForDate("2026-12-21")
        assertEquals(listOf(2), cancelsOnMon.filter { it.batchId == "B" }.mapNotNull { it.periodNumber })
        assertEquals(listOf(4), cancelsOnMon.filter { it.batchId == "A" }.mapNotNull { it.periodNumber })
    }

    private class DummyContext : ContextWrapper(null) {
        private val tempRoot = java.nio.file.Files.createTempDirectory("notitia_test_ctx").toFile().apply {
            deleteOnExit()
        }
        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = tempRoot
    }

    private class FakeTestGroupDao : WatchedGroupDao {
        private val groups = linkedMapOf<String, WatchedGroupEntity>()
        private val flow = MutableStateFlow<List<WatchedGroupEntity>>(emptyList())
        override fun observeAll(): Flow<List<WatchedGroupEntity>> = flow
        override suspend fun getAllSnapshot(): List<WatchedGroupEntity> = groups.values.toList()
        override suspend fun getByName(groupName: String): WatchedGroupEntity? = groups[groupName]
        override suspend fun insertIgnore(group: WatchedGroupEntity): Long {
            if (groups.containsKey(group.groupName)) return -1L
            groups[group.groupName] = group
            flow.value = groups.values.toList()
            return 1L
        }
        override suspend fun updateLastSeen(groupName: String, timestamp: Long) {
            groups[groupName]?.let { groups[groupName] = it.copy(lastSeenAt = timestamp) }
        }
        override suspend fun setEnabled(groupName: String, enabled: Boolean) {
            groups[groupName]?.let { groups[groupName] = it.copy(isEnabled = enabled) }
        }
        override suspend fun setMappedSubject(groupName: String, subjectCode: String?) {}
        override suspend fun deleteByName(groupName: String) { groups.remove(groupName) }
    }

    private class FakeTestMessageDao(
        private val todosProvider: () -> List<TodoItemEntity>
    ) : MessageDao {
        private val list = mutableListOf<MessageEntity>()
        private val flow = MutableStateFlow<List<MessageEntity>>(emptyList())
        private var nextId = 1L
        override fun observeAll(): Flow<List<MessageEntity>> = flow
        override suspend fun getById(id: Long): MessageEntity? = list.firstOrNull { it.id == id }
        override suspend fun insertIgnore(message: MessageEntity): Long {
            if (list.any { it.dedupHash == message.dedupHash }) return -1L
            val id = nextId++
            list.add(message.copy(id = id))
            flow.value = list.toList()
            return id
        }
        override suspend fun insertAllIgnore(messages: List<MessageEntity>) {}
        override suspend fun getAllSnapshot(): List<MessageEntity> = list.toList()
        override suspend fun getRecentInGroup(batchId: String, groupName: String, sinceMillis: Long, limit: Int): List<MessageEntity> =
            list.filter { it.batchId == batchId && it.groupName == groupName && it.timestamp >= sinceMillis }
                .sortedByDescending { it.timestamp }
                .take(limit)
        override suspend fun updateCategory(messageId: Long, category: MessageCategory) {}
        override suspend fun updateDetectedSubject(messageId: Long, subjectCode: String) {
            val idx = list.indexOfFirst { it.id == messageId }
            if (idx >= 0) list[idx] = list[idx].copy(detectedSubjectCode = subjectCode)
        }
        override suspend fun updateExtractedDueDate(messageId: Long, dueDateText: String) {
            val idx = list.indexOfFirst { it.id == messageId }
            if (idx >= 0) list[idx] = list[idx].copy(extractedDueDateText = dueDateText)
        }
        override suspend fun deleteById(messageId: Long) { list.removeAll { it.id == messageId } }
        override suspend fun deleteOlderThan(cutoffMillis: Long): Int {
            val before = list.size
            list.removeAll { it.timestamp < cutoffMillis }
            return before - list.size
        }
        override suspend fun deleteExpiredMessagesPreservingActiveDeadlines(
            cutoffMillis: Long,
            nowMillis: Long,
            postDeadlineGraceMillis: Long
        ): Int {
            val preservedMsgIds = todosProvider()
                .filter { it.sourceMessageId != null && it.dueAtMillis != null && (it.dueAtMillis + postDeadlineGraceMillis) > nowMillis }
                .mapNotNull { it.sourceMessageId }
                .toSet()
            val before = list.size
            list.removeAll { it.timestamp < cutoffMillis && it.id !in preservedMsgIds }
            flow.value = list.toList()
            return before - list.size
        }
        override suspend fun deleteAllForBatch(batchId: String) {
            list.removeAll { it.batchId == batchId }
            flow.value = list.toList()
        }
        override suspend fun deleteAll() { list.clear() }
    }

    private class FakeTestTodoDao : TodoDao {
        val items = mutableListOf<TodoItemEntity>()
        private val flow = MutableStateFlow<List<TodoItemEntity>>(emptyList())
        private var nextId = 1L
        override fun observeAll(): Flow<List<TodoItemEntity>> = flow
        override suspend fun getById(id: Long): TodoItemEntity? = items.firstOrNull { it.id == id }
        override suspend fun getBySourceMessageId(messageId: Long): TodoItemEntity? = items.firstOrNull { it.sourceMessageId == messageId }
        override suspend fun getPendingAssignmentsWithDeadlines(): List<TodoItemEntity> = items.filter { !it.isDone && it.dueAtMillis != null }
        override suspend fun getAllAssignmentsSnapshot(): List<TodoItemEntity> = items.filter { it.category == MessageCategory.ASSIGNMENT }
        override suspend fun insert(todo: TodoItemEntity): Long {
            val id = if (todo.id > 0L) todo.id else nextId++
            items.removeAll { it.id == id }
            items.add(todo.copy(id = id))
            flow.value = items.toList()
            return id
        }
        override suspend fun update(todo: TodoItemEntity) { insert(todo) }
        override suspend fun setDone(id: Long, isDone: Boolean, completedAtMillis: Long?) {}
        override suspend fun deleteOldDoneTodos(cutoffMillis: Long): Int = 0
        override suspend fun setReminderNotified(id: Long, notified: Boolean) {}
        override suspend fun claimReminderNotification(id: Long): Int = 1
        override suspend fun setEmergencyNotified(id: Long, notified: Boolean) {}
        override suspend fun claimEmergencyNotification(id: Long): Int = 1
        override suspend fun deleteById(id: Long) { items.removeAll { it.id == id } }
        override suspend fun deleteBySourceMessageId(messageId: Long) { items.removeAll { it.sourceMessageId == messageId } }
        override suspend fun deleteExpiredAlerts(nowMillis: Long): Int {
            val before = items.size
            items.removeAll { it.expiresAtMillis != null && it.expiresAtMillis!! <= nowMillis }
            return before - items.size
        }
    }

    private class FakeTestTimetableDao(initial: List<TimetableSlotEntity>) : TimetableDao {
        private val flow = MutableStateFlow(initial)
        override fun observeAll(): Flow<List<TimetableSlotEntity>> = flow
        override suspend fun getSlotsForDay(dayOfWeek: String): List<TimetableSlotEntity> = flow.value.filter { it.dayOfWeek == dayOfWeek }
        override suspend fun getAllSnapshot(): List<TimetableSlotEntity> = flow.value
        override suspend fun count(): Int = flow.value.size
        override suspend fun insertAll(slots: List<TimetableSlotEntity>) {}
        override suspend fun update(slot: TimetableSlotEntity) {}
        override suspend fun countForBatch(batchId: String): Int = flow.value.count { it.batchId == batchId }
        override suspend fun clearBatch(batchId: String) { flow.value = flow.value.filter { it.batchId != batchId } }
        override suspend fun clearAll() {}
    }

    private class FakeTestCancellationDao : ClassCancellationDao {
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
        override suspend fun setActive(id: Long, active: Boolean) {}
        override suspend fun deleteBySourceMessageId(messageId: Long) {}
        override suspend fun deleteByDateAndPeriod(dateIso: String, periodNumber: Int) {}
        override suspend fun deleteByBatchDateAndPeriod(batchId: String, dateIso: String, periodNumber: Int) {}
        override suspend fun deleteMatchingForBatch(batchId: String, dateIso: String, subjectCode: String, periodNumber: Int?) {}
        override suspend fun deleteMatching(dateIso: String, subjectCode: String, periodNumber: Int?) {}
    }

    private class FakeTestOverrideDao : DateSlotOverrideDao {
        private val flow = MutableStateFlow<List<DateSlotOverrideEntity>>(emptyList())
        override fun observeAll(): Flow<List<DateSlotOverrideEntity>> = flow
        override suspend fun getForDate(dateIso: String): List<DateSlotOverrideEntity> = emptyList()
        override suspend fun insert(override: DateSlotOverrideEntity): Long = 1L
        override suspend fun deleteByBatchDateAndPeriod(batchId: String, dateIso: String, periodNumber: Int) {}
        override suspend fun deleteByDateAndPeriod(dateIso: String, periodNumber: Int) {}
        override suspend fun deleteBySourceMessageId(messageId: Long) {}
    }

    private class FakeTestHolidayDao : HolidayOverrideDao {
        private val map = linkedMapOf<String, HolidayOverrideEntity>()
        private val flow = MutableStateFlow<List<HolidayOverrideEntity>>(emptyList())
        override fun observeAll(): Flow<List<HolidayOverrideEntity>> = flow
        override suspend fun getAllSnapshot(): List<HolidayOverrideEntity> = map.values.toList()
        override suspend fun insert(override: HolidayOverrideEntity) {
            map[override.dateIso] = override
            flow.value = map.values.toList()
        }
        override suspend fun deleteByBatchAndDate(batchId: String, dateIso: String) { map.remove(dateIso) }
        override suspend fun deleteByDate(dateIso: String) { map.remove(dateIso) }
        override suspend fun deleteBySourceMessageId(messageId: Long) {}
    }
}
