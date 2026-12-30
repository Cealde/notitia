package com.notitia.app.domain.ingestion

import com.notitia.app.data.local.BringReminderDao
import com.notitia.app.data.local.BringReminderEntity
import com.notitia.app.data.local.ClassCancellationDao
import com.notitia.app.data.local.ClassCancellationEntity
import com.notitia.app.data.local.DateSlotOverrideDao
import com.notitia.app.data.local.DateSlotOverrideEntity
import com.notitia.app.data.local.HolidayOverrideDao
import com.notitia.app.data.local.MessageCategory
import com.notitia.app.data.local.MessageDao
import com.notitia.app.data.local.MessageEntity
import com.notitia.app.data.local.TimetableDao
import com.notitia.app.data.local.TodoDao
import com.notitia.app.data.local.TodoItemEntity
import com.notitia.app.data.local.WatchedGroupDao
import com.notitia.app.data.local.WatchedGroupEntity
import com.notitia.app.data.preferences.UserPreferences
import com.notitia.app.domain.classifier.DueDateParser
import com.notitia.app.domain.classifier.MessageClassifierEngine
import com.notitia.app.domain.reminder.DeadlineReminderScheduler
import com.notitia.app.domain.timetable.AcademicCalendar
import com.notitia.app.domain.timetable.BringItemParser
import com.notitia.app.domain.timetable.ElectiveCatalog
import com.notitia.app.domain.timetable.HallEventParser
import com.notitia.app.domain.timetable.HolidayOverrideEngine
import com.notitia.app.domain.timetable.ParsedBringItems
import com.notitia.app.domain.timetable.RollNumberMatcher
import com.notitia.app.domain.timetable.RoomExtractor
import com.notitia.app.domain.timetable.SemesterFilter
import com.notitia.app.domain.timetable.SubjectMatcher
import com.notitia.app.domain.timetable.TeacherAlertParser
import com.notitia.app.domain.timetable.TestExamParser
import com.notitia.app.domain.timetable.TimetableCancellationEngine
import com.notitia.app.domain.timetable.TimetableReplacementEngine
import kotlinx.coroutines.flow.first
import java.security.MessageDigest
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

sealed class IngestOutcome {
    data object IgnoredDisabledGroup : IngestOutcome()
    data object IgnoredOtherElective : IngestOutcome()
    data object IgnoredOtherRoll : IngestOutcome()
    data object IgnoredUnimportant : IngestOutcome()
    data object Duplicate : IngestOutcome()
    data class Stored(val message: MessageEntity, val mergedIntoExistingTodo: Boolean = false) : IngestOutcome()
}

