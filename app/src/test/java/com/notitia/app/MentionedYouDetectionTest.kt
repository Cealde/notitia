package com.notitia.app

import com.notitia.app.domain.ingestion.MessageIngestionCoordinator
import com.notitia.app.domain.timetable.TeacherAlertParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class MentionedYouDetectionTest {

    @Test
    fun detectsStandaloneMentionedYouMarker() {
        assertTrue(MessageIngestionCoordinator.isMentionedYouMarker("📢Mentioned you"))
        assertTrue(MessageIngestionCoordinator.isMentionedYouMarker("📢 Mentioned you"))
        assertTrue(MessageIngestionCoordinator.isMentionedYouMarker("📣 mentioned you!"))
        assertTrue(MessageIngestionCoordinator.isMentionedYouMarker("Mentioned you"))
        assertFalse(MessageIngestionCoordinator.isMentionedYouMarker("OS exam tomorrow at 9am"))
    }

    @Test
    fun stripsInlineMentionedYouPrefix() {
        val (matched1, body1) = MessageIngestionCoordinator.stripMentionedYouPrefix("📢Mentioned you\nPlease come to S206 at 3:30")
        assertTrue(matched1)
        assertEquals("Please come to S206 at 3:30", body1)

        val (matched2, body2) = MessageIngestionCoordinator.stripMentionedYouPrefix("📢 Mentioned you: @Rahul submit lab sheet by 5pm")
        assertTrue(matched2)
        assertEquals("@Rahul submit lab sheet by 5pm", body2)

        val (matched3, body3) = MessageIngestionCoordinator.stripMentionedYouPrefix("Regular class announcement")
        assertFalse(matched3)
        assertEquals("Regular class announcement", body3)
    }

    @Test
    fun detectsSpecificPeopleTargeting() {
        assertTrue(MessageIngestionCoordinator.looksTargetedAtSpecificPeople("@Rahul meet me at 3pm", hasRollTargeting = false))
        assertTrue(MessageIngestionCoordinator.looksTargetedAtSpecificPeople("These students report to A201B", hasRollTargeting = false))
        assertTrue(MessageIngestionCoordinator.looksTargetedAtSpecificPeople("Submit record by 5pm", hasRollTargeting = true))
        assertFalse(MessageIngestionCoordinator.looksTargetedAtSpecificPeople("Tomorrow is a holiday for all", hasRollTargeting = false))
    }

    @Test
    fun teacherAlertParserAcceptsForcedWhatsAppMentionWithoutMatchingName() {
        val zone = ZoneId.of("Asia/Kolkata")
        val refMs = LocalDate.of(2026, 12, 28).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()

        val withoutFlag = TeacherAlertParser.parse(
            text = "@nickname come and meet me at 11:40",
            groupName = "S4 CSE B OS",
            sender = "Deepthi Miss",
            mappedSubjectCode = "23CSE214",
            selectedElective = null,
            referenceTimestampMillis = refMs,
            activeBatchId = "B",
            userRollNumber = 40,
            zoneId = zone,
            userName = "Rahul",
            forceMentionedYou = false
        )
        assertNull(withoutFlag)

        val withFlag = TeacherAlertParser.parse(
            text = "@nickname come and meet me at 11:40",
            groupName = "S4 CSE B OS",
            sender = "Deepthi Miss",
            mappedSubjectCode = "23CSE214",
            selectedElective = null,
            referenceTimestampMillis = refMs,
            activeBatchId = "B",
            userRollNumber = 40,
            zoneId = zone,
            userName = "Rahul",
            forceMentionedYou = true
        )
        assertNotNull(withFlag)
        assertEquals(LocalTime.of(11, 40), withFlag!!.meetingTime)
        val expectedExpiry = LocalDate.of(2026, 12, 28).atTime(12, 40).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expectedExpiry, withFlag.expiresAtMillis)
        assertTrue(withFlag.title.contains("11:40 am", ignoreCase = true))
    }
}
