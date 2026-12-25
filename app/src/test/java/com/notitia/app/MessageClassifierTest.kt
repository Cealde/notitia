package com.notitia.app

import com.notitia.app.data.local.MessageCategory
import com.notitia.app.domain.classifier.RuleBasedMessageClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class MessageClassifierTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    private val classifier = RuleBasedMessageClassifier(zone)
    private val refMillis = ZonedDateTime.of(2026, 12, 22, 10, 0, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun stage1_questionsTakePrecedenceOverCancellationKeywords() {
        val q1 = classifier.classify("is OS class cancelled today?", refMillis)
        val q2 = classifier.classify("Will tomorrow's 2nd hr be cancelled", refMillis)
        val q3 = classifier.classify("Anyone knows when assignment is due?", refMillis)

        assertEquals(MessageCategory.QUESTION, q1.category)
        assertEquals(MessageCategory.QUESTION, q2.category)
        assertEquals(MessageCategory.QUESTION, q3.category)
    }

    @Test
    fun stage2_cancellationExamplesClassifyCorrectly() {
        val samples = listOf(
            "2nd hr is cancelled",
            "Today's 8th hr is cancelled",
            "Tomorrow's 6th hr (probability) & 8th hr (aptitude) is cancelled",
            "Tomorrow's 4th hour DAA cancelled",
            "Tomorrow's 7th hour verbal cancelled",
            "OS Lab is cancelled today",
            "No lecture today",
            "Sir is absent, free period"
        )
        samples.forEach { text ->
            val result = classifier.classify(text, refMillis)
            assertEquals("Expected CLASS_CANCELLED for: $text", MessageCategory.CLASS_CANCELLED, result.category)
        }
    }

    @Test
    fun stage2_negativeCancellationSignalsPreventFalsePositives() {
        val r1 = classifier.classify("OS class is not cancelled today", refMillis)
        val r2 = classifier.classify("Tomorrow's 4th hour is not cancelled", refMillis)
        val r3 = classifier.classify("24 present", refMillis)

        assertEquals(MessageCategory.OTHER, r1.category)
        assertEquals(MessageCategory.OTHER, r2.category)
        assertEquals(MessageCategory.OTHER, r3.category)
    }

    @Test
    fun stage2_assignmentsAndRemindersExtractDueDateAndTimestamp() {
        val result = classifier.classify("Submit OS Lab report tomorrow by 5 pm", refMillis)
        assertEquals(MessageCategory.ASSIGNMENT, result.category)
        assertEquals(false, result.isReminder)
        assertNotNull(result.dueDateText)
        assertNotNull(result.dueAtMillis)
        assertTrue(result.dueAtMillis!! > refMillis)

        val reminder = classifier.classify("Gentle reminder: upload OS Lab record on Canvas tomorrow by 7 pm", refMillis)
        assertEquals(MessageCategory.ASSIGNMENT, reminder.category)
        assertEquals(true, reminder.isReminder)
        assertNotNull(reminder.dueAtMillis)
    }

    @Test
    fun noHolidayAndClassIsOnMessagesClassifyAsNoHolidayInsteadOfCancelled() {
        val samples = listOf(
            "No holiday tomorrow",
            "There is class on next Saturday",
            "Class is on coming Saturday",
            "Holiday is cancelled on 25/12",
            "Saturday is a working day"
        )
        samples.forEach { text ->
            val result = classifier.classify(text, refMillis)
            assertEquals("Expected NO_HOLIDAY for: $text", MessageCategory.NO_HOLIDAY, result.category)
        }
        assertEquals(MessageCategory.QUESTION, classifier.classify("Is Saturday a holiday?", refMillis).category)
    }

    @Test
    fun holidayAndNoClassesMessagesClassifyAsHoliday() {
        val samples = listOf(
            "Holiday tomorrow",
            "Tomorrow is a holiday",
            "No classes day after tomorrow",
            "College closed on Friday"
        )
        samples.forEach { text ->
            val result = classifier.classify(text, refMillis)
            assertEquals("Expected HOLIDAY for: $text", MessageCategory.HOLIDAY, result.category)
        }
    }

    @Test
    fun classesOnOrdinalDatesClassifyAsNoHolidayAndLabTutorialHomeworkAsAssignment() {
        assertEquals(MessageCategory.NO_HOLIDAY, classifier.classify("There are classes on 26th", refMillis).category)
        assertEquals(MessageCategory.NO_HOLIDAY, classifier.classify("Classes on 2nd", refMillis).category)
        assertEquals(MessageCategory.CLASS_CANCELLED, classifier.classify("Class on Saturday is cancelled", refMillis).category)

        val assignmentSamples = listOf(
            "Complete Lab 4 before Friday",
            "Upload labsheet 3 on Canvas",
            "Tutorial 2 is due tomorrow",
            "Finish today's homework"
        )
        assignmentSamples.forEach { text ->
            assertEquals("Expected ASSIGNMENT for: $text", MessageCategory.ASSIGNMENT, classifier.classify(text, refMillis).category)
        }
        assertEquals(MessageCategory.CLASS_CANCELLED, classifier.classify("OS Lab is cancelled today", refMillis).category)
        assertEquals(MessageCategory.CLASS_CANCELLED, classifier.classify("Tutorial hour is cancelled", refMillis).category)
    }

    @Test
    fun cutoffCancellationsAndClassReplacementsClassifyProperlyWithoutMisfiring() {
        assertEquals(MessageCategory.CLASS_CANCELLED, classifier.classify("Classes cancelled after 10:40", refMillis).category)
        assertEquals(MessageCategory.CLASS_CANCELLED, classifier.classify("Classes till 10:40", refMillis).category)
        assertEquals(MessageCategory.CLASS_CANCELLED, classifier.classify("1st, 2nd & 3rd hr cancelled today", refMillis).category)

        // Safeguard: subject + "till <time>" must NOT misfire as cancelling classes after 10:40
        assertEquals(MessageCategory.OTHER, classifier.classify("OS lab class till 10:40", refMillis).category)

        val replacements = listOf(
            "COA on 6th hour tomorrow",
            "3rd hr preponed to 1st hr",
            "4th hr DSA postponed to 7th hour",
            "Probability theory on 3rd hour",
            "Probability theory from 10:50 to 11:40",
            "DAA instead of OS on 3rd hr"
        )
        replacements.forEach { text ->
            assertEquals("Expected CLASS_REPLACED for: $text", MessageCategory.CLASS_REPLACED, classifier.classify(text, refMillis).category)
        }

        // Plain "postponed" without a destination hour remains CLASS_CANCELLED
        assertEquals(MessageCategory.CLASS_CANCELLED, classifier.classify("OS lecture postponed", refMillis).category)
    }

    @Test
    fun allWhatsAppTrainingScreenshotsClassifyAccurately() {
        val assignments = listOf(
            "Daa assignment extended to 7th jan",
            "Probability lab 5 due tomorrow",
            "Literature homework submission on 1st jan",
            "Coa submission tomorrow",
            "Work out atleast 10 q this week\n5 linear arrangement+ 5 circular arrangement questions"
        )
        assignments.forEach { text ->
            assertEquals("Expected ASSIGNMENT for: $text", MessageCategory.ASSIGNMENT, classifier.classify(text, refMillis).category)
        }

        val cancelled = listOf(
            "Daa class cancelled tomorrow",
            "2nd hr is cancelled",
            "Today's 8th hr is cancelled",
            "Tomorrow's 6th hr (probability) & 8th hr (aptitude) is cancelled",
            "Tomorrow's 4th hour DAA cancelled",
            "Tomorrow's 7th hour verbal cancelled",
            "Today's 8th hour (COA) is cancelled.",
            "Class cancelled for Insights into life through English lit tomorrow (for cse A and B)",
            "It wont be possible to cancel the lab hour for tomm............. So tomm class only till 10:40"
        )
        cancelled.forEach { text ->
            assertEquals("Expected CLASS_CANCELLED for: $text", MessageCategory.CLASS_CANCELLED, classifier.classify(text, refMillis).category)
        }

        val replaced = listOf(
            "Literature class on 4th hour",
            "Os theory moved to 8th hour",
            "Daa theory moved to 9th hour tomorrow",
            "Literature on 8th hour and daa class on 7th hour tomorrow",
            "OS Lab on 7th and 8th hour",
            "OS Lab on 7th and 8th hour tomorrow",
            "Daa theory moved to 1st hour tomorrow",
            "Today's 6th hr COA is postponed to Tuesday 6th hr.\nAnd 7th hr Maths is postponed to Monday 6th hr.",
            "Today's 8th hr will be DAA.",
            "Tomorrow's 8th hour will be COA, and the last hour will be free.",
            "Today's 6th hr will be COA instead of OS",
            "Today's last hour is also COA",
            "7th hour (23MAT216) preponed to 1:30 - 2:20",
            "Advisory meeting tmrw at 12:30"
        )
        replaced.forEach { text ->
            assertEquals("Expected CLASS_REPLACED for: $text", MessageCategory.CLASS_REPLACED, classifier.classify(text, refMillis).category)
        }

        assertEquals(MessageCategory.NO_HOLIDAY, classifier.classify("No holiday tomorrow", refMillis).category)
        assertEquals(MessageCategory.OTHER, classifier.classify("Attendance will be taken in 5 min", refMillis).category)
        assertEquals(MessageCategory.OTHER, classifier.classify("24 present", refMillis).category)
        assertEquals(MessageCategory.OTHER, classifier.classify("Everyone should be present", refMillis).category)
    }
}
