package com.notitia.app

import com.notitia.app.service.RawNotificationPayload
import com.notitia.app.service.RawStyleMessage
import com.notitia.app.service.WhatsAppNotificationParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class WhatsAppNotificationParserTest {

    @Test
    fun parsesStandardMessagingStyleGroupNotificationAndStripsInvisibleMarksAndUnreadCount() {
        val payload = RawNotificationPayload(
            packageName = "com.whatsapp",
            flags = 0,
            postTime = 1_700_000_000_000L,
            messagingStyleConversationTitle = "\u200ES4 CSE B (3 messages)\u200F",
            messagingStyleIsGroup = true,
            messagingStyleMessages = listOf(
                RawStyleMessage("Rahul", "2nd hr is cancelled", 1_700_000_000_100L),
                RawStyleMessage("Ananya", "Submit OS Lab tomorrow by 5 pm", 1_700_000_000_200L)
            )
        )

        val parsed = WhatsAppNotificationParser.parse(payload)
        assertNotNull(parsed)
        assertEquals("S4 CSE B", parsed!!.groupName)
        assertEquals(2, parsed.messages.size)
        assertEquals("Rahul", parsed.messages[0].sender)
        assertEquals("2nd hr is cancelled", parsed.messages[0].text)
        assertEquals("Ananya", parsed.messages[1].sender)
    }

    @Test
    fun parsesSenderAtGroupFormatWhenConversationTitleIsMissing() {
        val payload = RawNotificationPayload(
            packageName = "com.whatsapp",
            flags = 0,
            postTime = 1_700_000_000_000L,
            extraTitle = "Class Rep @ S4 CSE B",
            extraText = "Tomorrow's 4th hour DAA cancelled"
        )

        val parsed = WhatsAppNotificationParser.parse(payload)
        assertNotNull(parsed)
        assertEquals("S4 CSE B", parsed!!.groupName)
        assertEquals(1, parsed.messages.size)
        assertEquals("Class Rep", parsed.messages[0].sender)
        assertEquals("Tomorrow's 4th hour DAA cancelled", parsed.messages[0].text)
    }

    @Test
    fun parsesKnownGroupFallbackWhenExtraIsGroupFlagIsMissing() {
        val payload = RawNotificationPayload(
            packageName = "com.whatsapp.w4b",
            flags = 0,
            postTime = 1_700_000_000_000L,
            extraTitle = "S4 CSE B (2 messages)",
            extraTextLines = listOf(
                "Meera: OS Lab cancelled today",
                "Kiran: Noted"
            )
        )

        val parsed = WhatsAppNotificationParser.parse(
            payload = payload,
            knownGroupNames = setOf("s4 cse b")
        )
        assertNotNull(parsed)
        assertEquals("S4 CSE B", parsed!!.groupName)
        assertEquals(2, parsed.messages.size)
        assertEquals("Meera", parsed.messages[0].sender)
        assertEquals("OS Lab cancelled today", parsed.messages[0].text)
    }

    @Test
    fun ignoresOneOnOneDmsAndGroupSummaryNotifications() {
        val dm = RawNotificationPayload(
            packageName = "com.whatsapp",
            flags = 0,
            postTime = 1_700_000_000_000L,
            messagingStyleIsGroup = false,
            extraTitle = "Mom",
            extraText = "Call me when free"
        )
        assertNull(WhatsAppNotificationParser.parse(dm))

        val summary = RawNotificationPayload(
            packageName = "com.whatsapp",
            flags = 0x00000200,
            postTime = 1_700_000_000_000L,
            extraConversationTitle = "S4 CSE B",
            extraText = "2 new messages"
        )
        assertNull(WhatsAppNotificationParser.parse(summary))
    }
}
