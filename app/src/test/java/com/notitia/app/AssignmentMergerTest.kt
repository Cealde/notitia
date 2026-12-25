package com.notitia.app

import com.notitia.app.data.local.MessageCategory
import com.notitia.app.data.local.TodoItemEntity
import com.notitia.app.domain.ingestion.AssignmentMerger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssignmentMergerTest {

    @Test
    fun reminderNotificationMergesNewDeadlineAndDetailsIntoExistingAssignment() {
        val existing = TodoItemEntity(
            id = 5L,
            sourceMessageId = 100L,
            groupName = "S4 CSE B",
            category = MessageCategory.ASSIGNMENT,
            title = "23CSE214 · Submit OS Lab report tomorrow by 5 pm",
            dueDateText = "tomorrow by 5 pm",
            dueAtMillis = 1_700_000_000_000L,
            reminderNotified = true,
            isDone = false,
            createdAt = 1_699_900_000_000L
        )

        val match = AssignmentMerger.findMatch(
            incomingText = "Reminder: upload OS Lab report on Canvas tomorrow by 7 pm",
            incomingGroup = "S4 CSE B",
            incomingSubject = "23CSE214",
            isReminder = true,
            existingAssignments = listOf(existing)
        )

        assertNotNull(match)
        val merged = AssignmentMerger.merge(
            existing = match!!,
            incomingText = "Reminder: upload OS Lab report on Canvas tomorrow by 7 pm",
            incomingDueDateText = "tomorrow by 7 pm",
            incomingDueAtMillis = 1_700_007_200_000L
        )

        assertEquals(5L, merged.id)
        assertEquals(1_700_007_200_000L, merged.dueAtMillis)
        assertEquals("tomorrow by 7 pm", merged.dueDateText)
        assertEquals(false, merged.reminderNotified)
        assertTrue(merged.notes!!.contains("Canvas"))
    }

    @Test
    fun distinctAssignmentDoesNotFalselyMerge() {
        val existing = TodoItemEntity(
            id = 6L,
            sourceMessageId = 101L,
            groupName = "S4 CSE B",
            category = MessageCategory.ASSIGNMENT,
            title = "23CSE214 · Submit OS Lab report",
            dueDateText = "tomorrow",
            dueAtMillis = 1_700_000_000_000L,
            isDone = false,
            createdAt = 1_699_900_000_000L
        )

        val match = AssignmentMerger.findMatch(
            incomingText = "Submit DAA dynamic programming homework Friday",
            incomingGroup = "S4 CSE B",
            incomingSubject = "23CSE211",
            isReminder = false,
            existingAssignments = listOf(existing)
        )

        assertNull(match)
    }

    @Test
    fun extensionWithoutNumberAssumesLatestNumerically() {
        val assign1 = TodoItemEntity(
            id = 10L,
            sourceMessageId = 200L,
            groupName = "S4 CSE B",
            category = MessageCategory.ASSIGNMENT,
            title = "23CSE214 · OS Assignment 1",
            dueDateText = "Monday",
            dueAtMillis = 1_700_000_000_000L,
            isDone = false,
            createdAt = 1_699_800_000_000L
        )
        val assign2 = TodoItemEntity(
            id = 11L,
            sourceMessageId = 201L,
            groupName = "S4 CSE B",
            category = MessageCategory.ASSIGNMENT,
            title = "23CSE214 · OS Assignment 2",
            dueDateText = "Wednesday",
            dueAtMillis = 1_700_100_000_000L,
            isDone = false,
            createdAt = 1_699_900_000_000L
        )

        val match = AssignmentMerger.findMatch(
            incomingText = "Submission extended to Friday 5 pm",
            incomingGroup = "S4 CSE B",
            incomingSubject = null,
            isReminder = true,
            existingAssignments = listOf(assign1, assign2)
        )
        assertNotNull(match)
        assertEquals(11L, match!!.id)
    }

    @Test
    fun extensionForUnseenNumberCreatesNewAssignmentInsteadOfMerging() {
        val assign1 = TodoItemEntity(
            id = 12L,
            sourceMessageId = 202L,
            groupName = "S4 CSE B",
            category = MessageCategory.ASSIGNMENT,
            title = "23CSE214 · OS Assignment 1",
            dueDateText = "Monday",
            dueAtMillis = 1_700_000_000_000L,
            isDone = false,
            createdAt = 1_699_800_000_000L
        )

        val match = AssignmentMerger.findMatch(
            incomingText = "OS Assignment 3 submission extended to 28 Dec 5 pm",
            incomingGroup = "S4 CSE B",
            incomingSubject = "23CSE214",
            isReminder = true,
            existingAssignments = listOf(assign1)
        )
        assertNull(match)
    }
}
