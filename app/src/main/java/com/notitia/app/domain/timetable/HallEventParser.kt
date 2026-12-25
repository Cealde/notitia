package com.notitia.app.domain.timetable

import com.notitia.app.data.timetable.TimetableHeaderMetadata
import com.notitia.app.data.timetable.TimetablePeriodJson
import java.time.LocalTime

data class HallSessionEvent(
    val hallName: String,
    val startTime: LocalTime,
    val endTime: LocalTime,
    val coveredPeriods: List<Int>,
    val isElectiveScoped: Boolean,
    val matchedElectives: List<ElectiveOption>,
    val isVenueChange: Boolean = false,
    val venueSubjectCode: String? = null,
    val isRollScoped: Boolean = false,
    val hallClause: String = "",
    val otherClauses: List<String> = emptyList()
)

object HallEventParser {

    private val hallDirectiveRegex = Regex(
        """\b(?:head\s+(?:over\s+)?to|report\s+(?:at|to)|assemble\s+(?:at|in)|gather\s+(?:at|in)|go\s+to|come\s+to|proceed\s+to|join(?:\s+the\s+session)?\s+at|conducted\s+at|scheduled\s+(?:at|in)|be\s+present\s+at|session\s+(?:at|in)|shifted\s+to|moved\s+to|changed\s+to|is\s+(?:in|at)?\s*|all\s+students\b[^.\n]{0,60}\b(?:at|to))\b""",
        RegexOption.IGNORE_CASE
    )

    private val hallMoveVerbRegex = Regex(
        """\b(?:head\s+(?:over\s+)?to|report\s+(?:at|to)|assemble\s+(?:at|in)|gather\s+(?:at|in)|go\s+to|come\s+to|proceed\s+to|join(?:\s+the\s+session)?\s+at|conducted\s+at|scheduled\s+(?:at|in)|be\s+present\s+at|session\s+(?:at|in)|shifted\s+to|moved\s+to|changed\s+to|all\s+students\b[^.\n]{0,60}\b(?:at|to))\b""",
        RegexOption.IGNORE_CASE
    )

    private val allStudentsRegex = Regex(
        """\b(?:all\s+(?:s4\s+)?(?:cse\s+)?students|all\s+batches|everyone|entire\s+(?:class|batch)|every\s+student|all\s+the\s+students)\b""",
        RegexOption.IGNORE_CASE
    )

    private val timeRangeRegex = Regex(
        """\b(?:from\s+)?(\d{1,2}(?:[:.]\d{2})?(?:\s*(?:am|pm))?)\s*(?:to|-|–)\s*(\d{1,2}(?:[:.]\d{2})?(?:\s*(?:am|pm))?)\b""",
        RegexOption.IGNORE_CASE
    )

    private val singleClockRegex = Regex(
        """\b(?:at|from|by)\s+(\d{1,2}(?:[:.]\d{2})?(?:\s*(?:am|pm))?)\b|\b(\d{1,2}(?:[:.]\d{2})?\s*(?:am|pm))\b""",
        RegexOption.IGNORE_CASE
    )

    private val durationHoursRegex = Regex(
        """\bfor\s+([1-4])\s*(?:hr|hrs|hour|hours)\b""",
        RegexOption.IGNORE_CASE
    )

    private val batchFilterRegex = Regex(
        """\bonly\s+(?:for\s+)?(?:s4\s+)?cse\s+([abcd](?:\s*(?:,|&|and)\s*[abcd])*)\b""",
        RegexOption.IGNORE_CASE
    )

    private val cancelOrUnavailableRegex = Regex(
        """\b(?:is\s+not\s+available|not\s+available|unavailable|cancel(l)?ed)\b""",
        RegexOption.IGNORE_CASE
    )

    private val clauseSplitRegex = Regex(
        """(?:\r?\n|;|,|(?<!\bno)(?<!\bdr)(?<!\bmr)(?<!\bms)(?<!\bmrs)(?<!\bprof)(?<!\d)\.(?!\d))""",
        RegexOption.IGNORE_CASE
    )

    private val afterMeetClauseRegex = Regex(
        """\b(?:meet|see|visit)\s+""",
        RegexOption.IGNORE_CASE
    )

