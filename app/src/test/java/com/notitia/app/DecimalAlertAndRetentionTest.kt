package com.notitia.app

import com.notitia.app.data.local.MessageCategory
import com.notitia.app.data.local.TodoItemEntity
import com.notitia.app.data.preferences.UserPreferences
import com.notitia.app.data.preferences.VibrationStyle
import com.notitia.app.domain.ingestion.MessageIngestionCoordinator
import com.notitia.app.domain.reminder.DeadlineReminderScheduler
import com.notitia.app.domain.reminder.DeviceSoundOption
import com.notitia.app.domain.reminder.SilentModeSoundPlayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DecimalAlertAndRetentionTest {

    @Test
    fun formatHoursHandlesDecimalAndWholeValues() {
        assertEquals("0.5", DeadlineReminderScheduler.formatHoursNumber(0.5f))
        assertEquals("0.5h", DeadlineReminderScheduler.formatHoursCompact(0.5f))
        assertEquals("30 minutes", DeadlineReminderScheduler.formatDurationPhrase(0.5f))
        assertEquals("30 MINUTES", DeadlineReminderScheduler.formatDurationPhrase(0.5f, uppercase = true))

        assertEquals("0.25h", DeadlineReminderScheduler.formatHoursCompact(0.25f))
        assertEquals("15 minutes", DeadlineReminderScheduler.formatDurationPhrase(0.25f))

        assertEquals("1", DeadlineReminderScheduler.formatHoursNumber(1f))
        assertEquals("1h", DeadlineReminderScheduler.formatHoursCompact(1f))
        assertEquals("1 hour", DeadlineReminderScheduler.formatDurationPhrase(1f))
        assertEquals("1 HOUR", DeadlineReminderScheduler.formatDurationPhrase(1f, uppercase = true))

        assertEquals("1.5h", DeadlineReminderScheduler.formatHoursCompact(1.5f))
        assertEquals("1.5 hours", DeadlineReminderScheduler.formatDurationPhrase(1.5f))

        assertEquals("12h", DeadlineReminderScheduler.formatHoursCompact(12f))
        assertEquals("12 hours", DeadlineReminderScheduler.formatDurationPhrase(12f))
    }

    @Test
    fun todoEffectiveLeadHoursSupportsExactDecimalAndLegacyIntFallback() {
        val decimalTodo = TodoItemEntity(
            sourceMessageId = 1L,
            groupName = "S4 CSE B",
            category = MessageCategory.ASSIGNMENT,
            title = "23CSE211 · DAA Lab",
            customLeadHours = null,
            customLeadHoursExact = 0.5f
        )
        assertEquals(0.5f, decimalTodo.customLeadHoursOrNull()!!, 0.0001f)
        assertEquals(0.5f, decimalTodo.effectiveLeadHours(defaultHours = 12f), 0.0001f)

        val legacyTodo = TodoItemEntity(
            sourceMessageId = 2L,
            groupName = "S4 CSE B",
            category = MessageCategory.ASSIGNMENT,
            title = "23CSE214 · OS Lab",
            customLeadHours = 6,
            customLeadHoursExact = null
        )
        assertEquals(6f, legacyTodo.customLeadHoursOrNull()!!, 0.0001f)
        assertEquals(6f, legacyTodo.effectiveLeadHours(defaultHours = 12f), 0.0001f)

        val defaultTodo = TodoItemEntity(
            sourceMessageId = 3L,
            groupName = "S4 CSE B",
            category = MessageCategory.ASSIGNMENT,
            title = "23MAT216 · Sheet",
            customLeadHours = null,
            customLeadHoursExact = null
        )
        assertNull(defaultTodo.customLeadHoursOrNull())
        assertEquals(1.5f, defaultTodo.effectiveLeadHours(defaultHours = 1.5f), 0.0001f)
    }

    @Test
    fun feedRetentionIsExactlySevenDays() {
        assertEquals(7L, MessageIngestionCoordinator.FEED_RETENTION_DAYS)
        val expectedMillis = 7L * 24L * 60L * 60L * 1000L
        assertEquals(expectedMillis, MessageIngestionCoordinator.FEED_RETENTION_MILLIS)

        val now = 1_750_000_000_000L
        val cutoff = now - MessageIngestionCoordinator.FEED_RETENTION_MILLIS
        val olderMessageTs = cutoff - 1_000L
        val newerMessageTs = cutoff + 1_000L
        assertTrue(olderMessageTs < cutoff)
        assertTrue(newerMessageTs >= cutoff)
    }

    @Test
    fun vibrationStylesAndSoundChannelsConfigureCorrectly() {
        val styles = VibrationStyle.entries
        assertEquals(5, styles.size)
        assertTrue(styles.contains(VibrationStyle.NONE))
        assertTrue(styles.contains(VibrationStyle.TIP_TAP))
        assertTrue(styles.contains(VibrationStyle.LONG_DRAG))

        val chDefault = DeadlineReminderScheduler.normalDeadlineChannelId(UserPreferences.SOUND_DUO_BLIP)
        val chCustom = DeadlineReminderScheduler.normalDeadlineChannelId("content://media/internal/audio/media/42")
        assertNotEquals(chDefault, chCustom)

        val options = listOf(
            DeviceSoundOption("Duo Blip (Default)", UserPreferences.SOUND_DUO_BLIP),
            DeviceSoundOption("Chime", "content://media/internal/audio/media/42")
        )
        assertEquals("Duo Blip (Default)", SilentModeSoundPlayer.resolveNormalSoundLabel(UserPreferences.SOUND_DUO_BLIP, options))
        assertEquals("Chime", SilentModeSoundPlayer.resolveNormalSoundLabel("content://media/internal/audio/media/42", options))
    }
}
