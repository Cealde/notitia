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
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

data class CancellationMatchPlan(
    val targetDate: LocalDate,
    val dayKey: String?,
    val periods: List<Int>,
    val matchedSubjects: List<String>,
    val cancellations: List<ClassCancellationEntity>
)

class TimetableCancellationEngine(
    private val timetableDao: TimetableDao,
    private val cancellationDao: ClassCancellationDao,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val dateSlotOverrideDao: DateSlotOverrideDao? = null
) {
    private val cancelAfterCutoffRegex = Regex(
        """(?:\b(?:class(?:es)?|lectures?|periods?|labs?|college|all\s+classes)\b[^.?!\n]{0,24}\b(?:cancel(l)?ed|off)\s+after|\bno\s+class(?:es)?\s+after)\s+(\d{1,2}(?:[:.]\d{2})?(?:\s*(?:am|pm))?)\b""",
        RegexOption.IGNORE_CASE
    )
    private val classesTillCutoffRegex = Regex(
        """\b(?:class(?:es)?|lectures?|college)(?:\s+(?:today|tomorrow|tomm|tmrw|tmw|on\s+(?:(?:coming|next|this)\s+)?(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday|\d{1,2}(?:st|nd|rd|th)?(?:\s+[a-z]{3,9})?)))?\s+(?:(?:is|are|will\s+be)\s+)?(?:only\s+)?(?:till|until|up\s*to)\s+(\d{1,2}(?:[:.]\d{2})?(?:\s*(?:am|pm))?)\b""",
        RegexOption.IGNORE_CASE
    )
    private val classesFromCutoffRegex = Regex(
        """\b(?:class(?:es)?|lectures?|college)\s+(?:(?:is|are|will\s+be)\s+)?(?:only\s+)?(?:from|starts?\s+(?:at|from)|starting\s+(?:at|from)|begins?\s+(?:at|from))\s+(\d{1,2}(?:[:.]\d{2})?(?:\s*(?:am|pm))?)(?!\s*(?:to|-|–)\s*\d)|\bcome\s+to\s+(?:college|clg|class)\s+(?:by|at)\s+(\d{1,2}(?:[:.]\d{2})?(?:\s*(?:am|pm))?)(?:\s+only)?\b""",
        RegexOption.IGNORE_CASE
    )
    private val cutoffCancelContextRegex = Regex(
        """\b(cancel(l)?ed|off|called\s+off|no\s+class|classes\s+(?:only\s+)?(?:till|until|up\s*to))\b""",
        RegexOption.IGNORE_CASE
    )
    private val timeRangeGuardRegex = Regex(
        """\b\d{1,2}[:.]\d{2}\s*(?:to|-|–)\s*\d{1,2}[:.]\d{2}\b""",
        RegexOption.IGNORE_CASE
    )
    private val genericLabRegex = Regex("""\blab\b""", RegexOption.IGNORE_CASE)
    private val afterLunchRegex = Regex("""\bafter\s+(?:lunch(?:\s+break)?|lb)\b""", RegexOption.IGNORE_CASE)
    private val afterSubjectRegex = Regex(
        """\bafter\s+(?:(?:the\s+)?(first|1st|second|2nd|third|3rd|last)\s+)?(.+?)(?:\s+class|\s+classes|\s+hour|\s+period|\s+lab)?(?:\s*$|[,;.])""",
        RegexOption.IGNORE_CASE
    )
    private val negativeLabCancelRegex = Regex(
        """\b(?:won'?t|will\s+not|not|can'?t|cannot|couldn'?t)\s+(?:be\s+)?possible\s+to\s+cancel\b[^.\n]*\blab\b""",
        RegexOption.IGNORE_CASE
    )

    suspend fun processCancellationMessage(
        message: MessageEntity,
        mappedGroupSubjectCode: String?,
        selectedElective: ElectiveOption? = null,
        templateDayKeyOverride: String? = null,
        periodDefinitions: List<TimetablePeriodJson> = TimetableHeaderMetadata.defaultPeriods(),
        holidayOverrides: List<HolidayOverrideEntity> = emptyList(),
        batchId: String = message.batchId,
        userRollNumber: Int? = null
    ): CancellationMatchPlan {
        val messageZdt = Instant.ofEpochMilli(message.timestamp).atZone(zoneId)
        val messageDate = messageZdt.toLocalDate()
        val messageTime = messageZdt.toLocalTime()
        val hasExplicitDate = hasExplicitDateReference(message.text)
        var targetDate = resolveTargetDate(message.text, message.timestamp, zoneId)
        val overridesByDate = holidayOverrides.associateBy { it.dateIso }

        val hallSession = HallEventParser.parseHallSession(
            text = message.text,
            selectedElective = selectedElective,
            activeBatchId = batchId,
            periodDefinitions = periodDefinitions,
            userRollNumber = userRollNumber,
            referenceTime = messageTime
        )
        val isHallMentionWithSubsetOrWrongElective = hallSession == null &&
            RoomExtractor.extractHallName(message.text) != null &&
            Regex("""\b(?:head\s+(?:over\s+)?to|report\s+(?:at|to)|assemble\s+(?:at|in)|go\s+to|come\s+to)\b""", RegexOption.IGNORE_CASE)
                .containsMatchIn(message.text)
        if (isHallMentionWithSubsetOrWrongElective) {
            return CancellationMatchPlan(
                targetDate = targetDate,
                dayKey = dayOfWeekKey(targetDate.dayOfWeek),
                periods = emptyList(),
                matchedSubjects = emptyList(),
                cancellations = emptyList()
            )
        }
        val activeHallTakeover = hallSession?.takeIf { !it.isVenueChange }

        val afterCutoffTime = if (activeHallTakeover == null) extractCancellationCutoffTime(message.text) else null
        val beforeCutoffTime = if (activeHallTakeover == null && afterCutoffTime == null) extractCancellationBeforeCutoffTime(message.text) else null
        val cutoffTime = afterCutoffTime ?: beforeCutoffTime
        val isAfterLunch = activeHallTakeover == null && afterLunchRegex.containsMatchIn(message.text)
        val afterSubjectMatch = if (activeHallTakeover == null && !isAfterLunch && cutoffTime == null) {
            afterSubjectRegex.findAll(message.text).firstOrNull { m ->
                val rawSubj = m.groupValues[2].trim()
                val subjCodes = SubjectMatcher.analyze(rawSubj, null, selectedElective).subjectCodes
                subjCodes.isNotEmpty()
            }
        } else {
            null
        }
        val relativeNextCount = if (activeHallTakeover == null && !isAfterLunch && afterSubjectMatch == null && cutoffTime == null) {
            extractRelativeNextHoursCount(message.text)
        } else {
            null
        }
        val firstNHoursCount = if (activeHallTakeover == null && !isAfterLunch && afterSubjectMatch == null && cutoffTime == null && relativeNextCount == null) {
            extractFirstNHoursCount(message.text)
        } else {
            null
        }
        val lastNHoursCount = if (activeHallTakeover == null && !isAfterLunch && afterSubjectMatch == null && cutoffTime == null && relativeNextCount == null && firstNHoursCount == null) {
            extractLastNHoursCount(message.text)
        } else {
            null
        }
        val periods = when {
            activeHallTakeover != null -> activeHallTakeover.coveredPeriods
            afterCutoffTime != null -> TimetableClockHelper.periodsAtOrAfter(afterCutoffTime, periodDefinitions)
            beforeCutoffTime != null -> TimetableClockHelper.periodsUntil(beforeCutoffTime, periodDefinitions)
            relativeNextCount != null || firstNHoursCount != null || lastNHoursCount != null -> emptyList()
            else -> extractPeriodNumbers(message.text)
        }

        val analysis = SubjectMatcher.analyze(
            text = message.text,
            mappedSubjectCode = mappedGroupSubjectCode,
            selectedElective = selectedElective
        )

        var dayKey = templateDayKeyOverride
            ?: overridesByDate[targetDate.toString()]?.takeIf { !it.isHoliday }?.timetableTemplateDayKey
            ?: dayOfWeekKey(targetDate.dayOfWeek)

        // When no day is mentioned:
        // 1) If classes are already over for today, assume the next day.
        // 2) If a subject is mentioned and it is not in today's schedule, assume the next day.
        if (!hasExplicitDate && targetDate == messageDate) {
            val overriddenDates = holidayOverrides.filter { !it.isHoliday }.map { it.dateIso }.toSet()
            val addedHolidays = holidayOverrides.filter { it.isHoliday }.associate { it.dateIso to (it.title ?: "Holiday") }
            val todayHoliday = if (templateDayKeyOverride != null) {
                false
            } else {
                AcademicCalendar.getHoliday(targetDate, overriddenDates, addedHolidays) != null
            }
            val todayBaseSlots = if (!todayHoliday && dayKey != null) {
                timetableDao.getSlotsForDay(dayKey).filter { it.batchId == batchId }
            } else {
                emptyList()
            }
            val todayDateOverrides = dateSlotOverrideDao?.getForDate(targetDate.toString()).orEmpty()
                .filter { it.batchId == batchId }
            val todayEffectiveSlots = if (dayKey != null) {
                TimetableOverrideResolver.resolveDaySlots(todayBaseSlots, todayDateOverrides, dayKey).map { it.slot }
            } else {
                emptyList()
            }

            val afterTodaysClasses = isAfterDayClassesEnd(
                messageTime = messageTime,
                todaySlots = todayEffectiveSlots,
                selectedElective = selectedElective,
                todayDayKey = dayKey,
                isTodayHoliday = todayHoliday || dayKey == null,
                periodDefinitions = periodDefinitions
            )

            val subjectMissingToday = cutoffTime == null && periods.isEmpty() &&
                !analysis.isOnlyUnselectedElective && analysis.subjectCodes.isNotEmpty() &&
                todayEffectiveSlots.none { slot ->
                    if (slot.isBreak || slot.subjectCode !in analysis.subjectCodes) return@none false
                    if (slot.subjectCode == "FREE_ELECTIVE" && selectedElective != null && dayKey != null) {
                        selectedElective.hasSlot(dayKey, slot.startPeriod)
                    } else {
                        true
                    }
                }

            val firstHoursAlreadyPassed = if (firstNHoursCount != null && !todayHoliday && dayKey != null) {
                val periodEnds = periodDefinitions.mapNotNull { p ->
                    TimetableClockHelper.parsePeriodRange(p.time)?.let { p.period to it.second }
                }.toMap()
                val todayFirstPeriods = resolveEdgeNonBreakPeriods(
                    count = firstNHoursCount,
                    fromEnd = false,
                    daySlots = todayEffectiveSlots,
                    selectedElective = selectedElective,
                    dayKey = dayKey
                )
                todayFirstPeriods.isNotEmpty() && todayFirstPeriods.all { p ->
                    val end = periodEnds[p]
                    end != null && !end.isAfter(messageTime)
                }
            } else {
                false
            }

            if (afterTodaysClasses || subjectMissingToday || firstHoursAlreadyPassed) {
                targetDate = messageDate.plusDays(1)
                dayKey = overridesByDate[targetDate.toString()]?.takeIf { !it.isHoliday }?.timetableTemplateDayKey
                    ?: dayOfWeekKey(targetDate.dayOfWeek)
            }
        }

        if (analysis.isOnlyUnselectedElective || dayKey == null) {
            return CancellationMatchPlan(
                targetDate = targetDate,
                dayKey = dayKey,
                periods = periods,
                matchedSubjects = analysis.subjectCodes,
                cancellations = emptyList()
            )
        }
        val matchedSubjects = analysis.subjectCodes

        val baseDaySlots = timetableDao.getSlotsForDay(dayKey).filter { it.batchId == batchId }
        val dateIso = targetDate.toString()
        val existingSlotOverrides = dateSlotOverrideDao?.getForDate(dateIso).orEmpty().filter { it.batchId == batchId }
        val resolvedSlots = TimetableOverrideResolver.resolveDaySlots(baseDaySlots, existingSlotOverrides, dayKey)
        val daySlots = resolvedSlots.map { it.slot }

        val existingActive = cancellationDao.getActiveForDate(dateIso).filter { it.batchId == batchId }
        val created = mutableListOf<ClassCancellationEntity>()

        suspend fun cancelPeriodIfLatest(period: Int, subjectCode: String, overlayHallName: String? = null) {
            val ovrOnPeriod = existingSlotOverrides.firstOrNull { it.periodNumber == period }
            if (ovrOnPeriod != null) {
                if (ovrOnPeriod.createdAt > message.timestamp) {
                    // Newer timetable replacement wins over an older cancellation
                    return
                }
                dateSlotOverrideDao?.deleteByBatchDateAndPeriod(batchId, dateIso, period)
            }
            val alreadyExists = existingActive.any {
                it.subjectCode == subjectCode && it.periodNumber == period
            }
            if (!alreadyExists) {
                val entity = ClassCancellationEntity(
                    dateIso = dateIso,
                    dayOfWeek = dayKey,
                    subjectCode = subjectCode,
                    periodNumber = period,
                    sourceMessageId = message.id,
                    isActive = true,
                    createdAt = message.timestamp,
                    batchId = batchId
                )
                val id = cancellationDao.insert(entity)
                created.add(entity.copy(id = id))
            }
            if (!overlayHallName.isNullOrBlank()) {
                dateSlotOverrideDao?.insert(
                    DateSlotOverrideEntity(
                        dateIso = dateIso,
                        periodNumber = period,
                        subjectCode = "HALL",
                        title = overlayHallName,
                        room = overlayHallName,
                        colorHex = SubjectMatcher.subjectDefaultColors["HALL"] ?: "#7DD3C8",
                        isLabOverride = false,
                        isMoved = false,
                        sourceMessageId = message.id,
                        createdAt = message.timestamp,
                        batchId = batchId
                    )
                )
            }
        }

        val effectivePeriods = when {
            periods.isEmpty() && firstNHoursCount != null -> resolveEdgeNonBreakPeriods(
                count = firstNHoursCount,
                fromEnd = false,
                daySlots = daySlots,
                selectedElective = selectedElective,
                dayKey = dayKey
            )
            periods.isEmpty() && lastNHoursCount != null -> resolveEdgeNonBreakPeriods(
                count = lastNHoursCount,
                fromEnd = true,
                daySlots = daySlots,
                selectedElective = selectedElective,
                dayKey = dayKey
            )
            periods.isEmpty() && relativeNextCount != null -> resolveNextNonBreakPeriods(
                count = relativeNextCount,
                daySlots = daySlots,
                periodDefinitions = periodDefinitions,
                referenceTime = if (targetDate == messageDate) messageTime else null
            )
            else -> periods
        }

        if (isAfterLunch) {
            val lunchSlot = daySlots.firstOrNull { it.isBreak }
            val startAfter = (lunchSlot?.let { it.startPeriod + it.span } ?: 6).coerceAtLeast(1)
            for (p in startAfter..9) {
                val coveringSlot = daySlots.firstOrNull { slot ->
                    !slot.isBreak && p >= slot.startPeriod && p < slot.startPeriod + slot.span
                } ?: continue
                if (coveringSlot.subjectCode == "FREE_ELECTIVE" &&
                    selectedElective != null &&
                    !selectedElective.hasSlot(dayKey, coveringSlot.startPeriod)
                ) {
                    continue
                }
                cancelPeriodIfLatest(p, coveringSlot.subjectCode)
            }
        } else if (afterSubjectMatch != null) {
            val ordinalTok = afterSubjectMatch.groupValues[1].lowercase()
            val afterCodes = SubjectMatcher.analyze(afterSubjectMatch.groupValues[2], null, selectedElective).subjectCodes
            val matching = daySlots
                .filter { !it.isBreak && it.subjectCode in afterCodes }
                .sortedBy { it.startPeriod }
            val anchorSlot = when (ordinalTok) {
                "first", "1st" -> matching.firstOrNull()
                "second", "2nd" -> matching.getOrNull(1) ?: matching.lastOrNull()
                "third", "3rd" -> matching.getOrNull(2) ?: matching.lastOrNull()
                else -> matching.lastOrNull() // default: LAST occurrence of the subject
            }
            if (anchorSlot != null) {
                val startAfter = anchorSlot.startPeriod + anchorSlot.span
                for (p in startAfter..9) {
                    val coveringSlot = daySlots.firstOrNull { slot ->
                        !slot.isBreak && p >= slot.startPeriod && p < slot.startPeriod + slot.span
                    } ?: continue
                    if (coveringSlot.subjectCode == "FREE_ELECTIVE" &&
                        selectedElective != null &&
                        !selectedElective.hasSlot(dayKey, coveringSlot.startPeriod)
                    ) {
                        continue
                    }
                    cancelPeriodIfLatest(p, coveringSlot.subjectCode)
                }
            }
        } else if (effectivePeriods.isNotEmpty()) {
            for (period in effectivePeriods) {
                val coveringSlot = daySlots.firstOrNull { slot ->
                    !slot.isBreak &&
                        (activeHallTakeover != null || slot.subjectCode != "SELF_LEARNING") &&
                        period >= slot.startPeriod &&
                        period < slot.startPeriod + slot.span
                } ?: continue

                if (coveringSlot.subjectCode == "FREE_ELECTIVE" &&
                    selectedElective != null &&
                    !selectedElective.hasSlot(dayKey, coveringSlot.startPeriod)
                ) {
                    continue
                }

                if (activeHallTakeover == null) {
                    val isGeneralClassesCutoff = classesTillCutoffRegex.containsMatchIn(message.text) ||
                        classesFromCutoffRegex.containsMatchIn(message.text) ||
                        Regex("""\b(?:all\s+)?classes\b""", RegexOption.IGNORE_CASE).containsMatchIn(message.text)
                    if (cutoffTime != null && !isGeneralClassesCutoff && matchedSubjects.isNotEmpty() && coveringSlot.subjectCode !in matchedSubjects) {
                        continue
                    }
                }

                cancelPeriodIfLatest(period, coveringSlot.subjectCode, overlayHallName = activeHallTakeover?.hallName)
            }
        } else if (matchedSubjects.isNotEmpty()) {
            val lseSubSkillFilter = if ("23LSE211" in matchedSubjects) {
                val lowerText = message.text.lowercase()
                when {
                    lowerText.contains("verbal") -> "verbal"
                    lowerText.contains("aptitude") || lowerText.contains("apti") -> "aptitude"
                    lowerText.contains("soft skill") -> "soft"
                    lowerText.contains("code hr") || lowerText.contains("code hour") || lowerText.contains("coding") -> "code"
                    else -> null
                }
            } else {
                null
            }
            val allMatchingSlots = daySlots.filter { slot ->
                if (slot.isBreak || slot.subjectCode !in matchedSubjects) return@filter false
                if (slot.subjectCode == "23LSE211" && lseSubSkillFilter != null) {
                    if (!slot.title.lowercase().contains(lseSubSkillFilter)) return@filter false
                }
                if (slot.subjectCode == "FREE_ELECTIVE" && selectedElective != null) {
                    selectedElective.hasSlot(dayKey, slot.startPeriod)
                } else {
                    true
                }
            }.sortedBy { it.startPeriod }
            val explicitAll = Regex("""\ball\b""", RegexOption.IGNORE_CASE).containsMatchIn(message.text)
            val subjectOrdinal = if (!explicitAll) extractSubjectOrdinalStatic(message.text) else null
            val matchingSlots = if (subjectOrdinal != null && allMatchingSlots.size > 1) {
                val activeOnly = allMatchingSlots.filter { slot ->
                    existingActive.none { c -> c.subjectCode == slot.subjectCode && c.periodNumber == slot.startPeriod }
                }.ifEmpty { allMatchingSlots }
                val pickIdx = (subjectOrdinal - 1).coerceIn(0, activeOnly.lastIndex)
                listOf(activeOnly[pickIdx])
            } else {
                allMatchingSlots
            }
            for (slot in matchingSlots) {
                for (period in slot.startPeriod until (slot.startPeriod + slot.span)) {
                    cancelPeriodIfLatest(period, slot.subjectCode)
                }
            }
        } else if (cutoffTime == null && genericLabRegex.containsMatchIn(message.text) && !negativeLabCancelRegex.containsMatchIn(message.text)) {
            // If "lab" is mentioned for a day without a subject name, cancel the first full lab subject block
            val firstLab = resolvedSlots
                .filter { !it.slot.isBreak && it.isLab }
                .minByOrNull { it.slot.startPeriod }
                ?.slot
            if (firstLab != null) {
                for (period in firstLab.startPeriod until (firstLab.startPeriod + firstLab.span)) {
                    cancelPeriodIfLatest(period, firstLab.subjectCode)
                }
            }
        }

        return CancellationMatchPlan(
            targetDate = targetDate,
            dayKey = dayKey,
            periods = periods,
            matchedSubjects = matchedSubjects,
            cancellations = created
        )
    }

    fun extractCancellationCutoffTime(text: String): LocalTime? {
        val afterMatch = cancelAfterCutoffRegex.find(text)?.groupValues?.get(2)
        if (!afterMatch.isNullOrBlank()) {
            return TimetableClockHelper.parseFlexibleClockTime(afterMatch)
        }
        val subjectAnalysis = SubjectMatcher.analyze(text)
        if (subjectAnalysis.subjectCodes.isEmpty() || cutoffCancelContextRegex.containsMatchIn(text)) {
            val tillMatch = classesTillCutoffRegex.find(text)?.groupValues?.get(1)
            if (!tillMatch.isNullOrBlank()) {
                return TimetableClockHelper.parseFlexibleClockTime(tillMatch)
            }
        }
        return null
    }

    fun extractCancellationBeforeCutoffTime(text: String): LocalTime? {
        if (timeRangeGuardRegex.containsMatchIn(text)) return null
        val m = classesFromCutoffRegex.find(text) ?: return null
        val raw = m.groupValues[1].ifBlank { m.groupValues[2] }
        if (raw.isBlank()) return null
        return TimetableClockHelper.parseFlexibleClockTime(raw)
    }

    fun extractPeriodNumbers(text: String): List<Int> = extractPeriodNumbersStatic(text)

    fun hasExplicitDateReference(text: String): Boolean {
        val lower = text.lowercase()
        return Regex("""\b(today|tomorrow|tomm|tommrw|tomo|tmrw|tmw|monday|tuesday|wednesday|thursday|friday|saturday|sunday)\b""").containsMatchIn(lower) ||
            Regex("""\b(?:the\s+)?day\s+after\b""").containsMatchIn(lower) ||
            Regex("""\b\d{1,2}[/-]\d{1,2}(?:[/-]\d{2,4})?\b""").containsMatchIn(lower)
    }

    fun resolveTargetDate(
        text: String,
        timestampMillis: Long,
        zone: ZoneId = zoneId
    ): LocalDate {
        val messageDate = Instant.ofEpochMilli(timestampMillis).atZone(zone).toLocalDate()
        val lower = text.lowercase()

        if (Regex("""\b(?:the\s+)?day\s+after(?:\s+(?:tomorrow|tomm|tommrw|tomo|tmrw|tmw))?\b""").containsMatchIn(lower)) {
            return messageDate.plusDays(2)
        }

        if (Regex("""\b(tomorrow|tomm|tommrw|tomo|tmrw|tmw)\b""").containsMatchIn(lower)) {
            return messageDate.plusDays(1)
        }

        if (Regex("""\btoday\b""").containsMatchIn(lower)) {
            return messageDate
        }

        val weekday = when {
            Regex("""\bmonday\b""").containsMatchIn(lower) -> DayOfWeek.MONDAY
            Regex("""\btuesday\b""").containsMatchIn(lower) -> DayOfWeek.TUESDAY
            Regex("""\bwednesday\b""").containsMatchIn(lower) -> DayOfWeek.WEDNESDAY
            Regex("""\bthursday\b""").containsMatchIn(lower) -> DayOfWeek.THURSDAY
            Regex("""\bfriday\b""").containsMatchIn(lower) -> DayOfWeek.FRIDAY
            Regex("""\bsaturday\b""").containsMatchIn(lower) -> DayOfWeek.SATURDAY
            Regex("""\bsunday\b""").containsMatchIn(lower) -> DayOfWeek.SUNDAY
            else -> null
        }

        if (weekday != null) {
            return messageDate.with(TemporalAdjusters.next(weekday))
        }

        return messageDate
    }

    companion object {
        private val rangeTrailingUnitRegex = Regex(
            """\b([1-9])(?:st|nd|rd|th)?\s*(?:to|-|–)\s*([1-9])(?:st|nd|rd|th)?\s*(?:hr|hrs|hour|hours|period|periods)\b""",
            RegexOption.IGNORE_CASE
        )
        private val rangeLeadingUnitRegex = Regex(
            """\b(?:periods?|hrs?|hours?)\s*([1-9])(?:st|nd|rd|th)?\s*(?:to|-|–)\s*([1-9])(?:st|nd|rd|th)?\b""",
            RegexOption.IGNORE_CASE
        )
        private val listTrailingUnitRegex = Regex(
            """\b((?:[1-9](?:st|nd|rd|th)?\s*(?:,|&|/|and)\s*)*[1-9])(?:st|nd|rd|th)?\s*(?:hr|hrs|hour|hours|period|periods)\b""",
            RegexOption.IGNORE_CASE
        )
        private val listLeadingUnitRegex = Regex(
            """\b(?:periods?|hrs?|hours?)\s+((?:[1-9](?:st|nd|rd|th)?\s*(?:,|&|/|and)\s*)*[1-9](?:st|nd|rd|th)?)(?!\s*[:.])\b""",
            RegexOption.IGNORE_CASE
        )
        private val pPrefixRegex = Regex(
            """\bp\s*([1-9])\b""",
            RegexOption.IGNORE_CASE
        )
        private val firstPeriodWordRegex = Regex(
            """\bfirst\s+(?:hr|hrs|hour|hours|period|periods)\b""",
            RegexOption.IGNORE_CASE
        )
        private val secondPeriodWordRegex = Regex(
            """\bsecond\s+(?:hr|hrs|hour|hours|period|periods)\b""",
            RegexOption.IGNORE_CASE
        )
        private val thirdPeriodWordRegex = Regex(
            """\bthird\s+(?:hr|hrs|hour|hours|period|periods)\b""",
            RegexOption.IGNORE_CASE
        )
        private val lastPeriodWordRegex = Regex(
            """\blast\s+(?:hr|hrs|hour|hours|period|periods)\b""",
            RegexOption.IGNORE_CASE
        )
        private val explicitDurationStripRegex = Regex(
            """\bfor\s+[1-4]\s*(?:hr|hrs|hour|hours)\b""",
            RegexOption.IGNORE_CASE
        )
        private val relativeNextHoursRegex = Regex(
            """\b(?:the\s+)?(?:next|coming|upcoming|following)\s+(?:([1-4])\s+)?(?:hr|hrs|hour|hours|period|periods)\b""",
            RegexOption.IGNORE_CASE
        )
        private val firstNHoursCountedRegex = Regex(
            """\b(?:the\s+)?(?:first|1st|frst)\s+([1-9]|one|two|three|four|five|six)\s+(?:hr|hrs|hour|hours|period|periods)\b""",
            RegexOption.IGNORE_CASE
        )
        private val lastNHoursCountedRegex = Regex(
            """\b(?:the\s+)?(?:last|final)\s+([1-9]|one|two|three|four|five|six)\s+(?:hr|hrs|hour|hours|period|periods)\b""",
            RegexOption.IGNORE_CASE
        )
        private val firstSingleHourRegex = Regex(
            """\b(?:the\s+)?(?:first|1st|frst)\s+(?:hr|hrs|hour|hours|period|periods)\b""",
            RegexOption.IGNORE_CASE
        )
        private val lastSingleHourRegex = Regex(
            """\b(?:the\s+)?(?:last|final)\s+(?:hr|hrs|hour|hours|period|periods)\b""",
            RegexOption.IGNORE_CASE
        )

        private fun parseSmallCountToken(raw: String): Int? = raw.lowercase().let { tok ->
            tok.toIntOrNull() ?: when (tok) {
                "one" -> 1
                "two" -> 2
                "three" -> 3
                "four" -> 4
                "five" -> 5
                "six" -> 6
                else -> null
            }
        }

        fun extractFirstNHoursCount(text: String): Int? {
            val counted = firstNHoursCountedRegex.find(text)?.groupValues?.get(1)
            if (counted != null) return parseSmallCountToken(counted)
            // Keep bare "first hour" handled only when there isn't a second/third/etc. period list alongside it
            return null
        }

        fun extractLastNHoursCount(text: String): Int? {
            val counted = lastNHoursCountedRegex.find(text)?.groupValues?.get(1)
            if (counted != null) return parseSmallCountToken(counted)
            if (lastSingleHourRegex.containsMatchIn(text)) return 1
            return null
        }

        fun resolveEdgeNonBreakPeriods(
            count: Int,
            fromEnd: Boolean,
            daySlots: List<com.notitia.app.data.local.TimetableSlotEntity>,
            selectedElective: ElectiveOption?,
            dayKey: String
        ): List<Int> {
            val scheduledPeriods = daySlots
                .filter { slot ->
                    !slot.isBreak &&
                        slot.subjectCode != "SELF_LEARNING" &&
                        slot.subjectCode != "ADVISORY" &&
                        (slot.subjectCode != "FREE_ELECTIVE" || selectedElective == null || selectedElective.hasSlot(dayKey, slot.startPeriod))
                }
                .flatMap { slot -> (slot.startPeriod until (slot.startPeriod + slot.span)).toList() }
                .distinct()
                .sorted()
            val n = count.coerceIn(1, 9)
            return if (fromEnd) scheduledPeriods.takeLast(n) else scheduledPeriods.take(n)
        }

        fun extractRelativeNextHoursCount(text: String): Int? {
            val match = relativeNextHoursRegex.find(text) ?: return null
            return match.groupValues[1].toIntOrNull() ?: 1
        }

        fun resolveNextNonBreakPeriods(
            count: Int,
            daySlots: List<com.notitia.app.data.local.TimetableSlotEntity>,
            periodDefinitions: List<TimetablePeriodJson>,
            referenceTime: LocalTime?
        ): List<Int> {
            val breakPeriods = daySlots
                .filter { it.isBreak }
                .flatMap { s -> (s.startPeriod until (s.startPeriod + s.span)).toList() }
                .toSet()
            return periodDefinitions
                .sortedBy { it.period }
                .filter { p -> p.period !in breakPeriods }
                .filter { p ->
                    if (referenceTime == null) {
                        true
                    } else {
                        val range = TimetableClockHelper.parsePeriodRange(p.time)
                        range == null || !range.first.isBefore(referenceTime)
                    }
                }
                .take(count.coerceIn(1, 9))
                .map { it.period }
        }
        private val cancelOrdinalWordRegex = Regex(
            """\b([1-9])(?:st|nd|rd|th)\s+(?:is\s+|are\s+|stands?\s+)?(?:cancel(l)?ed|off|called\s+off|free)\b""",
            RegexOption.IGNORE_CASE
        )
        private val frstTypoRegex = Regex("""\bfrst\b""", RegexOption.IGNORE_CASE)
        private val singleDigitRegex = Regex("""[1-9]""")
        private val ordinalSubjectPrefixRegex = Regex(
            """\b(1st|2nd|3rd|4th|first|second|third|fourth)\s+(?!hr\b|hrs\b|hour\b|hours\b|period\b|periods\b|p\b|class\b|lecture\b|session\b|slot\b|tutorial\b|advisory\b)([a-z0-9]{2,20})\b""",
            RegexOption.IGNORE_CASE
        )

        fun extractSubjectOrdinalStatic(text: String): Int? {
            val match = ordinalSubjectPrefixRegex.find(text) ?: return null
            val candidateWord = match.groupValues[2]
            if (SubjectMatcher.analyze(candidateWord).subjectCodes.isEmpty()) return null
            return when (match.groupValues[1].lowercase()) {
                "1st", "first" -> 1
                "2nd", "second" -> 2
                "3rd", "third" -> 3
                "4th", "fourth" -> 4
                else -> null
            }
        }

        fun extractPeriodNumbersStatic(text: String): List<Int> {
            val normalized = frstTypoRegex.replace(text, "first")
            val cleaned = lastNHoursCountedRegex.replace(
                firstNHoursCountedRegex.replace(
                    relativeNextHoursRegex.replace(
                        explicitDurationStripRegex.replace(normalized, " "),
                        " "
                    ),
                    " "
                ),
                " "
            )
            val found = linkedSetOf<Int>()
            rangeTrailingUnitRegex.findAll(cleaned).forEach { m ->
                val start = m.groupValues[1].toIntOrNull()
                val end = m.groupValues[2].toIntOrNull()
                if (start != null && end != null && start <= end) {
                    for (p in start..end) found.add(p)
                }
            }
            rangeLeadingUnitRegex.findAll(cleaned).forEach { m ->
                val start = m.groupValues[1].toIntOrNull()
                val end = m.groupValues[2].toIntOrNull()
                if (start != null && end != null && start <= end) {
                    for (p in start..end) found.add(p)
                }
            }
            listTrailingUnitRegex.findAll(cleaned).forEach { m ->
                singleDigitRegex.findAll(m.groupValues[1]).forEach { d ->
                    d.value.toIntOrNull()?.let { found.add(it) }
                }
            }
            listLeadingUnitRegex.findAll(cleaned).forEach { m ->
                singleDigitRegex.findAll(m.groupValues[1]).forEach { d ->
                    d.value.toIntOrNull()?.let { found.add(it) }
                }
            }
            pPrefixRegex.findAll(cleaned).forEach { m ->
                m.groupValues[1].toIntOrNull()?.let { found.add(it) }
            }
            cancelOrdinalWordRegex.findAll(cleaned).forEach { m ->
                m.groupValues[1].toIntOrNull()?.let { found.add(it) }
            }
            if (firstPeriodWordRegex.containsMatchIn(cleaned)) {
                found.add(1)
            }
            if (secondPeriodWordRegex.containsMatchIn(cleaned)) {
                found.add(2)
            }
            if (thirdPeriodWordRegex.containsMatchIn(cleaned)) {
                found.add(3)
            }
            if (lastPeriodWordRegex.containsMatchIn(cleaned)) {
                found.add(9)
            }
            return found.toList()
        }

        fun isAfterDayClassesEnd(
            messageTime: LocalTime,
            todaySlots: List<com.notitia.app.data.local.TimetableSlotEntity>,
            selectedElective: ElectiveOption?,
            todayDayKey: String?,
            isTodayHoliday: Boolean,
            periodDefinitions: List<TimetablePeriodJson>
        ): Boolean {
            if (isTodayHoliday || todayDayKey == null) return true
            val bounds = periodDefinitions.mapNotNull { p ->
                TimetableClockHelper.parsePeriodRange(p.time)?.let { p.period to it.second }
            }.toMap()
            val lastActiveEnd = todaySlots
                .filter { slot ->
                    !slot.isBreak &&
                        slot.subjectCode != "SELF_LEARNING" &&
                        slot.subjectCode != "ADVISORY" &&
                        (slot.subjectCode != "FREE_ELECTIVE" || selectedElective == null || selectedElective.hasSlot(todayDayKey, slot.startPeriod))
                }
                .mapNotNull { slot ->
                    val endPeriod = (slot.startPeriod + slot.span - 1).coerceAtMost(9)
                    bounds[endPeriod]
                }
                .maxOrNull()
                ?: bounds.values.maxOrNull()
                ?: LocalTime.of(16, 50)

            return !messageTime.isBefore(lastActiveEnd)
        }

        fun dayOfWeekKey(dayOfWeek: DayOfWeek): String? = when (dayOfWeek) {
            DayOfWeek.MONDAY -> "MON"
            DayOfWeek.TUESDAY -> "TUE"
            DayOfWeek.WEDNESDAY -> "WED"
            DayOfWeek.THURSDAY -> "THU"
            DayOfWeek.FRIDAY -> "FRI"
            else -> null
        }
    }
}