    private val nonRollSubsetExclusion = Regex(
        """(?:\b(?:following|these|absent|missed)\s+students\b|\bmissed\s+(?:class\s+test|exam|quiz|viva|eval)\b|\b(?:group|team)\s*[a-z]?\d+\b|\b(?:1st|first)\s+year\s+students\b|\bs[1235678]\s+students\b)""",
        RegexOption.IGNORE_CASE
    )

    private val rollRangePrefixRegex = Regex(
        """(?:roll\s*(?:no\.?|nos\.?|number|numbers)?|r\.?\s*no\.?)\s*$""",
        RegexOption.IGNORE_CASE
    )

    fun parseHallSession(
        text: String,
        selectedElective: ElectiveOption? = null,
        activeBatchId: String = "B",
        periodDefinitions: List<TimetablePeriodJson> = TimetableHeaderMetadata.defaultPeriods(),
        ignoreElectiveDemographicFilter: Boolean = false,
        userRollNumber: Int? = null,
        ignoreRollNumberFilter: Boolean = false,
        referenceTime: LocalTime? = null
    ): HallSessionEvent? {
        if (text.isBlank()) return null
        val wholeHallName = RoomExtractor.extractHallName(text) ?: return null

        val rawClauses = clauseSplitRegex.split(text)
            .map { it.trim() }
            .filter { it.isNotBlank() }

        val hallClauseIndex = rawClauses.indexOfFirst { c ->
            RoomExtractor.extractHallName(c) != null && !cancelOrUnavailableRegex.containsMatchIn(c)
        }.takeIf { it >= 0 } ?: run {
            if (cancelOrUnavailableRegex.containsMatchIn(text)) return null
            0
        }
        val hallClause = rawClauses.getOrElse(hallClauseIndex) { text }
        val otherClauses = rawClauses.filterIndexed { i, _ -> i != hallClauseIndex }
        val hallName = RoomExtractor.extractHallName(hallClause) ?: wholeHallName

        // Abort if the hall clause itself is cancelled/unavailable
        if (cancelOrUnavailableRegex.containsMatchIn(hallClause)) return null

        val hallClauseAnalysis = SubjectMatcher.analyze(hallClause, mappedSubjectCode = null, selectedElective = selectedElective)
        val hasSubjectInHallClause = hallClauseAnalysis.subjectCodes.isNotEmpty()
        val hasVerbDirective = hallMoveVerbRegex.containsMatchIn(hallClause) ||
            (hasSubjectInHallClause && hallDirectiveRegex.containsMatchIn(hallClause)) ||
            (rawClauses.size == 1 && hallDirectiveRegex.containsMatchIn(text))
        if (!hasVerbDirective) return null

        // Only evaluate roll targeting on the hall clause itself so "come to acharya hall at 2:10, meet deepthi miss afterwards roll no 10-20"
        // doesn't mistakenly restrict the hall session to roll 10-20.
        val hallClauseRollEval = RollNumberMatcher.evaluate(hallClause, activeBatchId, userRollNumber)
        if (hallClauseRollEval.isAttendanceChatter) return null
        val isRollScoped = hallClauseRollEval.hasRollTargeting
        if (isRollScoped) {
            if (!ignoreRollNumberFilter && !hallClauseRollEval.matchesUser) {
                return null
            }
        } else {
            val hasExplicitAllStudents = allStudentsRegex.containsMatchIn(hallClause) ||
                allStudentsRegex.containsMatchIn(text)
            if (!hasExplicitAllStudents && nonRollSubsetExclusion.containsMatchIn(hallClause)) {
                return null
            }
        }
        val hasExplicitAllStudents = allStudentsRegex.containsMatchIn(hallClause) ||
            allStudentsRegex.containsMatchIn(text)

        // Batch-specific filter like "only for CSE A & C"
        batchFilterRegex.find(text)?.let { m ->
            val mentionedBatches = Regex("""[abcd]""", RegexOption.IGNORE_CASE)
                .findAll(m.groupValues[1])
                .map { it.value.uppercase() }
                .toSet()
            if (mentionedBatches.isNotEmpty() && activeBatchId.uppercase() !in mentionedBatches) {
                return null
            }
        }

        // Demographic / multi-elective check
        val fullAnalysis = SubjectMatcher.analyze(text, mappedSubjectCode = null, selectedElective = selectedElective)
        val matchedElectives = hallClauseAnalysis.matchedElectiveOptions.ifEmpty {
            if (otherClauses.isEmpty()) fullAnalysis.matchedElectiveOptions else emptyList()
        }
        val isElectiveScoped = matchedElectives.isNotEmpty()
        if (isElectiveScoped && !hasExplicitAllStudents && !ignoreElectiveDemographicFilter) {
            if (selectedElective == null) return null
            val userIncluded = matchedElectives.any {
                it.id == selectedElective.id || it.code.equals(selectedElective.code, ignoreCase = true)
            }
            if (!userIncluded) return null
        }

        // Determine if this is a subject venue change ("OS class moved to Acharya Hall") vs all-student hall takeover
        val hallClauseHasMeetAfterwards = afterMeetClauseRegex.containsMatchIn(hallClause)
        val nonElectiveHallSubjects = hallClauseAnalysis.subjectCodes.filter { it != "FREE_ELECTIVE" }
        val isVenueChange = !hasExplicitAllStudents &&
            !hallClauseHasMeetAfterwards &&
            !isRollScoped &&
            (nonElectiveHallSubjects.isNotEmpty() || (isElectiveScoped && matchedElectives.size == 1 && !Regex("""\b(?:everyone|all\s+students)\b""", RegexOption.IGNORE_CASE).containsMatchIn(hallClause)))
        val venueSubjectCode = if (isVenueChange) {
            nonElectiveHallSubjects.firstOrNull() ?: hallClauseAnalysis.subjectCodes.firstOrNull()
        } else {
            null
        }

        val explicitDurationHours = durationHoursRegex.find(hallClause)?.groupValues?.get(1)?.toIntOrNull()
            ?: durationHoursRegex.find(text)?.groupValues?.get(1)?.toIntOrNull()

        var startTime: LocalTime? = null
        var endTime: LocalTime? = null

        val rangeMatch = findValidTimeRange(hallClause) ?: if (otherClauses.none { afterMeetClauseRegex.containsMatchIn(it) }) findValidTimeRange(text) else null
        if (rangeMatch != null) {
            startTime = rangeMatch.first
            endTime = rangeMatch.second
        }

        if (startTime == null || endTime == null) {
            val clockMatch = singleClockRegex.find(hallClause)
                ?: if (otherClauses.isEmpty()) singleClockRegex.find(text) else null
            val rawClock = clockMatch?.let { it.groupValues[1].ifBlank { it.groupValues[2] } }
            val single = rawClock?.let { parseClockFlexibleAllowBareHour(it) }
            if (single != null) {
                startTime = single
                val matchingPeriod = TimetableClockHelper.periodAtClockTime(single, periodDefinitions)
                if (explicitDurationHours != null && matchingPeriod != null) {
                    val endP = (matchingPeriod + explicitDurationHours - 1).coerceAtMost(9)
                    endTime = periodDefinitions.firstOrNull { it.period == endP }
                        ?.let { TimetableClockHelper.parsePeriodRange(it.time)?.second }
                        ?: single.plusHours(explicitDurationHours.toLong())
                } else {
                    val periodEnd = matchingPeriod?.let { p ->
                        periodDefinitions.firstOrNull { it.period == p }
                            ?.let { TimetableClockHelper.parsePeriodRange(it.time)?.second }
                    }
                    endTime = periodEnd?.takeIf { it.isAfter(single) } ?: single.plusMinutes(50)
                }
            }
        }

        if (startTime == null || endTime == null) {
            val periodNums = TimetableCancellationEngine.extractPeriodNumbersStatic(hallClause)
                .ifEmpty { TimetableCancellationEngine.extractPeriodNumbersStatic(text) }
            if (periodNums.isNotEmpty()) {
                val minP = periodNums.min()
                val maxP = if (explicitDurationHours != null && periodNums.size == 1) {
                    (minP + explicitDurationHours - 1).coerceAtMost(9)
                } else {
                    periodNums.max()
                }
                startTime = periodDefinitions.firstOrNull { it.period == minP }
                    ?.let { TimetableClockHelper.parsePeriodRange(it.time)?.first }
                endTime = periodDefinitions.firstOrNull { it.period == maxP }
                    ?.let { TimetableClockHelper.parsePeriodRange(it.time)?.second }
            }
        }

        // Unspecified clock/period with explicit duration ("Roll no 20-50 come to Acharya Hall for 2 hours")
        // OR unspecified time in a multi-clause message ("come to amriteshwari hall, deepthi miss's class is cancelled")
        if ((startTime == null || endTime == null) && (explicitDurationHours != null || (referenceTime != null && otherClauses.isNotEmpty()))) {
            val dur = (explicitDurationHours ?: 1).coerceIn(1, 4)
            val anchorPeriod = pickCurrentOrNextPeriod(referenceTime, periodDefinitions)
            val endPeriod = (anchorPeriod + dur - 1).coerceAtMost(9)
            startTime = periodDefinitions.firstOrNull { it.period == anchorPeriod }
                ?.let { TimetableClockHelper.parsePeriodRange(it.time)?.first }
            endTime = periodDefinitions.firstOrNull { it.period == endPeriod }
                ?.let { TimetableClockHelper.parsePeriodRange(it.time)?.second }
        }

        val resolvedStart = startTime ?: return null
        val resolvedEnd = endTime ?: return null

        val overlappingPeriods = periodDefinitions.mapNotNull { p ->
            val (ps, pe) = TimetableClockHelper.parsePeriodRange(p.time) ?: return@mapNotNull null
            if (pe.isAfter(resolvedStart) && ps.isBefore(resolvedEnd)) p.period else null
        }

        if (overlappingPeriods.isEmpty()) return null

        return HallSessionEvent(
            hallName = hallName,
            startTime = resolvedStart,
            endTime = resolvedEnd,
            coveredPeriods = overlappingPeriods,
            isElectiveScoped = isElectiveScoped,
            matchedElectives = matchedElectives,
            isVenueChange = isVenueChange,
            venueSubjectCode = venueSubjectCode,
            isRollScoped = isRollScoped,
            hallClause = hallClause,
            otherClauses = otherClauses
        )
    }

