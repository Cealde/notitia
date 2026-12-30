package com.notitia.app

import com.notitia.app.domain.classifier.DueDateParser
import com.notitia.app.domain.classifier.RuleBasedMessageClassifier
import com.notitia.app.domain.ingestion.MessageIngestionCoordinator
import com.notitia.app.domain.timetable.SubjectMatcher
import com.notitia.app.data.local.MessageCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class StaggeredMessageEnrichmentTest {

    @Test
    fun screenshotSequenceFragmentsAreClassifiedAndEnrichedProperly() {
        val zone = ZoneId.of("Asia/Kolkata")
        val refMs = LocalDate.of(2026, 12, 30).atTime(10, 39).atZone(zone).toInstant().toEpochMilli()
        val classifier = RuleBasedMessageClassifier()

        val m1 = "Please go through the video files I have uploaded in teams"
        val m2 = "Please upload the homework problems"
        val m3 = "Please share this message with cse b"
        val m4 = "From Sreeja Miss"

        // m2 is classified as ASSIGNMENT even without subject or due date
        assertEquals(MessageCategory.ASSIGNMENT, classifier.classify(m2, refMs).category)

        // m1, m3, m4 are standalone OTHER fragments
        assertEquals(MessageCategory.OTHER, classifier.classify(m1, refMs).category)
        assertEquals(MessageCategory.OTHER, classifier.classify(m3, refMs).category)
        assertEquals(MessageCategory.OTHER, classifier.classify(m4, refMs).category)

        // m4 is detected as a staggered fragment and maps Sreeja Miss -> Probability (23MAT216)
        assertTrue(MessageIngestionCoordinator.isStaggeredContextFragment(m4))
        val subj = SubjectMatcher.analyze(m4, mappedSubjectCode = null, selectedElective = null)
        assertFalse(subj.isOnlyUnselectedElective)
        assertEquals(listOf("23MAT216"), subj.subjectCodes)

        // m2 itself has no subject on its own
        val m2Subj = SubjectMatcher.analyze(m2, mappedSubjectCode = null, selectedElective = null)
        assertTrue(m2Subj.subjectCodes.isEmpty())
    }

    @Test
    fun staggeredDueDateAndFacultyFragmentsAreDetected() {
        val zone = ZoneId.of("Asia/Kolkata")
        val refMs = LocalDate.of(2026, 12, 30).atTime(10, 39).atZone(zone).toInstant().toEpochMilli()

        assertTrue(MessageIngestionCoordinator.isStaggeredContextFragment("by tomorrow 5pm"))
        assertTrue(MessageIngestionCoordinator.isStaggeredContextFragment("due Friday"))
        assertTrue(MessageIngestionCoordinator.isStaggeredContextFragment("From Deepthi Miss"))
        assertTrue(MessageIngestionCoordinator.isStaggeredContextFragment("for probability"))

        val due = DueDateParser.parse("by tomorrow 5pm", refMs, zone)
        assertNotNull(due)
        assertTrue(due!!.displayText.contains("tomorrow", ignoreCase = true))
        assertTrue(due.dueAtMillis > refMs)

        // Long unrelated chat message without attribution prefix should NOT be treated as a fragment
        val longChatter = "Hey everyone did anyone understand what happened during the assembly yesterday morning because I missed the whole first half and nobody told me anything about it at all"
        assertFalse(MessageIngestionCoordinator.isStaggeredContextFragment(longChatter))
    }

    @Test
    fun facultyNamesResolveToExpectedSubjectCodes() {
        assertEquals(
            listOf("23MAT216"),
            SubjectMatcher.analyze("From Sreeja Miss", null, null).subjectCodes
        )
        assertEquals(
            listOf("23CSE214"),
            SubjectMatcher.analyze("from deepthi miss", null, null).subjectCodes
        )
        assertEquals(
            listOf("23CSE211"),
            SubjectMatcher.analyze("by Remya ma'am", null, null).subjectCodes
        )
        assertEquals(
            listOf("23CSE401"),
            SubjectMatcher.analyze("from Geethu miss", null, null).subjectCodes
        )
        assertEquals(
            listOf("23CSE213"),
            SubjectMatcher.analyze("from Sethulekshmi miss", null, null).subjectCodes
        )
    }

    @Test
    fun dueDisplayFormatsToOrdinalMonthAndTime() {
        val zone = ZoneId.of("Asia/Kolkata")
        val refMs = LocalDate.of(2026, 12, 30).atTime(10, 39).atZone(zone).toInstant().toEpochMilli()
        val parsed = DueDateParser.parse("submit assignment due 2nd 5pm", refMs, zone)
        assertNotNull(parsed)
        val formatted12 = com.notitia.app.ui.theme.TimeFormatHelper.formatDueDisplay(
            rawDueDateText = parsed!!.displayText,
            dueAtMillis = parsed.dueAtMillis,
            use24Hour = false,
            zoneId = zone
        )
        assertTrue("Expected 2nd Jan 5:00 pm, got: $formatted12", formatted12!!.startsWith("2nd Jan 5:00"))
        assertTrue(formatted12.contains("pm", ignoreCase = true))

        val formatted24 = com.notitia.app.ui.theme.TimeFormatHelper.formatDueDisplay(
            rawDueDateText = parsed.displayText,
            dueAtMillis = parsed.dueAtMillis,
            use24Hour = true,
            zoneId = zone
        )
        assertEquals("2nd Jan 17:00", formatted24)

        // Fallback when dueAtMillis is unavailable still strips redundant leading preposition
        assertEquals(
            "5pm",
            com.notitia.app.ui.theme.TimeFormatHelper.formatDueDisplay(
                rawDueDateText = "by 5pm",
                dueAtMillis = null,
                use24Hour = false,
                zoneId = zone
            )
        )
    }
}
