package com.notitia.app.domain.ingestion

import com.notitia.app.data.local.MessageCategory
import com.notitia.app.data.local.TodoItemEntity
import com.notitia.app.domain.timetable.SubjectMatcher

object AssignmentMerger {

    private val assignmentNumberRegex = Regex(
        """\b(?:assignment|assign|assgn|asgn|homework|hw|lab|expt|experiment|task|record|module|unit|quiz)\s*(?:#|no\.?|number)?\s*(\d{1,2})\b|\b#(\d{1,2})\b""",
        RegexOption.IGNORE_CASE
    )

    private val stopWords = setOf(
        "the", "a", "an", "is", "are", "was", "were", "be", "been", "to", "of", "in", "on", "at",
        "for", "by", "with", "from", "and", "or", "all", "everyone", "please", "pls", "kindly",
        "reminder", "gentle", "friendly", "remind", "dont", "forget", "last", "day", "final", "call",
        "assignment", "homework", "hw", "submit", "submission", "upload", "deadline", "due", "date",
        "today", "tomorrow", "tmrw", "tmw", "tonight", "monday", "tuesday", "wednesday",
        "thursday", "friday", "saturday", "sunday", "am", "pm", "extended", "till", "until",
        "postponed", "shifted", "moved", "new", "update", "note", "that", "this", "your", "have", "has", "will",
        "bring", "carry", "come", "laptop", "laptops", "copy", "copies", "manual", "manuals",
        "notebook", "notebooks", "book", "books", "charger", "chargers"
    )

    fun extractAssignmentNumber(text: String): Int? {
        val match = assignmentNumberRegex.find(text) ?: return null
        val raw = match.groupValues[1].ifBlank { match.groupValues[2] }
        return raw.toIntOrNull()
    }

    fun findMatch(
        incomingText: String,
        incomingGroup: String,
        incomingSubject: String?,
        isReminder: Boolean,
        existingAssignments: List<TodoItemEntity>
    ): TodoItemEntity? {
        val candidates = existingAssignments.filter {
            it.category == MessageCategory.ASSIGNMENT && !it.isDone
        }
        if (candidates.isEmpty()) return null

        val incomingNumber = extractAssignmentNumber(incomingText)
        val incomingTokens = extractTokens(incomingText)
        val bringVerbCheck = Regex("""\b(?:bring|carry|come\s+with)\b""", RegexOption.IGNORE_CASE)
        val realAssignCheck = Regex("""\b(?:assignment|homework|hw|labsheet|lab\s*sheet|submission|submit|deadline|due|upload|extended)\b""", RegexOption.IGNORE_CASE)
        if (bringVerbCheck.containsMatchIn(incomingText) && !realAssignCheck.containsMatchIn(incomingText)) {
            return null
        }

        // When an explicit assignment number is given (e.g., "Assignment 2"),
        // only match an existing assignment with that exact number (and matching subject if both known).
        // If none exists, return null so a new assignment is created!
        if (incomingNumber != null) {
            val numberMatches = candidates.filter { candidate ->
                val candNum = extractAssignmentNumber(candidate.title)
                if (candNum != incomingNumber) return@filter false
                val candSubj = SubjectMatcher.extractSubjects(candidate.title).firstOrNull()
                if (!incomingSubject.isNullOrBlank() && !candSubj.isNullOrBlank()) {
                    incomingSubject.equals(candSubj, ignoreCase = true)
                } else {
                    true
                }
            }
            return numberMatches.maxByOrNull { it.createdAt }
        }

        // If no assignment number is mentioned, try strong token/subject overlap first.
        var bestMatch: TodoItemEntity? = null
        var bestScore = 0.0

        for (candidate in candidates) {
            val existingSubject = SubjectMatcher.extractSubjects(candidate.title).firstOrNull()
            val subjectMatches = !incomingSubject.isNullOrBlank() &&
                incomingSubject.equals(existingSubject, ignoreCase = true)
            val subjectConflicts = !incomingSubject.isNullOrBlank() &&
                !existingSubject.isNullOrBlank() &&
                !incomingSubject.equals(existingSubject, ignoreCase = true)

            if (subjectConflicts) continue

            val existingTokens = extractTokens(candidate.title + " " + (candidate.notes ?: ""))
            val shared = incomingTokens.intersect(existingTokens)
            val unionSize = incomingTokens.union(existingTokens).size.coerceAtLeast(1)
            val jaccard = shared.size.toDouble() / unionSize.toDouble()
            val sameGroup = candidate.groupName.equals(incomingGroup, ignoreCase = true)

            val qualifies = when {
                subjectMatches && (shared.isNotEmpty() || isReminder) -> true
                shared.size >= 2 && jaccard >= 0.30 -> true
                isReminder && sameGroup && shared.isNotEmpty() -> true
                else -> false
            }

            if (qualifies) {
                val candNum = extractAssignmentNumber(candidate.title) ?: 0
                val score = jaccard +
                    (if (subjectMatches) 0.5 else 0.0) +
                    (if (sameGroup) 0.2 else 0.0) +
                    (shared.size * 0.1) +
                    (candNum * 0.01)
                if (score > bestScore) {
                    bestScore = score
                    bestMatch = candidate
                }
            }
        }

        if (bestMatch != null) return bestMatch

        // Fallback for pure extensions/reminders with NO assignment number & NO distinct subject
        // (e.g., "Submission extended to Friday 5 pm"): pick the latest numerically (then most recent)
        // in the same group, or return null if that group has no existing assignment.
        if (isReminder && incomingSubject == null) {
            val groupCandidates = candidates.filter {
                it.groupName.equals(incomingGroup, ignoreCase = true)
            }
            if (groupCandidates.isNotEmpty()) {
                return groupCandidates.maxWithOrNull(
                    compareBy<TodoItemEntity> { extractAssignmentNumber(it.title) ?: -1 }
                        .thenBy { it.createdAt }
                )
            }
        }

        return null
    }