    private fun findValidTimeRange(text: String): Pair<LocalTime, LocalTime>? {
        val m = timeRangeRegex.findAll(text).firstOrNull { match ->
            val before = text.substring(0, match.range.first)
            if (rollRangePrefixRegex.containsMatchIn(before)) {
                false
            } else {
                val s = parseClockFlexibleAllowBareHour(match.groupValues[1])
                val e = parseClockFlexibleAllowBareHour(match.groupValues[2])
                s != null && e != null && e.isAfter(s)
            }
        } ?: return null
        val s = parseClockFlexibleAllowBareHour(m.groupValues[1]) ?: return null
        val e = parseClockFlexibleAllowBareHour(m.groupValues[2]) ?: return null
        return if (e.isAfter(s)) s to e else null
    }

    fun pickCurrentOrNextPeriod(
        referenceTime: LocalTime?,
        periodDefinitions: List<TimetablePeriodJson>
    ): Int {
        if (referenceTime == null) return periodDefinitions.firstOrNull()?.period ?: 1
        TimetableClockHelper.periodAtClockTime(referenceTime, periodDefinitions)?.let { return it }
        val next = periodDefinitions.firstOrNull { p ->
            val (ps, _) = TimetableClockHelper.parsePeriodRange(p.time) ?: return@firstOrNull false
            ps.isAfter(referenceTime)
        }
        return next?.period ?: periodDefinitions.firstOrNull()?.period ?: 1
    }

    private fun parseClockFlexibleAllowBareHour(token: String): LocalTime? {
        TimetableClockHelper.parseFlexibleClockTime(token)?.let { return it }
        val lower = token.trim().lowercase()
        val isAm = lower.endsWith("am")
        val isPm = lower.endsWith("pm")
        val bare = lower.removeSuffix("am").removeSuffix("pm").trim().toIntOrNull() ?: return null
        if (bare !in 1..23) return null
        val hour24 = when {
            isAm -> if (bare == 12) 0 else bare
            isPm -> if (bare in 1..11) bare + 12 else bare
            bare in 1..7 -> bare + 12
            else -> bare
        }
        return if (hour24 in 0..23) LocalTime.of(hour24, 0) else null
    }
}
