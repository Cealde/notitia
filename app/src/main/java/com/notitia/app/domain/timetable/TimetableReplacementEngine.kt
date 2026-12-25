package com.notitia.app.domain.timetable

import com.notitia.app.data.local.ClassCancellationDao
import com.notitia.app.data.local.ClassCancellationEntity
import com.notitia.app.data.local.DateSlotOverrideDao
import com.notitia.app.data.local.DateSlotOverrideEntity
import com.notitia.app.data.local.HolidayOverrideEntity
import com.notitia.app.data.local.MessageEntity
import com.notitia.app.data.local.TimetableDao
import com.notitia.app.data.timetable.TimetableHeaderMetadata
import com.notitia.app.data.timetable.TimetablePeriodJson
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

data class ReplacementPlan(
    val targetDate: LocalDate,
    val affectedDates: List<LocalDate>,
    val dayKey: String?,
    val replacedPeriods: List<Int>,
    val cancelledSourcePeriods: List<Int>,
    val subjectCode: String?,
    val overrides: List<DateSlotOverrideEntity>,
    val sourceCancellations: List<ClassCancellationEntity>,
    val replacedFromByPeriod: Map<Int, String> = emptyMap()
)

class TimetableReplacementEngine(
    private val timetableDao: TimetableDao,
    private val dateSlotOverrideDao: DateSlotOverrideDao,
    private val cancellationDao: ClassCancellationDao,
    private val zoneId: ZoneId = ZoneId.systemDefault()
) {
    private val cancellationHelper = TimetableCancellationEngine(timetableDao, cancellationDao, zoneId, dateSlotOverrideDao)

    private val moveKeywordRegex = Regex(
        """\b(pre-?poned|post-?poned|shifted|moved|rescheduled)\b""",
        RegexOption.IGNORE_CASE
    )
    private val moveSplitRegex = Regex(
        """\b(?:pre-?poned|post-?poned|shifted|moved|rescheduled)\s+(?:to|for|at)\b(.*)$""",
        RegexOption.IGNORE_CASE
    )
    private val insteadOfRegex = Regex(
        """\b(.+?)\s+(?:instead\s+of|in\s+place\s+of)\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )
    private val replacedWithRegex = Regex(
        """\b(?:replaced|substituted)\s+(?:with|by)\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )
    private val takenByFacultyRegex = Regex(
        """\b(?:is\s+|are\s+|will\s+be\s+)?(?:being\s+)?(?:taken|handled|conducted|covered)\s+by\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )
    private val isNowSwapRegex = Regex(
        """\b(?:is|are|will\s+be)\s+(?:now\s+)?(?!not\b|no\b|cancel(?:l)?ed\b|off\b|free\b(?!\s+elective\b)|holiday\b|postponed\b|rescheduled\b|online\b|as\s+usual\b|on\s+leave\b|absent\b|sick\b|ill\b|unwell\b|busy\b|unavailable\b|there\b)(.+)$""",
        RegexOption.IGNORE_CASE
    )
    private val timeRangeRegex = Regex(
        """\b(?:from\s+)?(\d{1,2}[:.]\d{2}(?:\s*(?:am|pm))?)\s*(?:to|-|–)\s*(\d{1,2}[:.]\d{2}(?:\s*(?:am|pm))?)\b""",
        RegexOption.IGNORE_CASE
    )
    private val singleAtClockRegex = Regex(
        """\b(?:at|from)\s+(\d{1,2}[:.]\d{2}(?:\s*(?:am|pm))?)\b""",
        RegexOption.IGNORE_CASE
    )
    private val tillTimeRegex = Regex(
        """\b(?:till|until|up\s*to)\s+(\d{1,2}[:.]\d{2}(?:\s*(?:am|pm))?)\b""",
        RegexOption.IGNORE_CASE
    )
    private val onlyClauseRegex = Regex(
        """\b(?:only|just\s+for)\b""",
        RegexOption.IGNORE_CASE
    )
    private val explicitDurationRegex = Regex(
        """\bfor\s+([1-4])\s*(?:hr|hrs|hour|hours)\b|\b([1-4])\s*(?:hr|hrs|hour|hours)\s+lab\b""",
        RegexOption.IGNORE_CASE
    )
    private val cancelClauseWordRegex = Regex(
        """\b(cancel(l)?ed|called\s+off|no\s+class|no\s+lecture|no\s+lab)\b""",
        RegexOption.IGNORE_CASE
    )
    private val freeHourClauseRegex = Regex(
        """\b(?:will\s+be|is|are)\s+free\b(?!\s+elective\b)""",
        RegexOption.IGNORE_CASE
    )
    private val lunchMoveToNextHourRegex = Regex(
        """\b(?:lunch(?:\s+break)?|lb)\s+(?:is\s+)?(?:moved|shifted|post-?poned|pre-?poned)\s+(?:to|for)\s+(?:the\s+)?next\s+(?:hr|hour|period)\b""",
        RegexOption.IGNORE_CASE
    )
    private val moveToNextHourRegex = Regex(
        """\b(?:is\s+)?(?:moved|shifted|post-?poned)\s+(?:to|for)\s+(?:the\s+)?next\s+(?:hr|hour|period)\b""",
        RegexOption.IGNORE_CASE
    )
    private val periodTokenPresenceRegex = Regex(
        """\b(?:(?:[1-9](?:st|nd|rd|th)?|first|last)\s*(?:hr|hrs|hour|hours|period|periods)|(?:hr|hrs|hour|hours|period|periods)\s*[1-9]|p\s*[1-9]|\d{1,2}[:.]\d{2})\b""",
        RegexOption.IGNORE_CASE
    )
    private val labTheorySwapRegex = Regex(
        """\b(lab(?:\s+sessions?)?|theory)\b[^.\n]{0,20}\b(?:is|are|will\s+be(?:\s+utilized\s+for)?|converted\s+to|changed\s+to)\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )

    suspend fun processReplacementMessage(
        message: MessageEntity,
        mappedGroupSubjectCode: String?,
        selectedElective: ElectiveOption? = null,
        templateDayKeyOverride: String? = null,
        periodDefinitions: List<TimetablePeriodJson> = TimetableHeaderMetadata.defaultPeriods(),
        holidayOverrides: List<HolidayOverrideEntity> = emptyList(),
        batchId: String = message.batchId,
        defaultRoom: String = if (batchId in setOf("C", "D")) "S-103" else "S-102"
    ): ReplacementPlan {
        val messageZdt = Instant.ofEpochMilli(message.timestamp).atZone(zoneId)
        val messageDate = messageZdt.toLocalDate()
        val messageTime = messageZdt.toLocalTime()
        val overridesByDate = holidayOverrides.filter { it.batchId == batchId }.associateBy { it.dateIso }

        val afterClassesDefaultDate = resolveAfterClassesDefaultDate(
            messageDate = messageDate,
            messageTime = messageTime,
            templateDayKeyOverride = templateDayKeyOverride,
            overridesByDate = overridesByDate,
            holidayOverrides = holidayOverrides,
            selectedElective = selectedElective,
            periodDefinitions = periodDefinitions,
            batchId = batchId
        )

        val wholeMessageExplicitDate = if (cancellationHelper.hasExplicitDateReference(message.text)) {
            cancellationHelper.resolveTargetDate(message.text, message.timestamp, zoneId)
        } else {
            null
        }

        val allTimetableSlots = timetableDao.getAllSnapshot().filter { it.batchId == batchId }
        val state = ClauseAccumulator(afterClassesDefaultDate)

        // Special compound case 1: "Lunch Break is moved to next hour, its being taken by sreeja miss"
        if (lunchMoveToNextHourRegex.containsMatchIn(message.text)) {
            handleLunchBreakMoveToNextHour(
                message = message,
                targetDate = wholeMessageExplicitDate ?: afterClassesDefaultDate,
                messageDate = messageDate,
                overridesByDate = overridesByDate,
                templateDayKeyOverride = templateDayKeyOverride,
                mappedGroupSubjectCode = mappedGroupSubjectCode,
                selectedElective = selectedElective,
                batchId = batchId,
                defaultRoom = defaultRoom,
                acc = state
            )
            return ReplacementPlan(
                targetDate = state.primaryTargetDate ?: afterClassesDefaultDate,
                affectedDates = state.affectedDates.toList(),
                dayKey = state.primaryDayKey,
                replacedPeriods = state.allOverrides.map { it.periodNumber },
                cancelledSourcePeriods = state.allCancellations.mapNotNull { it.periodNumber },
                subjectCode = state.primarySubject,
                overrides = state.allOverrides,
                sourceCancellations = state.allCancellations,
                replacedFromByPeriod = state.replacedFromByPeriod
            )
        }

        // Special compound case 2: "DAA hour moved to next hour, next one will be taken by sreeja miss"
        if (moveToNextHourRegex.containsMatchIn(message.text)) {
            val handled = handleSubjectMoveToNextHour(
                message = message,
                targetDate = wholeMessageExplicitDate ?: afterClassesDefaultDate,
                messageDate = messageDate,
                messageTime = messageTime,
                overridesByDate = overridesByDate,
                templateDayKeyOverride = templateDayKeyOverride,
                mappedGroupSubjectCode = mappedGroupSubjectCode,
                selectedElective = selectedElective,
                periodDefinitions = periodDefinitions,
                batchId = batchId,
                defaultRoom = defaultRoom,
                acc = state
            )
            if (handled) {
                return ReplacementPlan(
                    targetDate = state.primaryTargetDate ?: afterClassesDefaultDate,
                    affectedDates = state.affectedDates.toList(),
                    dayKey = state.primaryDayKey,
                    replacedPeriods = state.allOverrides.map { it.periodNumber },
                    cancelledSourcePeriods = state.allCancellations.mapNotNull { it.periodNumber },
                    subjectCode = state.primarySubject,
                    overrides = state.allOverrides,
                    sourceCancellations = state.allCancellations,
                    replacedFromByPeriod = state.replacedFromByPeriod
                )
            }
        }

        val clauses = splitIntoScheduleClauses(message.text)

        for (clause in clauses) {
            processSingleClause(
                clause = clause,
                clauseCount = clauses.size,
                message = message,
                messageDate = messageDate,
                wholeMessageExplicitDate = wholeMessageExplicitDate,
                mappedGroupSubjectCode = mappedGroupSubjectCode,
                selectedElective = selectedElective,
                templateDayKeyOverride = templateDayKeyOverride,
                periodDefinitions = periodDefinitions,
                holidayOverrides = holidayOverrides,
                overridesByDate = overridesByDate,
                allTimetableSlots = allTimetableSlots,
                batchId = batchId,
                defaultRoom = defaultRoom,
                acc = state
            )
        }

        return ReplacementPlan(
            targetDate = state.primaryTargetDate ?: afterClassesDefaultDate,
            affectedDates = state.affectedDates.toList(),
            dayKey = state.primaryDayKey,
            replacedPeriods = state.allOverrides.map { it.periodNumber },
            cancelledSourcePeriods = state.allCancellations.mapNotNull { it.periodNumber },
            subjectCode = state.primarySubject,
            overrides = state.allOverrides,
            sourceCancellations = state.allCancellations,
            replacedFromByPeriod = state.replacedFromByPeriod
        )
    }

    private class ClauseAccumulator(val defaultFallbackDate: LocalDate) {
        val allOverrides = mutableListOf<DateSlotOverrideEntity>()
        val allCancellations = mutableListOf<ClassCancellationEntity>()
        val replacedFromByPeriod = mutableMapOf<Int, String>()
        val affectedDates = linkedSetOf<LocalDate>()
        var primaryTargetDate: LocalDate? = null
        var primaryDayKey: String? = null
        var primarySubject: String? = null
        var sharedMoveSourceDate: LocalDate? = null
    }

    private suspend fun resolveAfterClassesDefaultDate(
        messageDate: LocalDate,
        messageTime: LocalTime,
        templateDayKeyOverride: String?,
        overridesByDate: Map<String, HolidayOverrideEntity>,
        holidayOverrides: List<HolidayOverrideEntity>,
        selectedElective: ElectiveOption?,
        periodDefinitions: List<TimetablePeriodJson>,
        batchId: String
    ): LocalDate {
        val defaultTodayKey = templateDayKeyOverride
            ?: overridesByDate[messageDate.toString()]?.takeIf { !it.isHoliday }?.timetableTemplateDayKey
            ?: TimetableCancellationEngine.dayOfWeekKey(messageDate.dayOfWeek)
        val overriddenDates = holidayOverrides.filter { it.batchId == batchId && !it.isHoliday }.map { it.dateIso }.toSet()
        val addedHolidays = holidayOverrides.filter { it.batchId == batchId && it.isHoliday }.associate { it.dateIso to (it.title ?: "Holiday") }
        val todayHoliday = AcademicCalendar.getHoliday(messageDate, overriddenDates, addedHolidays) != null
        val todayBaseSlots = if (!todayHoliday && defaultTodayKey != null) {
            timetableDao.getSlotsForDay(defaultTodayKey).filter { it.batchId == batchId }
        } else {
            emptyList()
        }
        return if (
            TimetableCancellationEngine.isAfterDayClassesEnd(
                messageTime = messageTime,
                todaySlots = todayBaseSlots,
                selectedElective = selectedElective,
                todayDayKey = defaultTodayKey,
                isTodayHoliday = todayHoliday || defaultTodayKey == null,
                periodDefinitions = periodDefinitions
            )
        ) {
            messageDate.plusDays(1)
        } else {
            messageDate
        }
    }

    private suspend fun processSingleClause(
        clause: String,
        clauseCount: Int,
        message: MessageEntity,
        messageDate: LocalDate,
        wholeMessageExplicitDate: LocalDate?,
        mappedGroupSubjectCode: String?,
        selectedElective: ElectiveOption?,
        templateDayKeyOverride: String?,
        periodDefinitions: List<TimetablePeriodJson>,
        holidayOverrides: List<HolidayOverrideEntity>,
        overridesByDate: Map<String, HolidayOverrideEntity>,
        allTimetableSlots: List<com.notitia.app.data.local.TimetableSlotEntity>,
        batchId: String,
        defaultRoom: String,
        acc: ClauseAccumulator
    ) {
        val swapPair = splitSlotSwapPair(clause)
        val isExplicitCancelClause = !moveKeywordRegex.containsMatchIn(clause) &&
            cancelClauseWordRegex.containsMatchIn(clause) &&
            swapPair == null &&
            !insteadOfRegex.containsMatchIn(clause) &&
            !replacedWithRegex.containsMatchIn(clause)

        if (isExplicitCancelClause) {
            val cPlan = cancellationHelper.processCancellationMessage(
                message = message.copy(text = clause, batchId = batchId),
                mappedGroupSubjectCode = mappedGroupSubjectCode,
                selectedElective = selectedElective,
                templateDayKeyOverride = templateDayKeyOverride,
                periodDefinitions = periodDefinitions,
                holidayOverrides = holidayOverrides,
                batchId = batchId
            )
            acc.allCancellations.addAll(cPlan.cancellations)
            if (cPlan.cancellations.isNotEmpty()) acc.affectedDates.add(cPlan.targetDate)
            return
        }

        val isFreeClause = freeHourClauseRegex.containsMatchIn(clause) &&
            SubjectMatcher.analyze(clause, null, selectedElective).subjectCodes.isEmpty()

        if (isFreeClause) {
            processFreeClause(
                clause = clause,
                message = message,
                messageDate = messageDate,
                fallbackDate = wholeMessageExplicitDate ?: acc.defaultFallbackDate,
                overridesByDate = overridesByDate,
                templateDayKeyOverride = templateDayKeyOverride,
                batchId = batchId,
                acc = acc
            )
            return
        }

        val msgTimeLocal = Instant.ofEpochMilli(message.timestamp).atZone(zoneId).toLocalTime()
        val clauseRoom = RoomExtractor.extractFirstRoom(clause)
        val analysis = SubjectMatcher.analyze(clause, mappedGroupSubjectCode, selectedElective)
        if (analysis.isOnlyUnselectedElective && clauseCount == 1) return

        val isInsideAnyTodayPeriod = TimetableClockHelper.periodAtClockTime(msgTimeLocal, periodDefinitions) != null
        val fallbackDate = when {
            wholeMessageExplicitDate != null -> wholeMessageExplicitDate
            clauseRoom != null && analysis.subjectCodes.isEmpty() && isInsideAnyTodayPeriod -> messageDate
            else -> acc.defaultFallbackDate
        }
        val moveMatch = moveSplitRegex.find(clause)
        val beforeToText = if (moveMatch != null) clause.substring(0, moveMatch.range.first) else ""
        val afterToText = moveMatch?.groupValues?.get(1) ?: ""
        val isMove = isPeriodMoveClause(clause, moveMatch, afterToText, clauseRoom)

        val destDate = resolveClauseDestDate(clause, destText = if (moveMatch != null) afterToText else clause, message.timestamp, fallbackDate)
        val sourceDate = if (moveMatch != null) {
            val src = if (cancellationHelper.hasExplicitDateReference(beforeToText)) {
                cancellationHelper.resolveTargetDate(beforeToText, message.timestamp, zoneId)
            } else {
                acc.sharedMoveSourceDate ?: destDate
            }
            acc.sharedMoveSourceDate = src
            src
        } else {
            destDate
        }

        val destDayKey = dayKeyForDate(destDate, overridesByDate, templateDayKeyOverride, messageDate) ?: return
        val sourceDayKey = dayKeyForDate(sourceDate, overridesByDate, templateDayKeyOverride, messageDate)

        val destBaseSlots = timetableDao.getSlotsForDay(destDayKey).filter { it.batchId == batchId }
        val existingDestOverridesForResolve = dateSlotOverrideDao.getForDate(destDate.toString()).filter { it.batchId == batchId }
        val existingDestCancelledPeriods = cancellationDao.getActiveForDate(destDate.toString())
            .filter { it.batchId == batchId }
            .mapNotNull { it.periodNumber }
            .toSet()
        val effectiveDestSlots = TimetableOverrideResolver.resolveDaySlots(destBaseSlots, existingDestOverridesForResolve, destDayKey)
            .map { it.slot }

        // Special case: "Self learning class is amriteshwary hall" -> overlay SELF_LEARNING slot with the hall name
        val clauseHallName = RoomExtractor.extractHallName(clause)
        if (clauseHallName != null &&
            "SELF_LEARNING" in analysis.subjectCodes &&
            analysis.subjectCodes.all { it == "SELF_LEARNING" } &&
            !moveKeywordRegex.containsMatchIn(clause)
        ) {
            val selfLearningSlots = effectiveDestSlots.filter { it.subjectCode == "SELF_LEARNING" }
            if (selfLearningSlots.isNotEmpty()) {
                val destDateIso = destDate.toString()
                for (sl in selfLearningSlots) {
                    for (p in sl.startPeriod until (sl.startPeriod + sl.span)) {
                        dateSlotOverrideDao.deleteByBatchDateAndPeriod(batchId, destDateIso, p)
                        val ovrEntity = DateSlotOverrideEntity(
                            dateIso = destDateIso,
                            periodNumber = p,
                            subjectCode = "HALL",
                            title = clauseHallName,
                            room = clauseHallName,
                            colorHex = SubjectMatcher.subjectDefaultColors["HALL"] ?: "#7DD3C8",
                            isLabOverride = false,
                            isMoved = false,
                            sourceMessageId = message.id,
                            createdAt = message.timestamp,
                            batchId = batchId
                        )
                        val id = dateSlotOverrideDao.insert(ovrEntity)
                        acc.allOverrides.add(ovrEntity.copy(id = id))
                        acc.replacedFromByPeriod[p] = "SELF_LEARNING"
                    }
                }
                acc.affectedDates.add(destDate)
                if (acc.primaryTargetDate == null) {
                    acc.primaryTargetDate = destDate
                    acc.primaryDayKey = destDayKey
                    acc.primarySubject = "HALL"
                }
                return
            }
        }

        val explicitSourcePeriods = if (moveMatch != null) {
            TimetableCancellationEngine.extractPeriodNumbersStatic(beforeToText)
        } else {
            emptyList()
        }
        val moveDestPeriods = if (moveMatch != null) {
            TimetableCancellationEngine.extractPeriodNumbersStatic(afterToText)
        } else {
            emptyList()
        }

        val timeRange = extractTimeRange(if (moveMatch != null) afterToText else clause) ?: extractTimeRange(clause)
        val tillCutoff = tillTimeRegex.find(clause)?.groupValues?.get(1)?.let {
            TimetableClockHelper.parseFlexibleClockTime(it)
        }
        val hasExplicitTimeConstraint = timeRange != null || tillCutoff != null || onlyClauseRegex.containsMatchIn(clause)

        val messageZdt = Instant.ofEpochMilli(message.timestamp).atZone(zoneId)
        val targetPeriods = resolveTargetPeriods(
            clause = clause,
            moveMatch = moveMatch,
            afterToText = afterToText,
            moveDestPeriods = moveDestPeriods,
            timeRange = timeRange,
            tillCutoff = tillCutoff,
            clauseRoom = clauseRoom,
            analysis = analysis,
            destBaseSlots = destBaseSlots,
            effectiveDestSlots = effectiveDestSlots,
            selectedElective = selectedElective,
            periodDefinitions = periodDefinitions,
            destDate = destDate,
            messageDate = messageDate,
            messageTime = messageZdt.toLocalTime(),
            existingCancelledPeriods = existingDestCancelledPeriods
        )
        if (targetPeriods.isEmpty()) return

        val sourceSlots = sourceDayKey?.let { sKey ->
            val srcBase = timetableDao.getSlotsForDay(sKey).filter { s -> s.batchId == batchId }
            val srcOverrides = dateSlotOverrideDao.getForDate(sourceDate.toString()).filter { s -> s.batchId == batchId }
            TimetableOverrideResolver.resolveDaySlots(srcBase, srcOverrides, sKey).map { it.slot }
        } ?: destBaseSlots
        val picked = pickReplacementSubject(
            text = clause,
            sourceDaySlots = sourceSlots,
            destDaySlots = destBaseSlots,
            sourcePeriods = explicitSourcePeriods,
            targetPeriods = targetPeriods,
            mappedGroupSubjectCode = mappedGroupSubjectCode,
            selectedElective = selectedElective
        )

        if (picked == null) {
            if (clauseRoom != null && !isMove) {
                applyRoomOnlyUpdates(
                    destDate = destDate,
                    destDayKey = destDayKey,
                    targetPeriods = targetPeriods,
                    destBaseSlots = destBaseSlots,
                    room = clauseRoom,
                    message = message,
                    batchId = batchId,
                    acc = acc,
                    messageDate = messageDate,
                    messageTime = messageZdt.toLocalTime(),
                    periodDefinitions = periodDefinitions
                )
            }
            return
        }

        applyPickedSubjectReplacement(
            clause = clause,
            replacementCode = picked.first,
            matchedElective = picked.second,
            targetPeriods = targetPeriods,
            hasExplicitTimeConstraint = hasExplicitTimeConstraint,
            isMove = isMove,
            clauseRoom = clauseRoom,
            defaultRoom = defaultRoom,
            destDate = destDate,
            destDayKey = destDayKey,
            sourceDate = sourceDate,
            sourceDayKey = sourceDayKey,
            explicitSourcePeriods = explicitSourcePeriods,
            destBaseSlots = destBaseSlots,
            sourceSlots = sourceSlots,
            allTimetableSlots = allTimetableSlots,
            message = message,
            batchId = batchId,
            acc = acc,
            messageDate = messageDate,
            messageTime = messageZdt.toLocalTime(),
            periodDefinitions = periodDefinitions
        )
    }

    private fun isPeriodMoveClause(
        clause: String,
        moveMatch: MatchResult?,
        afterToText: String,
        clauseRoom: String?
    ): Boolean {
        val rawIsMove = moveKeywordRegex.containsMatchIn(clause)
        if (!rawIsMove) return false
        val afterToHasExplicitTime = moveMatch != null && (
            TimetableCancellationEngine.extractPeriodNumbersStatic(afterToText).isNotEmpty() ||
                extractTimeRange(afterToText) != null ||
                Regex("""(\d{1,2}[:.]\d{2}(?:\s*(?:am|pm))?)""", RegexOption.IGNORE_CASE).containsMatchIn(afterToText) ||
                Regex("""\b(?:tutorial|advisory)(?:\s+(?:hr|hrs|hour|hours|period|periods|meeting))?\b""", RegexOption.IGNORE_CASE).containsMatchIn(afterToText) ||
                cancellationHelper.hasExplicitDateReference(afterToText)
            )
        if (moveMatch != null) return afterToHasExplicitTime
        val isExplicitRoomVerb = clauseRoom != null && Regex(
            """\b(?:shifted|moved|rescheduled)\s+(?:to|into)\s+(?:room|classroom)?\b""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(clause)
        return !isExplicitRoomVerb
    }

    private fun resolveClauseDestDate(
        clause: String,
        destText: String,
        timestampMillis: Long,
        fallbackDate: LocalDate
    ): LocalDate {
        return when {
            cancellationHelper.hasExplicitDateReference(destText) ->
                cancellationHelper.resolveTargetDate(destText, timestampMillis, zoneId)
            cancellationHelper.hasExplicitDateReference(clause) ->
                cancellationHelper.resolveTargetDate(clause, timestampMillis, zoneId)
            else -> fallbackDate
        }
    }

    private fun resolveTargetPeriods(
        clause: String,
        moveMatch: MatchResult?,
        afterToText: String,
        moveDestPeriods: List<Int>,
        timeRange: Pair<LocalTime, LocalTime>?,
        tillCutoff: LocalTime?,
        clauseRoom: String?,
        analysis: SubjectAnalysis,
        destBaseSlots: List<com.notitia.app.data.local.TimetableSlotEntity>,
        effectiveDestSlots: List<com.notitia.app.data.local.TimetableSlotEntity> = destBaseSlots,
        selectedElective: ElectiveOption?,
        periodDefinitions: List<TimetablePeriodJson>,
        destDate: LocalDate? = null,
        messageDate: LocalDate? = null,
        messageTime: LocalTime? = null,
        existingCancelledPeriods: Set<Int> = emptySet()
    ): List<Int> {
        var targetPeriods = when {
            moveDestPeriods.isNotEmpty() -> moveDestPeriods
            timeRange != null -> TimetableClockHelper.periodsInTimeRange(timeRange.first, timeRange.second, periodDefinitions)
            else -> TimetableCancellationEngine.extractPeriodNumbersStatic(clause)
        }

        // Handle relative "next 2 hours are DAA" / "next hour is OS" / "coming 2 periods"
        if (targetPeriods.isEmpty() && moveMatch == null) {
            val nextCount = TimetableCancellationEngine.extractRelativeNextHoursCount(clause)
            if (nextCount != null) {
                targetPeriods = TimetableCancellationEngine.resolveNextNonBreakPeriods(
                    count = nextCount,
                    daySlots = effectiveDestSlots,
                    periodDefinitions = periodDefinitions,
                    referenceTime = if (destDate != null && destDate == messageDate) messageTime else null
                )
            }
        }

        // Handle "moved to tutorial hour" / "moved to advisory hour" (pick 1st, or next if 1st is already done today)
        if (targetPeriods.isEmpty() && moveMatch != null) {
            val destSpecialCode = when {
                Regex("""\btutorial\b""", RegexOption.IGNORE_CASE).containsMatchIn(afterToText) -> "TUTORIAL"
                Regex("""\badvisory\b""", RegexOption.IGNORE_CASE).containsMatchIn(afterToText) -> "ADVISORY"
                else -> null
            }
            if (destSpecialCode != null) {
                val specialSlots = destBaseSlots
                    .filter { !it.isBreak && it.subjectCode == destSpecialCode }
                    .sortedBy { it.startPeriod }
                val periodEnds = periodDefinitions.mapNotNull { p ->
                    TimetableClockHelper.parsePeriodRange(p.time)?.let { p.period to it.second }
                }.toMap()
                val chosenSpecial = if (destDate != null && destDate == messageDate && messageTime != null) {
                    specialSlots.firstOrNull { slot ->
                        val endPeriod = (slot.startPeriod + slot.span - 1).coerceAtMost(9)
                        val endTime = periodEnds[endPeriod]
                        endTime == null || endTime.isAfter(messageTime)
                    } ?: specialSlots.firstOrNull()
                } else {
                    specialSlots.firstOrNull()
                }
                if (chosenSpecial != null) {
                    targetPeriods = listOf(chosenSpecial.startPeriod)
                }
            }
        }

        if (targetPeriods.isEmpty()) {
            val clockText = if (moveMatch != null) afterToText else clause
            val singleClock = singleAtClockRegex.find(clockText)?.groupValues?.get(1)
                ?: if (moveMatch != null) Regex("""(\d{1,2}[:.]\d{2}(?:\s*(?:am|pm))?)""", RegexOption.IGNORE_CASE).find(afterToText)?.groupValues?.get(1) else null
            val parsedClock = singleClock?.let { TimetableClockHelper.parseFlexibleClockTime(it) }
            if (parsedClock != null) {
                TimetableClockHelper.periodAtClockTime(parsedClock, periodDefinitions)?.let {
                    targetPeriods = listOf(it)
                }
            }
        }

        if (targetPeriods.isEmpty() && "ADVISORY" in analysis.subjectCodes) {
            destBaseSlots.firstOrNull { it.subjectCode == "ADVISORY" }?.let {
                targetPeriods = listOf(it.startPeriod)
            }
        }

        if (targetPeriods.isEmpty()) {
            val swapPair = splitSlotSwapPair(clause)
            val replacedSubjText = swapPair?.first
            if (!replacedSubjText.isNullOrBlank()) {
                val replacedCodes = SubjectMatcher.analyze(replacedSubjText, null, selectedElective).subjectCodes
                if (replacedCodes.isNotEmpty()) {
                    val lhsModeHint = SubjectMatcher.detectTheoryOrLabHint(replacedSubjText)
                    val subjectMatches = effectiveDestSlots
                        .filter { !it.isBreak && it.subjectCode in replacedCodes }
                        .sortedBy { it.startPeriod }
                    val modeMatches = if (lhsModeHint != null) {
                        subjectMatches.filter { SubjectMatcher.isSlotLab(it) == lhsModeHint }
                    } else {
                        subjectMatches
                    }
                    val chosenRaw = modeMatches.ifEmpty { subjectMatches }
                    val explicitAll = Regex("""\ball\b""", RegexOption.IGNORE_CASE).containsMatchIn(replacedSubjText)
                    val subjectOrdinal = if (!explicitAll) TimetableCancellationEngine.extractSubjectOrdinalStatic(replacedSubjText) else null
                    val chosen = when {
                        subjectOrdinal != null && chosenRaw.isNotEmpty() -> {
                            listOf(chosenRaw[(subjectOrdinal - 1).coerceIn(0, chosenRaw.lastIndex)])
                        }
                        "TUTORIAL" in replacedCodes || "ADVISORY" in replacedCodes -> {
                            chosenRaw.take(1)
                        }
                        else -> chosenRaw
                    }
                    targetPeriods = chosen.flatMap { s -> (s.startPeriod until (s.startPeriod + s.span)).toList() }
                }
            }
        }

        if (targetPeriods.isEmpty() && clauseRoom != null && analysis.subjectCodes.isNotEmpty()) {
            targetPeriods = effectiveDestSlots
                .filter { !it.isBreak && it.subjectCode in analysis.subjectCodes }
                .flatMap { s -> (s.startPeriod until (s.startPeriod + s.span)).toList() }
        }

        // Whole-class room directive with no explicit hour/subject (e.g. "come to s102B"):
        // target current period if free/cancelled (ASAP) or < 50% elapsed, otherwise next non-break period.
        if (targetPeriods.isEmpty() && clauseRoom != null && analysis.subjectCodes.isEmpty()) {
            val pickedPeriod = resolveCurrentUnderHalfOrNextPeriod(
                daySlots = effectiveDestSlots,
                periodDefinitions = periodDefinitions,
                referenceTime = if (destDate != null && destDate == messageDate) messageTime else null,
                existingCancelledPeriods = existingCancelledPeriods
            )
            if (pickedPeriod != null) {
                targetPeriods = listOf(pickedPeriod)
            }
        }

        if (targetPeriods.isEmpty()) {
            val swapMatch = labTheorySwapRegex.find(clause)
            if (swapMatch != null) {
                val lhs = swapMatch.groupValues[1].lowercase()
                val lhsIsLab = lhs.contains("lab")
                val candidateSlots = destBaseSlots.filter { s ->
                    if (s.isBreak) return@filter false
                    val subjectMatch = analysis.subjectCodes.isEmpty() || s.subjectCode in analysis.subjectCodes
                    val modeMatch = if (lhsIsLab) SubjectMatcher.isSlotLab(s) else !SubjectMatcher.isSlotLab(s)
                    subjectMatch && modeMatch
                }
                val durationClamp = explicitDurationRegex.find(clause)?.let { m ->
                    (m.groupValues[1].ifBlank { m.groupValues[2] }).toIntOrNull()
                }
                val firstMatching = candidateSlots.firstOrNull()
                if (firstMatching != null) {
                    val allSpan = (firstMatching.startPeriod until (firstMatching.startPeriod + firstMatching.span)).toList()
                    targetPeriods = if (durationClamp != null && durationClamp in 1 until allSpan.size) {
                        allSpan.take(durationClamp)
                    } else {
                        allSpan
                    }
                }
            }
        }

        if (tillCutoff != null && targetPeriods.isNotEmpty()) {
            val allowedByCutoff = TimetableClockHelper.periodsUntil(tillCutoff, periodDefinitions).toSet()
            val clamped = targetPeriods.filter { it in allowedByCutoff }
            if (clamped.isNotEmpty()) targetPeriods = clamped
        }

        return targetPeriods
    }

    private suspend fun processFreeClause(
        clause: String,
        message: MessageEntity,
        messageDate: LocalDate,
        fallbackDate: LocalDate,
        overridesByDate: Map<String, HolidayOverrideEntity>,
        templateDayKeyOverride: String?,
        batchId: String,
        acc: ClauseAccumulator
    ) {
        val clauseDate = if (cancellationHelper.hasExplicitDateReference(clause)) {
            cancellationHelper.resolveTargetDate(clause, message.timestamp, zoneId)
        } else {
            fallbackDate
        }
        val clauseDayKey = dayKeyForDate(clauseDate, overridesByDate, templateDayKeyOverride, messageDate) ?: return
        val freePeriods = TimetableCancellationEngine.extractPeriodNumbersStatic(clause)
        val dateIso = clauseDate.toString()
        val existingCancels = cancellationDao.getActiveForDate(dateIso).filter { it.batchId == batchId }
        val existingOvrs = dateSlotOverrideDao.getForDate(dateIso).filter { it.batchId == batchId }
        val daySlots = timetableDao.getSlotsForDay(clauseDayKey).filter { it.batchId == batchId }
        for (p in freePeriods) {
            val ovr = existingOvrs.firstOrNull { it.periodNumber == p }
            if (ovr != null && ovr.createdAt > message.timestamp) continue
            dateSlotOverrideDao.deleteByBatchDateAndPeriod(batchId, dateIso, p)
            val slot = daySlots.firstOrNull { !it.isBreak && p >= it.startPeriod && p < it.startPeriod + it.span }
            val subj = ovr?.subjectCode ?: slot?.subjectCode ?: "FREE"
            if (existingCancels.none { it.subjectCode == subj && it.periodNumber == p }) {
                val c = ClassCancellationEntity(
                    dateIso = dateIso,
                    dayOfWeek = clauseDayKey,
                    subjectCode = subj,
                    periodNumber = p,
                    sourceMessageId = message.id,
                    isActive = true,
                    createdAt = message.timestamp,
                    batchId = batchId
                )
                val cid = cancellationDao.insert(c)
                acc.allCancellations.add(c.copy(id = cid))
                acc.affectedDates.add(clauseDate)
            }
        }
    }

    private suspend fun applyRoomOnlyUpdates(
        destDate: LocalDate,
        destDayKey: String,
        targetPeriods: List<Int>,
        destBaseSlots: List<com.notitia.app.data.local.TimetableSlotEntity>,
        room: String,
        message: MessageEntity,
        batchId: String,
        acc: ClauseAccumulator,
        messageDate: LocalDate? = null,
        messageTime: LocalTime? = null,
        periodDefinitions: List<TimetablePeriodJson> = emptyList()
    ) {
        val destDateIso = destDate.toString()
        val existingDestOverrides = dateSlotOverrideDao.getForDate(destDateIso).filter { it.batchId == batchId }
        val existingDestCancellations = cancellationDao.getActiveForDate(destDateIso).filter { it.batchId == batchId }
        val periodEnds = periodDefinitions.mapNotNull { p ->
            TimetableClockHelper.parsePeriodRange(p.time)?.let { p.period to it.second }
        }.toMap()
        val validPeriods = targetPeriods.distinct().sorted().filter { p ->
            if (messageDate != null && destDate == messageDate && messageTime != null) {
                val end = periodEnds[p]
                end == null || end.isAfter(messageTime)
            } else {
                true
            }
        }
        for (p in validPeriods) {
            val existingOvr = existingDestOverrides.firstOrNull { it.periodNumber == p }
            if (existingOvr != null && existingOvr.createdAt > message.timestamp) continue
            val newerCancel = existingDestCancellations.firstOrNull { it.periodNumber == p && it.createdAt > message.timestamp }
            if (newerCancel != null) continue

            val baseSlot = destBaseSlots.firstOrNull { p >= it.startPeriod && p < it.startPeriod + it.span }
            if (existingOvr == null && (baseSlot == null || baseSlot.isBreak)) continue

            val keepCode = existingOvr?.subjectCode ?: baseSlot!!.subjectCode
            val keepTitle = existingOvr?.title ?: baseSlot!!.title
            val keepColor = existingOvr?.colorHex ?: baseSlot!!.colorHex
            val keepLab = existingOvr?.isLabOverride ?: baseSlot?.let { SubjectMatcher.isSlotLab(it) }
            val keepMoved = existingOvr?.isMoved ?: false

            cancellationDao.deleteByBatchDateAndPeriod(batchId, destDateIso, p)
            dateSlotOverrideDao.deleteByBatchDateAndPeriod(batchId, destDateIso, p)
            val ovrEntity = DateSlotOverrideEntity(
                dateIso = destDateIso,
                periodNumber = p,
                subjectCode = keepCode,
                title = keepTitle,
                room = room,
                colorHex = keepColor,
                isLabOverride = keepLab,
                isMoved = keepMoved,
                sourceMessageId = message.id,
                createdAt = message.timestamp,
                batchId = batchId
            )
            val id = dateSlotOverrideDao.insert(ovrEntity)
            acc.allOverrides.add(ovrEntity.copy(id = id))
            acc.affectedDates.add(destDate)
            if (acc.primarySubject == null) acc.primarySubject = keepCode
        }
        if (acc.primaryTargetDate == null) {
            acc.primaryTargetDate = destDate
            acc.primaryDayKey = destDayKey
        }
    }

    private suspend fun applyPickedSubjectReplacement(
        clause: String,
        replacementCode: String,
        matchedElective: ElectiveOption?,
        targetPeriods: List<Int>,
        hasExplicitTimeConstraint: Boolean,
        isMove: Boolean,
        clauseRoom: String?,
        defaultRoom: String,
        destDate: LocalDate,
        destDayKey: String,
        sourceDate: LocalDate,
        sourceDayKey: String?,
        explicitSourcePeriods: List<Int>,
        destBaseSlots: List<com.notitia.app.data.local.TimetableSlotEntity>,
        sourceSlots: List<com.notitia.app.data.local.TimetableSlotEntity>,
        allTimetableSlots: List<com.notitia.app.data.local.TimetableSlotEntity>,
        message: MessageEntity,
        batchId: String,
        acc: ClauseAccumulator,
        messageDate: LocalDate? = null,
        messageTime: LocalTime? = null,
        periodDefinitions: List<TimetablePeriodJson> = emptyList()
    ) {
        val swapPair = splitSlotSwapPair(clause)
        val hintSourceText = swapPair?.second ?: clause
        val labOrTheoryHint = SubjectMatcher.detectTheoryOrLabHint(hintSourceText)
        val isRelativeNextHours = TimetableCancellationEngine.extractRelativeNextHoursCount(clause) != null
        val isTheoryReplacement = labOrTheoryHint == false || (labOrTheoryHint == null && isRelativeNextHours)
        val isLabReplacement = labOrTheoryHint == true
        val explicitDurationMatch = explicitDurationRegex.find(clause)
        val explicitDurationHours = explicitDurationMatch?.let { m ->
            (m.groupValues[1].ifBlank { m.groupValues[2] }).toIntOrNull()
        }

        val expandedPeriods = linkedSetOf<Int>()
        for (p in targetPeriods) {
            expandedPeriods.add(p)
            if (isTheoryReplacement && !isMove && !hasExplicitTimeConstraint) {
                val coveringSlot = destBaseSlots.firstOrNull {
                    p >= it.startPeriod && p < it.startPeriod + it.span
                }
                if (coveringSlot != null && coveringSlot.span > 1 && SubjectMatcher.isSlotLab(coveringSlot)) {
                    for (restP in p until (coveringSlot.startPeriod + coveringSlot.span)) {
                        expandedPeriods.add(restP)
                    }
                }
            }
        }

        if (isLabReplacement && targetPeriods.size == 1 && !hasExplicitTimeConstraint) {
            val usualLabSpan = allTimetableSlots
                .filter { it.subjectCode == replacementCode && SubjectMatcher.isSlotLab(it) }
                .maxOfOrNull { it.span }
                ?: 2
            val desiredSpan = (explicitDurationHours ?: usualLabSpan).coerceIn(1, 4)
            val startP = targetPeriods.first()
            var added = 1
            var cursor = startP + 1
            while (added < desiredSpan && cursor <= 9) {
                val isBreakPeriod = destBaseSlots.any { it.isBreak && cursor >= it.startPeriod && cursor < it.startPeriod + it.span }
                if (isBreakPeriod) break
                expandedPeriods.add(cursor)
                added++
                cursor++
            }
        }

        val periodEnds = periodDefinitions.mapNotNull { p ->
            TimetableClockHelper.parsePeriodRange(p.time)?.let { p.period to it.second }
        }.toMap()
        // Never replace hours on today that have already completed (endTime <= messageTime)
        val finalPeriods = expandedPeriods.sorted().filter { p ->
            if (messageDate != null && destDate == messageDate && messageTime != null) {
                val end = periodEnds[p]
                end == null || end.isAfter(messageTime)
            } else {
                true
            }
        }
        if (finalPeriods.isEmpty()) return
        val destDateIso = destDate.toString()
        val effectiveIsLabOverride: Boolean? = when {
            labOrTheoryHint != null -> labOrTheoryHint
            finalPeriods.size == 1 -> false
            isRelativeNextHours -> false // "next 2 hours are DAA" defaults to Theory, not Lab
            else -> null
        }

        val displayTitle = resolveReplacementTitle(replacementCode, matchedElective, isTheoryReplacement, hintSourceText)
        val colorHex = SubjectMatcher.subjectDefaultColors[replacementCode]
            ?: destBaseSlots.firstOrNull { it.subjectCode == replacementCode }?.colorHex
            ?: "#9799CA"
        val room = resolveReplacementRoom(
            subjectCode = replacementCode,
            matchedElective = matchedElective,
            isTheoryOnly = effectiveIsLabOverride == false,
            daySlots = destBaseSlots,
            explicitRoom = clauseRoom,
            defaultRoom = defaultRoom,
            resolvedTitle = displayTitle,
            allSlots = allTimetableSlots
        )

        val existingDestOverrides = dateSlotOverrideDao.getForDate(destDateIso).filter { it.batchId == batchId }
        val existingDestCancellations = cancellationDao.getActiveForDate(destDateIso).filter { it.batchId == batchId }

        for (p in finalPeriods) {
            val existingOvr = existingDestOverrides.firstOrNull { it.periodNumber == p }
            if (existingOvr != null && existingOvr.createdAt > message.timestamp) continue
            val newerCancel = existingDestCancellations.firstOrNull { it.periodNumber == p && it.createdAt > message.timestamp }
            if (newerCancel != null) continue

            val prevCode = existingOvr?.subjectCode
                ?: destBaseSlots.firstOrNull { !it.isBreak && p >= it.startPeriod && p < it.startPeriod + it.span }?.subjectCode
            if (!prevCode.isNullOrBlank()) {
                acc.replacedFromByPeriod[p] = prevCode
            }

            cancellationDao.deleteByBatchDateAndPeriod(batchId, destDateIso, p)
            dateSlotOverrideDao.deleteByBatchDateAndPeriod(batchId, destDateIso, p)

            val ovrEntity = DateSlotOverrideEntity(
                dateIso = destDateIso,
                periodNumber = p,
                subjectCode = replacementCode,
                title = displayTitle,
                room = room,
                colorHex = colorHex,
                isLabOverride = effectiveIsLabOverride,
                isMoved = isMove,
                sourceMessageId = message.id,
                createdAt = message.timestamp,
                batchId = batchId
            )
            val id = dateSlotOverrideDao.insert(ovrEntity)
            acc.allOverrides.add(ovrEntity.copy(id = id))
            acc.affectedDates.add(destDate)
        }

        if (acc.primaryTargetDate == null) {
            acc.primaryTargetDate = destDate
            acc.primaryDayKey = destDayKey
            acc.primarySubject = replacementCode
        }

        if (isMove && sourceDayKey != null) {
            cancelMovedSourcePeriods(
                sourceDate = sourceDate,
                sourceDayKey = sourceDayKey,
                destDate = destDate,
                finalPeriods = finalPeriods,
                explicitSourcePeriods = explicitSourcePeriods,
                sourceSubjectOrdinal = TimetableCancellationEngine.extractSubjectOrdinalStatic(
                    moveSplitRegex.find(clause)?.let { clause.substring(0, it.range.first) } ?: clause
                ),
                replacementCode = replacementCode,
                sourceSlots = sourceSlots,
                message = message,
                batchId = batchId,
                acc = acc
            )
        }
    }

    private suspend fun cancelMovedSourcePeriods(
        sourceDate: LocalDate,
        sourceDayKey: String,
        destDate: LocalDate,
        finalPeriods: List<Int>,
        explicitSourcePeriods: List<Int>,
        sourceSubjectOrdinal: Int? = null,
        replacementCode: String,
        sourceSlots: List<com.notitia.app.data.local.TimetableSlotEntity>,
        message: MessageEntity,
        batchId: String,
        acc: ClauseAccumulator
    ) {
        val sourceDateIso = sourceDate.toString()
        val toCancel = if (explicitSourcePeriods.isNotEmpty()) {
            explicitSourcePeriods
                .filter { sp -> sourceDate != destDate || sp !in finalPeriods }
                .mapNotNull { sp ->
                    sourceSlots.firstOrNull { !it.isBreak && sp >= it.startPeriod && sp < it.startPeriod + it.span }
                        ?.let { sp to it.subjectCode }
                }
        } else {
            val candidateSourceSlots = sourceSlots
                .filter { !it.isBreak && it.subjectCode == replacementCode }
                .sortedBy { it.startPeriod }
            val chosenSourceSlots = if (sourceSubjectOrdinal != null && candidateSourceSlots.isNotEmpty()) {
                listOf(candidateSourceSlots[(sourceSubjectOrdinal - 1).coerceIn(0, candidateSourceSlots.lastIndex)])
            } else {
                candidateSourceSlots
            }
            chosenSourceSlots.flatMap { slot ->
                (slot.startPeriod until (slot.startPeriod + slot.span))
                    .filter { sp -> sourceDate != destDate || sp !in finalPeriods }
                    .map { sp -> sp to slot.subjectCode }
            }
        }

        val existingSourceActive = cancellationDao.getActiveForDate(sourceDateIso).filter { it.batchId == batchId }
        val existingSourceOverrides = dateSlotOverrideDao.getForDate(sourceDateIso).filter { it.batchId == batchId }
        for ((sp, subj) in toCancel) {
            val newerOvr = existingSourceOverrides.firstOrNull { it.periodNumber == sp && it.createdAt > message.timestamp }
            if (newerOvr != null) continue
            dateSlotOverrideDao.deleteByBatchDateAndPeriod(batchId, sourceDateIso, sp)
            if (existingSourceActive.none { it.subjectCode == subj && it.periodNumber == sp }) {
                val cancel = ClassCancellationEntity(
                    dateIso = sourceDateIso,
                    dayOfWeek = sourceDayKey,
                    subjectCode = subj,
                    periodNumber = sp,
                    sourceMessageId = message.id,
                    isActive = true,
                    createdAt = message.timestamp,
                    batchId = batchId
                )
                val cid = cancellationDao.insert(cancel)
                acc.allCancellations.add(cancel.copy(id = cid))
                acc.affectedDates.add(sourceDate)
            }
        }
    }

    private suspend fun handleLunchBreakMoveToNextHour(
        message: MessageEntity,
        targetDate: LocalDate,
        messageDate: LocalDate,
        overridesByDate: Map<String, HolidayOverrideEntity>,
        templateDayKeyOverride: String?,
        mappedGroupSubjectCode: String?,
        selectedElective: ElectiveOption?,
        batchId: String,
        defaultRoom: String,
        acc: ClauseAccumulator
    ) {
        val dayKey = dayKeyForDate(targetDate, overridesByDate, templateDayKeyOverride, messageDate) ?: return
        val baseSlots = timetableDao.getSlotsForDay(dayKey).filter { it.batchId == batchId }
        val lbSlot = baseSlots.firstOrNull { it.isBreak } ?: return
        val lbPeriod = lbSlot.startPeriod
        val nextPeriod = (lbPeriod + lbSlot.span).coerceAtMost(9)
        if (nextPeriod == lbPeriod) return

        val dateIso = targetDate.toString()
        val analysis = SubjectMatcher.analyze(message.text, mappedGroupSubjectCode, selectedElective)
        val replacementCode = analysis.subjectCodes.firstOrNull { it !in setOf("LB", "SELF_LEARNING", "TUTORIAL", "ADVISORY") }
        val displacedSlot = baseSlots.firstOrNull { !it.isBreak && nextPeriod >= it.startPeriod && nextPeriod < it.startPeriod + it.span }

        // Put the replacing subject (e.g. Probability via "sreeja miss") in original Lunch Break period
        if (replacementCode != null) {
            val title = SubjectMatcher.shortSubjectNames[replacementCode] ?: replacementCode
            val color = SubjectMatcher.subjectDefaultColors[replacementCode] ?: "#9799CA"
            val room = resolveReplacementRoom(replacementCode, null, true, baseSlots, RoomExtractor.extractFirstRoom(message.text), defaultRoom)
            dateSlotOverrideDao.deleteByBatchDateAndPeriod(batchId, dateIso, lbPeriod)
            val subOvr = DateSlotOverrideEntity(
                dateIso = dateIso,
                periodNumber = lbPeriod,
                subjectCode = replacementCode,
                title = title,
                room = room,
                colorHex = color,
                isLabOverride = false,
                isMoved = false,
                sourceMessageId = message.id,
                createdAt = message.timestamp,
                batchId = batchId
            )
            val subId = dateSlotOverrideDao.insert(subOvr)
            acc.allOverrides.add(subOvr.copy(id = subId))
            acc.replacedFromByPeriod[lbPeriod] = "LB"
            acc.primarySubject = replacementCode
        }

        // Move Lunch Break to nextPeriod
        dateSlotOverrideDao.deleteByBatchDateAndPeriod(batchId, dateIso, nextPeriod)
        val lbOvr = DateSlotOverrideEntity(
            dateIso = dateIso,
            periodNumber = nextPeriod,
            subjectCode = "LB",
            title = "LB",
            room = "",
            colorHex = "#FFFFFF",
            isLabOverride = false,
            isMoved = true,
            sourceMessageId = message.id,
            createdAt = message.timestamp,
            batchId = batchId
        )
        val lbId = dateSlotOverrideDao.insert(lbOvr)
        acc.allOverrides.add(lbOvr.copy(id = lbId))
        if (displacedSlot != null) {
            acc.replacedFromByPeriod[nextPeriod] = displacedSlot.subjectCode
        }
        acc.affectedDates.add(targetDate)
        acc.primaryTargetDate = targetDate
        acc.primaryDayKey = dayKey
    }

    private suspend fun handleSubjectMoveToNextHour(
        message: MessageEntity,
        targetDate: LocalDate,
        messageDate: LocalDate,
        messageTime: LocalTime,
        overridesByDate: Map<String, HolidayOverrideEntity>,
        templateDayKeyOverride: String?,
        mappedGroupSubjectCode: String?,
        selectedElective: ElectiveOption?,
        periodDefinitions: List<TimetablePeriodJson>,
        batchId: String,
        defaultRoom: String,
        acc: ClauseAccumulator
    ): Boolean {
        val dayKey = dayKeyForDate(targetDate, overridesByDate, templateDayKeyOverride, messageDate) ?: return false
        val moveMatch = moveToNextHourRegex.find(message.text) ?: return false
        val lhsText = message.text.substring(0, moveMatch.range.first)
        val rhsText = message.text.substring(moveMatch.range.last + 1)

        val lhsAnalysis = SubjectMatcher.analyze(lhsText, mappedGroupSubjectCode, selectedElective)
        val movedCode = lhsAnalysis.subjectCodes.firstOrNull { it !in setOf("LB", "SELF_LEARNING") } ?: return false
        val baseSlots = timetableDao.getSlotsForDay(dayKey).filter { it.batchId == batchId }
        val dateIso = targetDate.toString()
        val existingOvrs = dateSlotOverrideDao.getForDate(dateIso).filter { it.batchId == batchId }
        val effectiveSlots = TimetableOverrideResolver.resolveDaySlots(baseSlots, existingOvrs, dayKey).map { it.slot }

        val explicitSourcePeriods = TimetableCancellationEngine.extractPeriodNumbersStatic(lhsText)
        val matchingSlots = if (explicitSourcePeriods.isNotEmpty()) {
            val sp = explicitSourcePeriods.first()
            effectiveSlots.filter { !it.isBreak && sp >= it.startPeriod && sp < it.startPeriod + it.span }
        } else {
            effectiveSlots.filter { !it.isBreak && it.subjectCode == movedCode }.sortedBy { it.startPeriod }
        }
        val periodEnds = periodDefinitions.mapNotNull { p ->
            TimetableClockHelper.parsePeriodRange(p.time)?.let { p.period to it.second }
        }.toMap()
        val chosenSource = if (targetDate == messageDate && matchingSlots.size > 1) {
            matchingSlots.firstOrNull { s ->
                val endP = (s.startPeriod + s.span - 1).coerceAtMost(9)
                val endT = periodEnds[endP]
                endT == null || endT.isAfter(messageTime)
            } ?: matchingSlots.firstOrNull()
        } else {
            matchingSlots.firstOrNull()
        } ?: return false

        val srcPeriod = chosenSource.startPeriod
        val destPeriod = (chosenSource.startPeriod + chosenSource.span).coerceAtMost(9)
        if (destPeriod == srcPeriod) return false

        // Skip break if next period is break?
        val actualDest = effectiveSlots.firstOrNull { it.isBreak && destPeriod >= it.startPeriod && destPeriod < it.startPeriod + it.span }
            ?.let { (it.startPeriod + it.span).coerceAtMost(9) } ?: destPeriod

        val rhsAnalysis = SubjectMatcher.analyze(rhsText, null, selectedElective)
        val replacementCode = rhsAnalysis.subjectCodes.firstOrNull { it != movedCode && it !in setOf("LB", "SELF_LEARNING") }

        val destPrev = effectiveSlots.firstOrNull { !it.isBreak && actualDest >= it.startPeriod && actualDest < it.startPeriod + it.span }?.subjectCode
        // Move subject to actualDest
        cancellationDao.deleteByBatchDateAndPeriod(batchId, dateIso, actualDest)
        dateSlotOverrideDao.deleteByBatchDateAndPeriod(batchId, dateIso, actualDest)
        val movedOvr = DateSlotOverrideEntity(
            dateIso = dateIso,
            periodNumber = actualDest,
            subjectCode = movedCode,
            title = SubjectMatcher.shortSubjectNames[movedCode] ?: movedCode,
            room = resolveReplacementRoom(movedCode, null, true, baseSlots, RoomExtractor.extractFirstRoom(lhsText), defaultRoom),
            colorHex = SubjectMatcher.subjectDefaultColors[movedCode] ?: "#9799CA",
            isLabOverride = SubjectMatcher.isSlotLab(chosenSource),
            isMoved = true,
            sourceMessageId = message.id,
            createdAt = message.timestamp,
            batchId = batchId
        )
        val movedId = dateSlotOverrideDao.insert(movedOvr)
        acc.allOverrides.add(movedOvr.copy(id = movedId))
        if (destPrev != null) acc.replacedFromByPeriod[actualDest] = destPrev

        // Fill original slot with replacementCode (e.g. Probability via sreeja miss) or cancel it
        if (replacementCode != null) {
            cancellationDao.deleteByBatchDateAndPeriod(batchId, dateIso, srcPeriod)
            dateSlotOverrideDao.deleteByBatchDateAndPeriod(batchId, dateIso, srcPeriod)
            val fillOvr = DateSlotOverrideEntity(
                dateIso = dateIso,
                periodNumber = srcPeriod,
                subjectCode = replacementCode,
                title = SubjectMatcher.shortSubjectNames[replacementCode] ?: replacementCode,
                room = resolveReplacementRoom(replacementCode, null, true, baseSlots, RoomExtractor.extractFirstRoom(rhsText), defaultRoom),
                colorHex = SubjectMatcher.subjectDefaultColors[replacementCode] ?: "#9799CA",
                isLabOverride = false,
                isMoved = false,
                sourceMessageId = message.id,
                createdAt = message.timestamp,
                batchId = batchId
            )
            val fillId = dateSlotOverrideDao.insert(fillOvr)
            acc.allOverrides.add(fillOvr.copy(id = fillId))
            acc.replacedFromByPeriod[srcPeriod] = movedCode
        } else {
            val c = ClassCancellationEntity(
                dateIso = dateIso,
                dayOfWeek = dayKey,
                subjectCode = movedCode,
                periodNumber = srcPeriod,
                sourceMessageId = message.id,
                isActive = true,
                createdAt = message.timestamp,
                batchId = batchId
            )
            val cid = cancellationDao.insert(c)
            acc.allCancellations.add(c.copy(id = cid))
        }

        acc.affectedDates.add(targetDate)
        acc.primaryTargetDate = targetDate
        acc.primaryDayKey = dayKey
        acc.primarySubject = movedCode
        return true
    }

    private fun dayKeyForDate(
        date: LocalDate,
        overridesByDate: Map<String, HolidayOverrideEntity>,
        templateDayKeyOverride: String?,
        anchorMessageDate: LocalDate
    ): String? {
        val overrideKey = overridesByDate[date.toString()]?.takeIf { !it.isHoliday }?.timetableTemplateDayKey
        if (overrideKey != null) return overrideKey
        if (date == anchorMessageDate && templateDayKeyOverride != null) return templateDayKeyOverride
        return TimetableCancellationEngine.dayOfWeekKey(date.dayOfWeek)
    }

    fun splitIntoScheduleClauses(text: String): List<String> {
        val rawSentenceParts = text
            .split(Regex("""(?:\r?\n|[.;])+"""))
            .map { it.trim() }
            .filter { it.isNotBlank() }

        // Merge standalone room-only suffix lines (e.g. "Classroom:A201A" right after a time/subject line)
        // into the immediately preceding clause so both period/time and room stay together.
        val sentenceParts = mutableListOf<String>()
        for (part in rawSentenceParts) {
            val partHasRooms = RoomExtractor.extractRooms(part).isNotEmpty()
            val partHasPeriodsOrTime = periodTokenPresenceRegex.containsMatchIn(part) ||
                freeHourClauseRegex.containsMatchIn(part)
            val partHasSubject = SubjectMatcher.analyze(part).subjectCodes.isNotEmpty()
            val isRoomOnlyContinuation = partHasRooms && !partHasPeriodsOrTime && !partHasSubject && sentenceParts.isNotEmpty()
            if (isRoomOnlyContinuation) {
                val lastIdx = sentenceParts.lastIndex
                sentenceParts[lastIdx] = "${sentenceParts[lastIdx]} $part"
            } else {
                sentenceParts.add(part)
            }
        }

        val finalClauses = mutableListOf<String>()
        for (part in sentenceParts) {
            // Further split on ", and ", ", but ", ",", or " and " ONLY when both halves form independent hour/free/subject+room clauses
            val candidates = part.split(Regex("""(?:\s*,\s*(?:(?:and|but)\s+)?|\s+(?:and|but)\s+)""", RegexOption.IGNORE_CASE))
            if (candidates.size <= 1) {
                finalClauses.add(part)
                continue
            }
            var buffer = candidates[0].trim()
            for (i in 1 until candidates.size) {
                val next = candidates[i].trim()
                val leftComplete = periodTokenPresenceRegex.containsMatchIn(buffer) ||
                    freeHourClauseRegex.containsMatchIn(buffer) ||
                    (RoomExtractor.extractRooms(buffer).isNotEmpty() && SubjectMatcher.analyze(buffer).subjectCodes.isNotEmpty())
                val rightComplete = periodTokenPresenceRegex.containsMatchIn(next) ||
                    freeHourClauseRegex.containsMatchIn(next) ||
                    (RoomExtractor.extractRooms(next).isNotEmpty() && SubjectMatcher.analyze(next).subjectCodes.isNotEmpty())
                if (leftComplete && rightComplete) {
                    if (buffer.isNotBlank()) finalClauses.add(buffer)
                    buffer = next
                } else {
                    buffer = "$buffer and $next"
                }
            }
            if (buffer.isNotBlank()) finalClauses.add(buffer)
        }
        return finalClauses
    }

    private fun splitSlotSwapPair(clause: String): Pair<String, String>? {
        insteadOfRegex.find(clause)?.let { m ->
            return m.groupValues[2].trim() to m.groupValues[1].trim()
        }
        replacedWithRegex.find(clause)?.let { m ->
            return clause.substring(0, m.range.first).trim() to m.groupValues[1].trim()
        }
        takenByFacultyRegex.find(clause)?.let { m ->
            val lhs = clause.substring(0, m.range.first).trim()
            val rhs = m.groupValues[1].trim()
            if (SubjectMatcher.analyze(rhs).subjectCodes.isNotEmpty()) {
                return lhs to rhs
            }
        }
        isNowSwapRegex.find(clause)?.let { m ->
            val lhs = clause.substring(0, m.range.first).trim()
            val rhs = m.groupValues[1].trim()
            val lhsCodes = SubjectMatcher.analyze(lhs).subjectCodes
            val rhsCodes = SubjectMatcher.analyze(rhs).subjectCodes
            if (lhsCodes.isNotEmpty() && rhsCodes.isNotEmpty()) {
                return lhs to rhs
            }
        }
        return null
    }

    private fun pickReplacementSubject(
        text: String,
        sourceDaySlots: List<com.notitia.app.data.local.TimetableSlotEntity>,
        destDaySlots: List<com.notitia.app.data.local.TimetableSlotEntity>,
        sourcePeriods: List<Int>,
        targetPeriods: List<Int>,
        mappedGroupSubjectCode: String?,
        selectedElective: ElectiveOption?
    ): Pair<String, ElectiveOption?>? {
        splitSlotSwapPair(text)?.let { (_, rhsText) ->
            val rightAnalysis = SubjectMatcher.analyze(rhsText, null, selectedElective)
            val rightOpt = rightAnalysis.matchedElectiveOptions.firstOrNull { opt ->
                selectedElective != null && (opt.id == selectedElective.id || opt.code.equals(selectedElective.code, ignoreCase = true))
            } ?: rightAnalysis.matchedElectiveOptions.firstOrNull()
            if (rightOpt != null) return rightOpt.code to rightOpt
            val coreRight = rightAnalysis.subjectCodes.filter { it != "FREE_ELECTIVE" }
            if (coreRight.isNotEmpty()) return coreRight.first() to null
            if ("FREE_ELECTIVE" in rightAnalysis.subjectCodes) {
                return (selectedElective?.code ?: "FREE_ELECTIVE") to selectedElective
            }
        }

        val analysis = SubjectMatcher.analyze(text, mappedGroupSubjectCode, selectedElective)
        val matchedOpt = analysis.matchedElectiveOptions.firstOrNull { opt ->
            selectedElective != null && (opt.id == selectedElective.id || opt.code.equals(selectedElective.code, ignoreCase = true))
        } ?: analysis.matchedElectiveOptions.firstOrNull()
        val coreNonElective = analysis.subjectCodes.filter { it != "FREE_ELECTIVE" }

        if (coreNonElective.size == 1) return coreNonElective.first() to null
        if (coreNonElective.size > 1) {
            val replacedSlotSubjects = targetPeriods.mapNotNull { tp ->
                destDaySlots.firstOrNull { tp >= it.startPeriod && tp < it.startPeriod + it.span }?.subjectCode
            }.toSet()
            val pickedCode = coreNonElective.firstOrNull { it !in replacedSlotSubjects } ?: coreNonElective.first()
            return pickedCode to null
        }

        if (matchedOpt != null) {
            // Store the explicit elective code (e.g. 23ENG232) so explicitly scheduled electives remain visible
            return matchedOpt.code to matchedOpt
        }
        if ("FREE_ELECTIVE" in analysis.subjectCodes) {
            return (selectedElective?.code ?: "FREE_ELECTIVE") to selectedElective
        }

        for (sp in sourcePeriods) {
            val slot = sourceDaySlots.firstOrNull { !it.isBreak && sp >= it.startPeriod && sp < it.startPeriod + it.span }
            if (slot != null) return slot.subjectCode to null
        }
        if (labTheorySwapRegex.containsMatchIn(text)) {
            for (tp in targetPeriods) {
                val slot = destDaySlots.firstOrNull { !it.isBreak && tp >= it.startPeriod && tp < it.startPeriod + it.span }
                if (slot != null) return slot.subjectCode to null
            }
        }
        return null
    }

    private fun resolveCurrentUnderHalfOrNextPeriod(
        daySlots: List<com.notitia.app.data.local.TimetableSlotEntity>,
        periodDefinitions: List<TimetablePeriodJson>,
        referenceTime: LocalTime?,
        existingCancelledPeriods: Set<Int> = emptySet()
    ): Int? {
        val breakPeriods = daySlots
            .filter { it.isBreak }
            .flatMap { s -> (s.startPeriod until (s.startPeriod + s.span)).toList() }
            .toSet()
        val nonBreakPeriods = periodDefinitions
            .sortedBy { it.period }
            .filter { it.period !in breakPeriods }
        if (nonBreakPeriods.isEmpty()) return null
        if (referenceTime == null) return nonBreakPeriods.first().period

        for (p in nonBreakPeriods) {
            val (start, end) = TimetableClockHelper.parsePeriodRange(p.time) ?: continue
            if (!referenceTime.isBefore(start) && referenceTime.isBefore(end)) {
                val covering = daySlots.firstOrNull { !it.isBreak && p.period >= it.startPeriod && p.period < it.startPeriod + it.span }
                val isFreeHourNow = p.period in existingCancelledPeriods ||
                    covering?.subjectCode in setOf("SELF_LEARNING", "TUTORIAL", "ADVISORY", "FREE")
                // Free hour ("come to s102B" ASAP) always targets this current free period immediately.
                if (isFreeHourNow) return p.period
                val totalSeconds = java.time.Duration.between(start, end).seconds.coerceAtLeast(1L)
                val elapsedSeconds = java.time.Duration.between(start, referenceTime).seconds.coerceAtLeast(0L)
                // Strictly less than 50% completed -> use current period; >= 50% -> move to next period
                if (elapsedSeconds * 2L < totalSeconds) {
                    return p.period
                }
                break
            }
        }
        return nonBreakPeriods.firstOrNull { p ->
            val range = TimetableClockHelper.parsePeriodRange(p.time)
            range != null && range.first.isAfter(referenceTime)
        }?.period
    }

    private fun extractTimeRange(text: String): Pair<LocalTime, LocalTime>? {
        val m = timeRangeRegex.find(text) ?: return null
        val start = TimetableClockHelper.parseFlexibleClockTime(m.groupValues[1]) ?: return null
        val end = TimetableClockHelper.parseFlexibleClockTime(m.groupValues[2]) ?: return null
        return if (!end.isBefore(start)) start to end else null
    }

    private fun resolveReplacementTitle(
        subjectCode: String,
        matchedElective: ElectiveOption?,
        isTheoryReplacement: Boolean,
        hintText: String = ""
    ): String {
        if (matchedElective != null) return matchedElective.shortTitle
        if (subjectCode == "ADVISORY") return "Advisory Meeting"
        if (subjectCode == "23LSE211") {
            val lower = hintText.lowercase()
            return when {
                lower.contains("code hr") || lower.contains("code hour") || lower.contains("coding") -> "Code Hr"
                lower.contains("soft skill") -> "Soft Skills"
                lower.contains("verbal") -> "Verbal Skills"
                lower.contains("aptitude") -> "Aptitude Skills"
                lower.contains("cir") -> "Soft Skills" // bare CIR defaults to Soft Skills
                else -> "Soft Skills"
            }
        }
        val base = SubjectMatcher.shortSubjectNames[subjectCode] ?: subjectCode
        return if (isTheoryReplacement) "$base (Theory)" else base
    }

    private fun resolveReplacementRoom(
        subjectCode: String,
        matchedElective: ElectiveOption?,
        isTheoryOnly: Boolean,
        daySlots: List<com.notitia.app.data.local.TimetableSlotEntity>,
        explicitRoom: String? = null,
        defaultRoom: String = "",
        resolvedTitle: String = "",
        allSlots: List<com.notitia.app.data.local.TimetableSlotEntity> = emptyList()
    ): String {
        if (!explicitRoom.isNullOrBlank()) return explicitRoom
        if (matchedElective != null) return matchedElective.room
        // Default classrooms for 23LSE211 sub-subjects (Soft Skills / bare CIR, Code Hr)
        if (subjectCode == "23LSE211") {
            val titleLower = resolvedTitle.lowercase()
            if (titleLower.contains("code")) {
                val codeHrRoom = (daySlots + allSlots).firstOrNull {
                    it.subjectCode == "23LSE211" && it.title.lowercase().contains("code") && it.room.isNotBlank()
                }?.room
                return codeHrRoom ?: "A202 Tejus Lab"
            }
            if (titleLower.contains("soft")) {
                val softRoom = (daySlots + allSlots).firstOrNull {
                    it.subjectCode == "23LSE211" && it.title.lowercase().contains("soft") && it.room.isNotBlank()
                }?.room
                return softRoom ?: "A307 A&C"
            }
        }
        val matchingRoom = daySlots.firstOrNull {
            it.subjectCode == subjectCode && it.room.isNotBlank() &&
                (!isTheoryOnly || !SubjectMatcher.isSlotLab(it))
        }?.room
        if (!matchingRoom.isNullOrBlank()) return matchingRoom
        return if (isTheoryOnly) defaultRoom else ""
    }
}