class MessageIngestionCoordinator(
    private val watchedGroupDao: WatchedGroupDao,
    private val messageDao: MessageDao,
    private val todoDao: TodoDao,
    private val timetableDao: TimetableDao,
    private val cancellationDao: ClassCancellationDao,
    private val holidayOverrideDao: HolidayOverrideDao,
    private val dateSlotOverrideDao: DateSlotOverrideDao,
    private val userPreferences: UserPreferences,
    private val classifier: MessageClassifierEngine,
    private val cancellationEngine: TimetableCancellationEngine,
    private val replacementEngine: TimetableReplacementEngine,
    private val holidayOverrideEngine: HolidayOverrideEngine,
    private val reminderScheduler: DeadlineReminderScheduler,
    private val bringReminderDao: BringReminderDao? = null,
    private val onTodayCancellationAlert: ((MessageEntity, List<ClassCancellationEntity>, Boolean) -> Unit)? = null,
    private val onTodayScheduleChangeAlert: ((MessageEntity, List<DateSlotOverrideEntity>, List<ClassCancellationEntity>, Boolean, Map<Int, String>) -> Unit)? = null,
    private val onTodayTeacherAlert: ((TodoItemEntity, Boolean) -> Unit)? = null
) {
    suspend fun recordSeenGroup(
        groupName: String,
        timestamp: Long = System.currentTimeMillis(),
        forceCreate: Boolean = false
    ): WatchedGroupEntity? {
        val cleanName = groupName.trim()
        if (cleanName.isEmpty()) return null
        val existing = watchedGroupDao.getByName(cleanName)
            ?: watchedGroupDao.getAllSnapshot().firstOrNull { it.groupName.equals(cleanName, ignoreCase = true) }
        if (existing != null) {
            watchedGroupDao.updateLastSeen(existing.groupName, timestamp)
            return existing.copy(lastSeenAt = timestamp)
        }
        if (!forceCreate &&
            (!GroupImportanceDetector.groupNameContainsSubject(cleanName) ||
                SemesterFilter.isOldSemesterOnly(cleanName, cleanName))
        ) {
            return null
        }
        val created = WatchedGroupEntity(
            groupName = cleanName,
            isEnabled = false,
            mappedSubjectCode = null,
            lastSeenAt = timestamp
        )
        watchedGroupDao.insertIgnore(created)
        return created
    }

    private val pendingMentionByGroup = ConcurrentHashMap<String, Long>()
    private val recentStaggeredFragments = ConcurrentHashMap<String, ArrayDeque<BufferedFragment>>()

    private data class BufferedFragment(
        val text: String,
        val timestamp: Long
    )

    suspend fun ingestMessage(
        groupName: String,
        sender: String,
        text: String,
        timestamp: Long,
        forceEnableGroup: Boolean = false,
        explicitlyMentionedYou: Boolean = false
    ): IngestOutcome {
        val cleanGroup = groupName.trim()
        val rawText = text.trim()
        if (cleanGroup.isEmpty() || rawText.isEmpty()) {
            return IngestOutcome.Duplicate
        }

        val group = recordSeenGroup(cleanGroup, timestamp, forceCreate = forceEnableGroup)
            ?: return IngestOutcome.IgnoredDisabledGroup
        val isEnabled = if (forceEnableGroup) {
            if (!group.isEnabled) watchedGroupDao.setEnabled(group.groupName, true)
            true
        } else {
            group.isEnabled
        }

        if (!isEnabled) {
            return IngestOutcome.IgnoredDisabledGroup
        }

        val activeBatch = userPreferences.selectedBatch.first().id
        val mentionKey = "$activeBatch|${group.groupName.lowercase()}"

        // Standalone WhatsApp "📢 Mentioned you" banner: remember for the following message in this group
        if (isMentionedYouMarker(rawText)) {
            pendingMentionByGroup[mentionKey] = timestamp
            return IngestOutcome.IgnoredUnimportant
        }

        val (hadInlineMention, cleanText) = stripMentionedYouPrefix(rawText)
        if (cleanText.isEmpty()) {
            pendingMentionByGroup[mentionKey] = timestamp
            return IngestOutcome.IgnoredUnimportant
        }

        val pendingMentionTs = pendingMentionByGroup[mentionKey]
        val hasRecentPendingMention = pendingMentionTs != null &&
            timestamp >= pendingMentionTs - 10_000L &&
            (timestamp - pendingMentionTs) <= MENTION_MARKER_TTL_MILLIS
        val whatsappMentionedYou = explicitlyMentionedYou || hadInlineMention || hasRecentPendingMention
        if (hasRecentPendingMention) {
            pendingMentionByGroup.remove(mentionKey)
        }

        val userRollNumber = userPreferences.userRollNumber.first()
        val userRollCode = userPreferences.userRollCode.first()
        val userName = userPreferences.userName.first()
        val selectedElective = ElectiveCatalog.findById(userPreferences.selectedElectiveId.first())
        val bringEnabled = userPreferences.morningBringReminderEnabled.first()
        val dedupHash = sha256("$activeBatch|${group.groupName}|$sender|$cleanText|$timestamp")

        val rollEval = RollNumberMatcher.evaluate(cleanText, activeBatch, userRollNumber, userRollCode)
        val matchesNameOrTag = RollNumberMatcher.matchesUserNameOrMention(cleanText, userName)
        val targetsSpecificPeople = looksTargetedAtSpecificPeople(cleanText, rollEval.hasRollTargeting)
        val mentionedAndTargeted = whatsappMentionedYou && (targetsSpecificPeople || isNameMentionDirective(cleanText))
        if (rollEval.isAttendanceChatter) {
            return IngestOutcome.IgnoredUnimportant
        }
        val hasGlobalFreeClause = Regex(
            """\b(?:[1-9](?:st|nd|rd|th)?\s*(?:hr|hrs|hour|hours|period|periods)\s+(?:is|are|will\s+be)\s+(?:free|cancel(?:l)?ed)|(?:os|daa|coa|ai|prob(?:ability)?|cir)\b[^,;.]{0,25}\b(?:is|are)\s+(?:free|cancel(?:l)?ed))\b""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(cleanText) &&
            Regex("""(?:\bbut\b|[,;])""", RegexOption.IGNORE_CASE).containsMatchIn(cleanText) &&
            cleanText.split(Regex("""(?:\s*,\s*but\s+|\s+but\s+|[,;\n])""", RegexOption.IGNORE_CASE)).any { clause ->
                val c = clause.trim()
                c.isNotBlank() &&
                    !RollNumberMatcher.evaluate(c, activeBatch, userRollNumber, userRollCode).hasRollTargeting &&
                    Regex("""\b(?:free|cancel(?:l)?ed|off|holiday)\b""", RegexOption.IGNORE_CASE).containsMatchIn(c)
            }
        if ((rollEval.hasRollTargeting || rollEval.hasBatchTargeting) &&
            !rollEval.matchesUser &&
            !matchesNameOrTag &&
            !mentionedAndTargeted &&
            !hasGlobalFreeClause
        ) {
            return IngestOutcome.IgnoredOtherRoll
        }
        if (SemesterFilter.isOldSemesterOnly(cleanText, group.groupName, group.mappedSubjectCode, selectedElective)) {
            return IngestOutcome.IgnoredUnimportant
        }

        val isImportantToUser = (rollEval.hasRollTargeting && rollEval.matchesUser) || matchesNameOrTag || mentionedAndTargeted
        var sideEffectText = cleanText
        var classification = classifier.classify(cleanText, timestamp)
        var answeredQuestionId: Long? = null

        if (classification.category == MessageCategory.OTHER) {
            val qa = tryCorrelateQuestionAnswer(activeBatch, group.groupName, cleanText, timestamp)
            if (qa != null) {
                classification = qa.classification
                sideEffectText = qa.synthesizedText
                answeredQuestionId = qa.answeredQuestion.id
            } else if ((matchesNameOrTag || mentionedAndTargeted) && isNameMentionDirective(cleanText)) {
                classification = classification.copy(category = MessageCategory.TEACHER_ALERT)
            }
        }

        val parsedBring = if (bringEnabled && classification.category != MessageCategory.QUESTION) {
            BringItemParser.parse(
                text = sideEffectText,
                groupName = group.groupName,
                mappedSubjectCode = group.mappedSubjectCode,
                selectedElective = selectedElective,
                referenceTimestampMillis = timestamp
            )
        } else {
            null
        }
        val effectiveCategory = when {
            classification.category == MessageCategory.OTHER && parsedBring != null -> MessageCategory.BRING_ITEM
            classification.category == MessageCategory.OTHER -> {
                val enriched = tryEnrichRecentUnclassifiedMessage(
                    batchId = activeBatch,
                    group = group,
                    sender = sender,
                    cleanText = cleanText,
                    timestamp = timestamp,
                    selectedElective = selectedElective
                )
                if (!enriched) {
                    recordStaggeredFragment(activeBatch, group.groupName, sender, cleanText, timestamp)
                }
                return IngestOutcome.IgnoredUnimportant
            }
            else -> classification.category
        }

        val subjectAnalysis = SubjectMatcher.analyze(
            text = sideEffectText,
            mappedSubjectCode = group.mappedSubjectCode,
            selectedElective = selectedElective
        )
        if (subjectAnalysis.isOnlyUnselectedElective) {
            return IngestOutcome.IgnoredOtherElective
        }
        val detectedSubjects = subjectAnalysis.subjectCodes.toMutableList()
        val testExamParsed = if (effectiveCategory == MessageCategory.TEST_EXAM) {
            TestExamParser.parse(
                text = sideEffectText,
                groupName = group.groupName,
                mappedSubjectCode = group.mappedSubjectCode,
                selectedElective = selectedElective,
                activeBatchId = activeBatch,
                referenceTimestampMillis = timestamp
            )
        } else {
            null
        }
        var finalDueText = testExamParsed?.dueDateText ?: classification.dueDateText
        var finalDueMillis = testExamParsed?.dueAtMillis ?: classification.dueAtMillis

        // Backward enrichment: if this new message is missing a subject or due date, check
        // short context fragments sent by the same sender in quick succession just before it.
        if (detectedSubjects.isEmpty() || finalDueText.isNullOrBlank()) {
            val buffered = getRecentStaggeredFragments(activeBatch, group.groupName, sender, timestamp)
            for (frag in buffered) {
                if (detectedSubjects.isEmpty()) {
                    val fragSubj = SubjectMatcher.analyze(
                        text = frag.text,
                        mappedSubjectCode = null,
                        selectedElective = selectedElective
                    )
                    if (!fragSubj.isOnlyUnselectedElective && fragSubj.subjectCodes.isNotEmpty()) {
                        detectedSubjects.addAll(fragSubj.subjectCodes)
                    }
                }
                if (finalDueText.isNullOrBlank()) {
                    val fragDue = DueDateParser.parse(frag.text, frag.timestamp)
                    if (fragDue != null) {
                        finalDueText = fragDue.displayText
                        finalDueMillis = fragDue.dueAtMillis
                    }
                }
                if (detectedSubjects.isNotEmpty() && !finalDueText.isNullOrBlank()) break
            }
        }

        val messageToInsert = MessageEntity(
            groupName = group.groupName,
            sender = sender.ifBlank { group.groupName },
            text = cleanText,
            timestamp = timestamp,
            category = effectiveCategory,
            detectedSubjectCode = detectedSubjects.firstOrNull(),
            extractedDueDateText = finalDueText,
            dedupHash = dedupHash,
            batchId = activeBatch
        )

        val insertedId = messageDao.insertIgnore(messageToInsert)
        if (insertedId == -1L) {
            return IngestOutcome.Duplicate
        }

        if (answeredQuestionId != null) {
            todoDao.deleteBySourceMessageId(answeredQuestionId)
        }

        val savedMessage = messageToInsert.copy(id = insertedId)
        val effectMessage = if (sideEffectText == cleanText) savedMessage else savedMessage.copy(text = sideEffectText)
        val merged = applySideEffectsForCategory(
            message = effectMessage,
            mappedSubjectCode = group.mappedSubjectCode,
            dueDateText = finalDueText,
            dueAtMillis = finalDueMillis,
            isReminder = classification.isReminder,
            userRollNumber = userRollNumber,
            parsedBring = parsedBring,
            customTestTitle = testExamParsed?.calendarTitle,
            isImportantToUser = isImportantToUser,
            userRollCode = userRollCode,
            userName = userName,
            forceMentionedYou = mentionedAndTargeted
        )

        return IngestOutcome.Stored(savedMessage, mergedIntoExistingTodo = merged)
    }

    suspend fun reclassifyMessage(messageId: Long, newCategory: MessageCategory) {
        val existing = messageDao.getById(messageId) ?: return
        if (existing.category == newCategory) return

        val oldTodo = todoDao.getBySourceMessageId(messageId)
        if (oldTodo != null) {
            reminderScheduler.cancelReminder(oldTodo.id)
            todoDao.deleteBySourceMessageId(messageId)
        }
        cancellationDao.deleteBySourceMessageId(messageId)
        holidayOverrideDao.deleteBySourceMessageId(messageId)
        dateSlotOverrideDao.deleteBySourceMessageId(messageId)

        messageDao.updateCategory(messageId, newCategory)
        val updated = existing.copy(category = newCategory)
        val group = watchedGroupDao.getByName(updated.groupName)
        val selectedElective = ElectiveCatalog.findById(userPreferences.selectedElectiveId.first())
        val parsedDue = if (newCategory == MessageCategory.ASSIGNMENT) {
            DueDateParser.parse(updated.text, updated.timestamp)
        } else {
            null
        }
        val testExamParsed = if (newCategory == MessageCategory.TEST_EXAM) {
            TestExamParser.parse(
                text = updated.text,
                groupName = updated.groupName,
                mappedSubjectCode = group?.mappedSubjectCode,
                selectedElective = selectedElective,
                activeBatchId = updated.batchId,
                referenceTimestampMillis = updated.timestamp
            )
        } else {
            null
        }

        val userRollNumber = userPreferences.userRollNumber.first()
        val parsedBring = if (newCategory != MessageCategory.QUESTION && userPreferences.morningBringReminderEnabled.first()) {
            BringItemParser.parse(
                text = updated.text,
                groupName = updated.groupName,
                mappedSubjectCode = group?.mappedSubjectCode,
                selectedElective = selectedElective,
                referenceTimestampMillis = updated.timestamp
            )
        } else {
            null
        }

        applySideEffectsForCategory(
            message = updated,
            mappedSubjectCode = group?.mappedSubjectCode,
            dueDateText = testExamParsed?.dueDateText ?: parsedDue?.displayText,
            dueAtMillis = testExamParsed?.dueAtMillis ?: parsedDue?.dueAtMillis,
            isReminder = false,
            userRollNumber = userRollNumber,
            parsedBring = parsedBring,
            customTestTitle = testExamParsed?.calendarTitle
        )
    }

    suspend fun setTodoDone(todoId: Long, isDone: Boolean) {
        todoDao.setDone(todoId, isDone, if (isDone) System.currentTimeMillis() else null)
        if (isDone) {
            reminderScheduler.cancelReminder(todoId)
        } else {
            val todo = todoDao.getById(todoId)
            if (todo != null) {
                reminderScheduler.scheduleForTodo(todo)
            }
        }
    }

    suspend fun updateTodoDueMillis(todoId: Long, dueAtMillis: Long?, dueDateText: String?) {
        val todo = todoDao.getById(todoId) ?: return
        val updated = todo.copy(
            dueAtMillis = dueAtMillis,
            dueDateText = dueDateText,
            reminderNotified = false,
            emergencyNotified = false
        )
        todoDao.update(updated)
        reminderScheduler.scheduleForTodo(updated)
    }

    private suspend fun tryCorrelateQuestionAnswer(
        batchId: String,
        groupName: String,
        text: String,
        timestamp: Long
    ): CorrelatedQaResult? {
        val sinceMillis = timestamp - (6L * 60L * 60L * 1000L)
        val recent = messageDao.getRecentInGroup(batchId, groupName, sinceMillis, limit = 12)
        return QuestionAnswerCorrelator.correlate(recent, text, timestamp, classifier)
    }

    private fun fragmentKey(batchId: String, groupName: String, sender: String): String =
        "$batchId|${groupName.trim().lowercase()}|${sender.trim().lowercase()}"

    private fun recordStaggeredFragment(
        batchId: String,
        groupName: String,
        sender: String,
        text: String,
        timestamp: Long
    ) {
        if (!isStaggeredContextFragment(text)) return
        val key = fragmentKey(batchId, groupName, sender)
        val deque = recentStaggeredFragments.computeIfAbsent(key) { ArrayDeque() }
        synchronized(deque) {
            val cutoff = timestamp - STAGGERED_ENRICH_WINDOW_MILLIS
            while (deque.isNotEmpty() && deque.first().timestamp < cutoff) {
                deque.removeFirst()
            }
            deque.addLast(BufferedFragment(text, timestamp))
            while (deque.size > MAX_BUFFERED_FRAGMENTS) {
                deque.removeFirst()
            }
        }
    }

    private fun getRecentStaggeredFragments(
        batchId: String,
        groupName: String,
        sender: String,
        nowMillis: Long
    ): List<BufferedFragment> {
        val key = fragmentKey(batchId, groupName, sender)
        val deque = recentStaggeredFragments[key] ?: return emptyList()
        val cutoff = nowMillis - STAGGERED_ENRICH_WINDOW_MILLIS
        return synchronized(deque) {
            while (deque.isNotEmpty() && deque.first().timestamp < cutoff) {
                deque.removeFirst()
            }
            deque.toList().asReversed()
        }
    }

    private suspend fun tryEnrichRecentUnclassifiedMessage(
        batchId: String,
        group: WatchedGroupEntity,
        sender: String,
        cleanText: String,
        timestamp: Long,
        selectedElective: com.notitia.app.domain.timetable.ElectiveOption?
    ): Boolean {
        if (!isStaggeredContextFragment(cleanText)) return false

        val subjectAnalysis = SubjectMatcher.analyze(
            text = cleanText,
            mappedSubjectCode = null,
            selectedElective = selectedElective
        )
        val newSubject = if (!subjectAnalysis.isOnlyUnselectedElective) {
            subjectAnalysis.subjectCodes.firstOrNull()
        } else {
            null
        }
        val parsedDue = DueDateParser.parse(cleanText, timestamp)
        if (newSubject == null && parsedDue == null) return false

        val sinceMillis = timestamp - STAGGERED_ENRICH_WINDOW_MILLIS
        val recent = messageDao.getRecentInGroup(batchId, group.groupName, sinceMillis, limit = 12)
        if (recent.isEmpty()) return false

        val enrichableCategories = setOf(
            MessageCategory.ASSIGNMENT,
            MessageCategory.TEST_EXAM,
            MessageCategory.MISSED_TEST,
            MessageCategory.CLASS_CANCELLED,
            MessageCategory.CLASS_REPLACED,
            MessageCategory.TEACHER_ALERT,
            MessageCategory.BRING_ITEM
        )
        val senderNorm = sender.trim().lowercase()
        val candidates = recent
            .filter { it.category in enrichableCategories }
            .filter { msg ->
                val needsSubject = newSubject != null && msg.detectedSubjectCode.isNullOrBlank()
                val needsDue = parsedDue != null && msg.extractedDueDateText.isNullOrBlank()
                needsSubject || needsDue
            }

        // Prefer the same sender within 4 minutes; fall back to same group within 2 minutes.
        val target = candidates.firstOrNull {
            it.sender.trim().lowercase() == senderNorm &&
                timestamp >= it.timestamp - 5_000L &&
                (timestamp - it.timestamp) <= STAGGERED_ENRICH_WINDOW_MILLIS
        } ?: candidates.firstOrNull {
            timestamp >= it.timestamp - 5_000L &&
                (timestamp - it.timestamp) <= STAGGERED_GROUP_FALLBACK_MILLIS
        } ?: return false

        var didEnrich = false
        val attachSubject = if (newSubject != null && target.detectedSubjectCode.isNullOrBlank()) newSubject else null
        val attachDue = if (parsedDue != null && target.extractedDueDateText.isNullOrBlank()) parsedDue else null

        if (attachSubject != null) {
            messageDao.updateDetectedSubject(target.id, attachSubject)
            didEnrich = true
        }
        if (attachDue != null) {
            messageDao.updateExtractedDueDate(target.id, attachDue.displayText)
            didEnrich = true
        }

        if (didEnrich) {
            val linkedTodo = todoDao.getBySourceMessageId(target.id)
            if (linkedTodo != null && attachDue != null && linkedTodo.dueAtMillis == null) {
                val updatedTodo = linkedTodo.copy(
                    dueDateText = attachDue.displayText,
                    dueAtMillis = attachDue.dueAtMillis,
                    reminderNotified = false,
                    emergencyNotified = false
                )
                todoDao.update(updatedTodo)
                reminderScheduler.scheduleForTodo(updatedTodo)
            }
            if (attachSubject != null && target.category == MessageCategory.CLASS_CANCELLED) {
                val existingCancels = cancellationDao.getActiveForDate(
                    java.time.Instant.ofEpochMilli(target.timestamp).atZone(ZoneId.systemDefault()).toLocalDate().toString()
                ).filter { it.sourceMessageId == target.id }
                if (existingCancels.isEmpty()) {
                    val userRollNumber = userPreferences.userRollNumber.first()
                    val enrichedMsg = target.copy(
                        detectedSubjectCode = attachSubject,
                        text = "${target.text} ($attachSubject)"
                    )
                    handleCancelledSideEffects(enrichedMsg, group.mappedSubjectCode, userRollNumber, linkedTodo?.isImportantToUser == true)
                }
            }
        }
        return didEnrich
    }

    private fun isNameMentionDirective(text: String): Boolean {
        return Regex(
            """\b(?:meet|come|report|submit|upload|collect|bring|attend|check|complete|reply|call|cabin|office|urgent|asap|[ASN]-?\d{3}|\d{1,2}[:.]\d{2})\b""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(text)
    }

    suspend fun acceptMissedTest(messageId: Long) {
        reclassifyMessage(messageId, MessageCategory.TEST_EXAM)
    }

    suspend fun dismissMissedTest(messageId: Long) {
        revertMessageSideEffects(messageId)
        messageDao.deleteById(messageId)
    }

    private suspend fun applySideEffectsForCategory(
        message: MessageEntity,
        mappedSubjectCode: String?,
        dueDateText: String?,
        dueAtMillis: Long?,
        isReminder: Boolean,
        userRollNumber: Int?,
        parsedBring: ParsedBringItems?,
        customTestTitle: String? = null,
        isImportantToUser: Boolean = false,
        userRollCode: String? = null,
        userName: String? = null,
        forceMentionedYou: Boolean = false
    ): Boolean {
        val batchId = message.batchId
        if (parsedBring != null && message.category != MessageCategory.QUESTION) {
            handleBringItemSideEffects(message, parsedBring)
        }
        val result = when (message.category) {
            MessageCategory.ASSIGNMENT -> handleAssignmentSideEffects(
                message = message,
                dueDateText = dueDateText,
                dueAtMillis = dueAtMillis,
                isReminder = isReminder,
                isImportantToUser = isImportantToUser
            )
            MessageCategory.TEST_EXAM -> {
                handleTestExamSideEffects(message, customTestTitle, dueDateText, dueAtMillis, isImportantToUser)
                false
            }
            MessageCategory.MISSED_TEST -> false
            MessageCategory.QUESTION -> {
                todoDao.insert(
                    TodoItemEntity(
                        sourceMessageId = message.id,
                        groupName = message.groupName,
                        category = MessageCategory.QUESTION,
                        title = buildTodoTitle(message),
                        createdAt = message.timestamp,
                        batchId = batchId
                    )
                )
                false
            }
            MessageCategory.TEACHER_ALERT -> {
                val hallForAlert = HallEventParser.parseHallSession(
                    text = message.text,
                    selectedElective = ElectiveCatalog.findById(userPreferences.selectedElectiveId.first()),
                    activeBatchId = batchId,
                    userRollNumber = userRollNumber,
                    referenceTime = java.time.Instant.ofEpochMilli(message.timestamp).atZone(ZoneId.systemDefault()).toLocalTime()
                )?.takeIf { !it.isVenueChange }
                val meetMessage = if (hallForAlert != null) {
                    val afterClause = hallForAlert.otherClauses.firstOrNull {
                        Regex("""\b(?:meet|see|visit)\s+""", RegexOption.IGNORE_CASE).containsMatchIn(it)
                    }
                    if (afterClause != null && afterClause.contains("after", ignoreCase = true)) {
                        val endFmt = hallForAlert.endTime.format(java.time.format.DateTimeFormatter.ofPattern("h:mm a"))
                        message.copy(text = "$afterClause at $endFmt")
                    } else {
                        message
                    }
                } else {
                    message
                }
                handleTeacherAlertSideEffects(
                    message = meetMessage,
                    mappedSubjectCode = mappedSubjectCode,
                    userRollNumber = userRollNumber,
                    userRollCode = userRollCode,
                    userName = userName,
                    forceMentionedYou = forceMentionedYou
                )
                false
            }
            MessageCategory.BRING_ITEM -> false
            MessageCategory.CLASS_CANCELLED -> {
                handleCancelledSideEffects(message, mappedSubjectCode, userRollNumber, isImportantToUser)
                false
            }
            MessageCategory.CLASS_REPLACED -> {
                handleReplacedSideEffects(message, mappedSubjectCode)
                false
            }
            MessageCategory.HOLIDAY -> {
                holidayOverrideEngine.processHolidayMessage(message, batchId = batchId)
                false
            }
            MessageCategory.NO_HOLIDAY -> {
                holidayOverrideEngine.processNoHolidayMessage(message, batchId = batchId)
                if (cancellationEngine.extractCancellationCutoffTime(message.text) != null ||
                    cancellationEngine.extractCancellationBeforeCutoffTime(message.text) != null
                ) {
                    handleCancelledSideEffects(message, mappedSubjectCode, userRollNumber, isImportantToUser)
                }
                false
            }
            MessageCategory.OTHER -> false
        }
        applyCompoundSecondaryEffects(
            message = message,
            mappedSubjectCode = mappedSubjectCode,
            userRollNumber = userRollNumber,
            userRollCode = userRollCode,
            userName = userName,
            isImportantToUser = isImportantToUser
        )
        return result
    }

    private suspend fun applyCompoundSecondaryEffects(
        message: MessageEntity,
        mappedSubjectCode: String?,
        userRollNumber: Int?,
        userRollCode: String?,
        userName: String?,
        isImportantToUser: Boolean
    ) {
        val batchId = message.batchId
        val selectedElective = ElectiveCatalog.findById(userPreferences.selectedElectiveId.first())
        val msgZdt = java.time.Instant.ofEpochMilli(message.timestamp).atZone(ZoneId.systemDefault())
        val msgTime = msgZdt.toLocalTime()
        val msgDate = msgZdt.toLocalDate()
        val allOverrides = holidayOverrideDao.getAllSnapshot().filter { it.batchId == batchId }
        val overrideForDate = allOverrides.firstOrNull { it.dateIso == msgDate.toString() && !it.isHoliday }

        val hallSession = HallEventParser.parseHallSession(
            text = message.text,
            selectedElective = selectedElective,
            activeBatchId = batchId,
            userRollNumber = userRollNumber,
            referenceTime = msgTime
        )

        // 1) If primary was TEACHER_ALERT but message also has a hall takeover ("come to acharya hall at 2:10, meet deepthi miss afterwards roll no 10-20")
        if (hallSession != null && !hallSession.isVenueChange) {
            if (message.category != MessageCategory.CLASS_CANCELLED) {
                cancellationEngine.processCancellationMessage(
                    message = message,
                    mappedGroupSubjectCode = mappedSubjectCode,
                    selectedElective = selectedElective,
                    templateDayKeyOverride = overrideForDate?.timetableTemplateDayKey,
                    holidayOverrides = allOverrides,
                    batchId = batchId,
                    userRollNumber = userRollNumber
                )
            }
            // Process any secondary clause that cancels a faculty class ("deepthi miss's class is cancelled")
            // or asks a roll subset to meet a faculty member afterwards.
            for (other in hallSession.otherClauses) {
                val otherLower = other.lowercase()
                val isCancelClause = Regex("""\b(?:cancel(?:l)?ed|free|on\s+leave|absent|sick)\b""").containsMatchIn(otherLower)
                val isMeetAfterClause = Regex("""\b(?:meet|see|visit)\s+""").containsMatchIn(otherLower)
                if (isCancelClause && !isMeetAfterClause) {
                    cancellationEngine.processCancellationMessage(
                        message = message.copy(text = other),
                        mappedGroupSubjectCode = mappedSubjectCode,
                        selectedElective = selectedElective,
                        templateDayKeyOverride = overrideForDate?.timetableTemplateDayKey,
                        holidayOverrides = allOverrides,
                        batchId = batchId,
                        userRollNumber = userRollNumber
                    )
                } else if (isMeetAfterClause && message.category != MessageCategory.TEACHER_ALERT) {
                    val rollEval = RollNumberMatcher.evaluate(other, batchId, userRollNumber, userRollCode)
                    val matchesTarget = rollEval.matchesUser || RollNumberMatcher.matchesUserNameOrMention(other, userName)
                    if (!rollEval.hasRollTargeting || matchesTarget) {
                        val afterTime = hallSession.endTime
                        val isAfterwards = otherLower.contains("after")
                        val formattedAfter = afterTime.format(java.time.format.DateTimeFormatter.ofPattern("h:mm a"))
                        val syntheticMeetText = if (isAfterwards && !Regex("""\d{1,2}[:.]\d{2}""").containsMatchIn(other)) {
                            "$other at $formattedAfter"
                        } else {
                            other
                        }
                        handleTeacherAlertSideEffects(
                            message = message.copy(text = syntheticMeetText),
                            mappedSubjectCode = mappedSubjectCode,
                            userRollNumber = userRollNumber,
                            userRollCode = userRollCode,
                            userName = userName
                        )
                    }
                }
            }
        }

        // 2) Compound "OS lab is free everyone do labsheet 3 by 5pm" (when primary = ASSIGNMENT, also run cancellation!)
        if (message.category == MessageCategory.ASSIGNMENT) {
            val hasFreeOrCancelClause = Regex(
                """\b(?:(?:lab|class(?:es)?|hour|hr|period|[a-z0-9]{2,12})\s+(?:is|are|will\s+be)\s+(?:free|cancel(?:l)?ed|off)|(?:free|cancel(?:l)?ed)\s+(?:after|today|tomorrow))\b""",
                RegexOption.IGNORE_CASE
            ).containsMatchIn(message.text)
            if (hasFreeOrCancelClause) {
                cancellationEngine.processCancellationMessage(
                    message = message,
                    mappedGroupSubjectCode = mappedSubjectCode,
                    selectedElective = selectedElective,
                    templateDayKeyOverride = overrideForDate?.timetableTemplateDayKey,
                    holidayOverrides = allOverrides,
                    batchId = batchId,
                    userRollNumber = userRollNumber
                )
            }
        }

        // 3) Compound "CLASS_CANCELLED" that ALSO has a specific assignment ("labsheet 3 by 5pm")
        //    (Strictly ignores bare "do homework" like "AI miss is on leave, do homework"!)
        if (message.category == MessageCategory.CLASS_CANCELLED) {
            // If a compound message had a global free clause AND a roll-scoped hall clause that didn't match this user
            // (e.g. "6th hour is free, but roll no 30-50 go to Amba Hall" for roll 10), still cancel the global free clause!
            if (hallSession == null && RoomExtractor.extractHallName(message.text) != null) {
                val nonHallFreeClauses = message.text
                    .split(Regex("""(?:\s*,\s*but\s+|\s+but\s+|[,;\n])""", RegexOption.IGNORE_CASE))
                    .map { it.trim() }
                    .filter { c ->
                        c.isNotBlank() &&
                            RoomExtractor.extractHallName(c) == null &&
                            !RollNumberMatcher.evaluate(c, batchId, userRollNumber, userRollCode).hasRollTargeting &&
                            Regex("""\b(?:free|cancel(?:l)?ed|off)\b""", RegexOption.IGNORE_CASE).containsMatchIn(c)
                    }
                for (freeClause in nonHallFreeClauses) {
                    cancellationEngine.processCancellationMessage(
                        message = message.copy(text = freeClause),
                        mappedGroupSubjectCode = mappedSubjectCode,
                        selectedElective = selectedElective,
                        templateDayKeyOverride = overrideForDate?.timetableTemplateDayKey,
                        holidayOverrides = allOverrides,
                        batchId = batchId,
                        userRollNumber = userRollNumber
                    )
                }
            }

            val specificAssignMatch = Regex(
                """\b(?:(?:do|complete|finish|submit|upload)\s+)?((?:labsheet|lab\s*sheet|assignment|lab\s*report|homework|hw)\s*(?:#|no\.?)?\s*\d+[^,.;\n]*)""",
                RegexOption.IGNORE_CASE
            ).find(message.text)
            if (specificAssignMatch != null && !com.notitia.app.domain.classifier.RuleBasedMessageClassifier.isOnlyBareHomework(message.text)) {
                val assignPhrase = specificAssignMatch.groupValues[1].trim()
                val parsedDue = DueDateParser.parse(assignPhrase, message.timestamp)
                    ?: DueDateParser.parse(message.text, message.timestamp)
                handleAssignmentSideEffects(
                    message = message.copy(text = assignPhrase),
                    dueDateText = parsedDue?.displayText,
                    dueAtMillis = parsedDue?.dueAtMillis,
                    isReminder = false,
                    isImportantToUser = isImportantToUser
                )
            }
        }
    }

    private suspend fun handleAssignmentSideEffects(
        message: MessageEntity,
        dueDateText: String?,
        dueAtMillis: Long?,
        isReminder: Boolean,
        isImportantToUser: Boolean = false
    ): Boolean {
        val batchId = message.batchId
        val existingAssignments = todoDao.getAllAssignmentsSnapshot().filter { it.batchId == batchId }
        val match = AssignmentMerger.findMatch(
            incomingText = message.text,
            incomingGroup = message.groupName,
            incomingSubject = message.detectedSubjectCode,
            isReminder = isReminder,
            existingAssignments = existingAssignments
        )
        if (match != null) {
            val merged = AssignmentMerger.merge(
                existing = match,
                incomingText = message.text,
                incomingDueDateText = dueDateText,
                incomingDueAtMillis = dueAtMillis
            ).let { if (isImportantToUser) it.copy(isImportantToUser = true) else it }
            todoDao.update(merged)
            reminderScheduler.scheduleForTodo(merged)
            return true
        }

        val todo = TodoItemEntity(
            sourceMessageId = message.id,
            groupName = message.groupName,
            category = MessageCategory.ASSIGNMENT,
            title = buildTodoTitle(message),
            dueDateText = dueDateText,
            dueAtMillis = dueAtMillis,
            notes = null,
            reminderNotified = false,
            isDone = false,
            createdAt = message.timestamp,
            batchId = batchId,
            isImportantToUser = isImportantToUser
        )
        val todoId = todoDao.insert(todo)
        reminderScheduler.scheduleForTodo(todo.copy(id = todoId))
        return false
    }

    private suspend fun handleTestExamSideEffects(
        message: MessageEntity,
        customTitle: String?,
        dueDateText: String?,
        dueAtMillis: Long?,
        isImportantToUser: Boolean = false
    ) {
        val title = customTitle?.takeIf { it.isNotBlank() } ?: buildTodoTitle(message)
        val todo = TodoItemEntity(
            sourceMessageId = message.id,
            groupName = message.groupName,
            category = MessageCategory.TEST_EXAM,
            title = title,
            dueDateText = dueDateText,
            dueAtMillis = dueAtMillis,
            notes = message.text,
            reminderNotified = false,
            isDone = false,
            createdAt = message.timestamp,
            batchId = message.batchId,
            isImportantToUser = isImportantToUser
        )
        val todoId = todoDao.insert(todo)
        if (dueAtMillis != null) {
            reminderScheduler.scheduleForTodo(todo.copy(id = todoId))
        }
    }

    private suspend fun handleTeacherAlertSideEffects(
        message: MessageEntity,
        mappedSubjectCode: String?,
        userRollNumber: Int?,
        userRollCode: String? = null,
        userName: String? = null,
        forceMentionedYou: Boolean = false
    ) {
        val selectedElective = ElectiveCatalog.findById(userPreferences.selectedElectiveId.first())
        val parsed = TeacherAlertParser.parse(
            text = message.text,
            groupName = message.groupName,
            sender = message.sender,
            mappedSubjectCode = mappedSubjectCode,
            selectedElective = selectedElective,
            referenceTimestampMillis = message.timestamp,
            activeBatchId = message.batchId,
            userRollNumber = userRollNumber,
            userRollCode = userRollCode,
            userName = userName,
            forceMentionedYou = forceMentionedYou
        ) ?: return

        val now = System.currentTimeMillis()
        if (parsed.expiresAtMillis <= now) return

        val todo = TodoItemEntity(
            sourceMessageId = message.id,
            groupName = message.groupName,
            category = MessageCategory.TEACHER_ALERT,
            title = parsed.title,
            dueDateText = parsed.meetingTime?.let {
                "Until ${it.plusHours(1).format(java.time.format.DateTimeFormatter.ofPattern("h:mm a"))}"
            },
            dueAtMillis = parsed.expiresAtMillis,
            expiresAtMillis = parsed.expiresAtMillis,
            notes = message.text,
            isDone = false,
            createdAt = message.timestamp,
            batchId = message.batchId,
            isImportantToUser = true
        )
        val insertedId = todoDao.insert(todo)
        val saved = todo.copy(id = insertedId)
        val soundInSilent = userPreferences.timetableSoundInSilentEnabled.first()
        onTodayTeacherAlert?.invoke(saved, soundInSilent)
    }

    private suspend fun handleBringItemSideEffects(
        message: MessageEntity,
        parsedBring: ParsedBringItems
    ) {
        val dao = bringReminderDao ?: return
        val dateIso = parsedBring.targetDate.toString()
        val existing = dao.getForBatchAndDate(message.batchId, dateIso)
        parsedBring.items.forEach { itemName ->
            val duplicate = existing.any {
                it.itemText.equals(itemName, ignoreCase = true) &&
                    it.subjectName.orEmpty().equals(parsedBring.subjectName.orEmpty(), ignoreCase = true)
            }
            if (!duplicate) {
                dao.insert(
                    BringReminderEntity(
                        dateIso = dateIso,
                        itemText = itemName,
                        subjectName = parsedBring.subjectName,
                        sourceMessageId = message.id,
                        batchId = message.batchId,
                        isNotified = false,
                        createdAt = message.timestamp
                    )
                )
            }
        }
        reminderScheduler.scheduleMorningBringReminder(message.batchId, dateIso)
    }

    private suspend fun handleCancelledSideEffects(
        message: MessageEntity,
        mappedSubjectCode: String?,
        userRollNumber: Int?,
        isImportantToUser: Boolean = false
    ) {
        val batchId = message.batchId
        todoDao.insert(
            TodoItemEntity(
                sourceMessageId = message.id,
                groupName = message.groupName,
                category = MessageCategory.CLASS_CANCELLED,
                title = buildTodoTitle(message),
                isDone = false,
                createdAt = message.timestamp,
                batchId = batchId,
                isImportantToUser = isImportantToUser
            )
        )
        val selectedElective = ElectiveCatalog.findById(userPreferences.selectedElectiveId.first())
        val targetDate = cancellationEngine.resolveTargetDate(message.text, message.timestamp)
        val allOverrides = holidayOverrideDao.getAllSnapshot().filter { it.batchId == batchId }
        val overrideForDate = allOverrides.firstOrNull { it.dateIso == targetDate.toString() && !it.isHoliday }
        val plan = cancellationEngine.processCancellationMessage(
            message = message,
            mappedGroupSubjectCode = mappedSubjectCode,
            selectedElective = selectedElective,
            templateDayKeyOverride = overrideForDate?.timetableTemplateDayKey,
            holidayOverrides = allOverrides,
            batchId = batchId,
            userRollNumber = userRollNumber
        )

        val today = LocalDate.now(ZoneId.systemDefault())
        val alertEnabled = userPreferences.classCancelledAlertEnabled.first()
        if (alertEnabled && plan.targetDate == today && plan.cancellations.isNotEmpty() && plan.dayKey != null) {
            val daySlots = timetableDao.getSlotsForDay(plan.dayKey).filter { it.batchId == batchId }
            val totalScheduledPeriods = daySlots
                .filter { slot ->
                    !slot.isBreak && slot.subjectCode != "SELF_LEARNING" && (
                        slot.subjectCode != "FREE_ELECTIVE" ||
                            selectedElective == null ||
                            selectedElective.hasSlot(plan.dayKey, slot.startPeriod)
                        )
                }
                .sumOf { it.span.coerceAtLeast(1) }
            val activeCancelledCount = cancellationDao.getActiveForDate(plan.targetDate.toString())
                .filter { it.batchId == batchId }
                .mapNotNull { it.periodNumber }
                .distinct()
                .size
            val isHolidayToday = AcademicCalendar.getHoliday(
                date = today,
                overriddenDates = allOverrides.filter { !it.isHoliday }.map { it.dateIso }.toSet(),
                addedHolidays = allOverrides.filter { it.isHoliday }.associate { it.dateIso to (it.title ?: "Holiday") }
            ) != null

            if (!isHolidayToday && totalScheduledPeriods > 0 && activeCancelledCount < totalScheduledPeriods) {
                val soundInSilent = userPreferences.timetableSoundInSilentEnabled.first()
                onTodayCancellationAlert?.invoke(message, plan.cancellations, soundInSilent)
            }
        }
    }

    private suspend fun handleReplacedSideEffects(
        message: MessageEntity,
        mappedSubjectCode: String?
    ) {
        val batchId = message.batchId
        val selectedElective = ElectiveCatalog.findById(userPreferences.selectedElectiveId.first())
        val targetDate = cancellationEngine.resolveTargetDate(message.text, message.timestamp)
        val allOverrides = holidayOverrideDao.getAllSnapshot().filter { it.batchId == batchId }
        val overrideForDate = allOverrides.firstOrNull { it.dateIso == targetDate.toString() && !it.isHoliday }
        val batchDefaultRoom = com.notitia.app.data.preferences.CseBatch.fromId(batchId).defaultRoom
        val plan = replacementEngine.processReplacementMessage(
            message = message,
            mappedGroupSubjectCode = mappedSubjectCode,
            selectedElective = selectedElective,
            templateDayKeyOverride = overrideForDate?.timetableTemplateDayKey,
            holidayOverrides = allOverrides,
            batchId = batchId,
            defaultRoom = batchDefaultRoom
        )

        val today = LocalDate.now(ZoneId.systemDefault())
        val todayIso = today.toString()
        val alertEnabled = userPreferences.classCancelledAlertEnabled.first()
        if (alertEnabled && today in plan.affectedDates) {
            val todayOvrs = plan.overrides.filter { it.dateIso == todayIso }
            val todayCancels = plan.sourceCancellations.filter { it.dateIso == todayIso }
            if (todayOvrs.isNotEmpty() || todayCancels.isNotEmpty()) {
                val soundInSilent = userPreferences.timetableSoundInSilentEnabled.first()
                onTodayScheduleChangeAlert?.invoke(message, todayOvrs, todayCancels, soundInSilent, plan.replacedFromByPeriod)
            }
        }
    }

    suspend fun revertMessageSideEffects(messageId: Long) {
        val oldTodo = todoDao.getBySourceMessageId(messageId)
        if (oldTodo != null) {
            reminderScheduler.cancelReminder(oldTodo.id)
            todoDao.deleteBySourceMessageId(messageId)
        }
        cancellationDao.deleteBySourceMessageId(messageId)
        holidayOverrideDao.deleteBySourceMessageId(messageId)
        dateSlotOverrideDao.deleteBySourceMessageId(messageId)
        bringReminderDao?.deleteBySourceMessageId(messageId)
    }

    suspend fun pruneExpiredFeedMessages(nowMillis: Long = System.currentTimeMillis()): Int {
        val cutoff = nowMillis - FEED_RETENTION_MILLIS
        return messageDao.deleteExpiredMessagesPreservingActiveDeadlines(
            cutoffMillis = cutoff,
            nowMillis = nowMillis,
            postDeadlineGraceMillis = POST_DEADLINE_GRACE_MILLIS
        )
    }

    private fun buildTodoTitle(message: MessageEntity): String {
        val code = message.detectedSubjectCode
        val prefix = if (!code.isNullOrBlank()) {
            val name = SubjectMatcher.subjectDisplayNames[code]
            if (name != null) "$name ($code) · " else "$code · "
        } else {
            ""
        }
        return "$prefix${message.text}"
    }

    companion object {
        const val FEED_RETENTION_DAYS = 7L
        const val FEED_RETENTION_MILLIS = FEED_RETENTION_DAYS * 24L * 60L * 60L * 1000L
        const val POST_DEADLINE_GRACE_MILLIS = 4L * 60L * 60L * 1000L
        private const val MENTION_MARKER_TTL_MILLIS = 5L * 60L * 1000L // 5 minutes
        private const val STAGGERED_ENRICH_WINDOW_MILLIS = 4L * 60L * 1000L // 4 minutes
        private const val STAGGERED_GROUP_FALLBACK_MILLIS = 2L * 60L * 1000L // 2 minutes
        private const val MAX_BUFFERED_FRAGMENTS = 8
        private val staggeredPrefixRegex = Regex(
            """^\s*(?:[-~*•]|(?:from|by|due|submit\s+by|upload\s+by|before|till|until|on|for|reg(?:arding)?|sent\s+by|msg\s+from|message\s+from)\b)""",
            RegexOption.IGNORE_CASE
        )
        private val mentionedYouExactRegex = Regex(
            """^\s*(?:[\uD83D\uDCE2\uD83D\uDCE3@]|📢|📣)?\s*mentioned\s+you\s*[.!:\-–—]*\s*$""",
            RegexOption.IGNORE_CASE
        )
        private val mentionedYouPrefixRegex = Regex(
            """^\s*(?:[\uD83D\uDCE2\uD83D\uDCE3@]|📢|📣)?\s*mentioned\s+you\s*(?:[:\-–—]|\n+)\s*(.+)$""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val specificPeopleTargetRegex = Regex(
            """(?:@[a-z0-9_+.\-]{2,}|\b(?:following\s+(?:students?|people|roll\s*nos?)|these\s+students?|listed\s+below|defaulters?|you\s+guys|selected\s+students?|absentees?)\b)""",
            RegexOption.IGNORE_CASE
        )

        fun isStaggeredContextFragment(text: String): Boolean {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return false
            val words = trimmed.split(Regex("""\s+"""))
            return (trimmed.length <= 100 && words.size <= 16) || staggeredPrefixRegex.containsMatchIn(trimmed)
        }

        fun isMentionedYouMarker(text: String): Boolean {
            return mentionedYouExactRegex.matches(text.trim())
        }

        fun stripMentionedYouPrefix(text: String): Pair<Boolean, String> {
            val trimmed = text.trim()
            val match = mentionedYouPrefixRegex.matchEntire(trimmed)
            return if (match != null) {
                true to match.groupValues[1].trim()
            } else {
                false to trimmed
            }
        }

        fun looksTargetedAtSpecificPeople(text: String, hasRollTargeting: Boolean): Boolean {
            return hasRollTargeting || specificPeopleTargetRegex.containsMatchIn(text)
        }

        fun sha256(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