    fun merge(
        existing: TodoItemEntity,
        incomingText: String,
        incomingDueDateText: String?,
        incomingDueAtMillis: Long?
    ): TodoItemEntity {
        val cleanIncoming = incomingText.trim()
        val deadlineChanged = incomingDueAtMillis != null && incomingDueAtMillis != existing.dueAtMillis

        val updatedDueAt = incomingDueAtMillis ?: existing.dueAtMillis
        val updatedDueText = incomingDueDateText ?: existing.dueDateText

        val combinedExisting = (existing.title + " " + (existing.notes ?: "")).lowercase()
        val hasNewDetails = extractTokens(cleanIncoming).any { token ->
            token !in extractTokens(combinedExisting)
        } || deadlineChanged || (cleanIncoming.length > 8 && !combinedExisting.contains(cleanIncoming.lowercase()))

        val updatedNotes = if (hasNewDetails) {
            val existingNotes = existing.notes?.trim().orEmpty()
            if (existingNotes.isEmpty()) {
                "Update: $cleanIncoming"
            } else if (!existingNotes.contains(cleanIncoming, ignoreCase = true)) {
                "$existingNotes\n• $cleanIncoming"
            } else {
                existingNotes
            }
        } else {
            existing.notes
        }

        return existing.copy(
            dueDateText = updatedDueText,
            dueAtMillis = updatedDueAt,
            notes = updatedNotes,
            reminderNotified = if (deadlineChanged) false else existing.reminderNotified,
            emergencyNotified = if (deadlineChanged) false else existing.emergencyNotified
        )
    }

    fun extractTokens(text: String): Set<String> {
        return text.lowercase()
            .replace(Regex("""[^a-z0-9\s]"""), " ")
            .split(Regex("""\s+"""))
            .filter { it.length >= 2 && it !in stopWords }
            .toSet()
    }
}
