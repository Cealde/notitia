package com.notitia.app.domain.timetable

import com.notitia.app.data.local.TimetableSlotEntity
import com.notitia.app.data.timetable.TimetablePeriodJson
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

data class LiveScheduleProgress(
    val activeSlotId: Long? = null,
    val activePeriodNumbers: Set<Int> = emptySet(),
    val headline: String = "",
    val nextHourLabel: String = "",
    val progressFraction: Float = 0f,
    val minutesRemaining: Int = 0,
    val windowEndTime: LocalTime? = null,
    val isHoliday: Boolean = false,
    val isHallEvent: Boolean = false,
    val isShortBreak: Boolean = false,
    val currentRoom: String? = null,
    val roomGuidanceText: String? = null,
    val roomGuidanceLabel: String? = null
)

object TimetableClockHelper {

    private val timeFmt = DateTimeFormatter.ofPattern("h:mm a")

    fun parsePeriodRange(rangeText: String): Pair<LocalTime, LocalTime>? {
        val parts = rangeText.split('-').map { it.trim() }
        if (parts.size != 2) return null
        val start = parseClockToken(parts[0]) ?: return null
        val end = parseClockToken(parts[1]) ?: return null
        return start to end
    }

    private fun parseClockToken(token: String): LocalTime? = parseFlexibleClockTime(token)

    fun parseFlexibleClockTime(token: String): LocalTime? {
        val lower = token.trim().lowercase()
        val isAm = lower.endsWith("am")
        val isPm = lower.endsWith("pm")
        val stripped = lower.removeSuffix("am").removeSuffix("pm").trim()
        val clean = stripped.replace(':', '.')
        val segments = clean.split('.')
        val rawHour: Int
        val min: Int
        if (segments.size == 2) {
            rawHour = segments[0].toIntOrNull() ?: return null
            min = segments[1].toIntOrNull() ?: return null
        } else if (segments.size == 1 && (isAm || isPm)) {
            rawHour = segments[0].toIntOrNull() ?: return null
            min = 0
        } else {
            return null
        }
        if (min !in 0..59) return null
        val hour24 = when {
            isAm -> if (rawHour == 12) 0 else rawHour
            isPm -> if (rawHour in 1..11) rawHour + 12 else rawHour
            rawHour in 1..7 -> rawHour + 12
            else -> rawHour
        }
        if (hour24 !in 0..23) return null
        return LocalTime.of(hour24, min)
    }

    fun periodsAtOrAfter(cutoff: LocalTime, periods: List<TimetablePeriodJson>): List<Int> {
        return periods.mapNotNull { p ->
            val (start, _) = parsePeriodRange(p.time) ?: return@mapNotNull null
            if (!start.isBefore(cutoff)) p.period else null
        }
    }

    fun periodsUntil(cutoff: LocalTime, periods: List<TimetablePeriodJson>): List<Int> {
        return periods.mapNotNull { p ->
            val (_, end) = parsePeriodRange(p.time) ?: return@mapNotNull null
            if (!end.isAfter(cutoff)) p.period else null
        }
    }

    fun periodsInTimeRange(
        startInclusive: LocalTime,
        endInclusive: LocalTime,
        periods: List<TimetablePeriodJson>
    ): List<Int> {
        val exact = periods.mapNotNull { p ->
            val (s, e) = parsePeriodRange(p.time) ?: return@mapNotNull null
            if (!s.isBefore(startInclusive) && !e.isAfter(endInclusive)) p.period else null
        }
        if (exact.isNotEmpty()) return exact

        // If the requested range overlaps a shifted window (e.g. "1:30 - 2:20" vs P6 "1:20 - 2:10"),
        // pick the period(s) with substantial overlap (>= 20 mins or single best match).
        val overlaps = periods.mapNotNull { p ->
            val (s, e) = parsePeriodRange(p.time) ?: return@mapNotNull null
            val overlapStart = if (s.isAfter(startInclusive)) s else startInclusive
            val overlapEnd = if (e.isBefore(endInclusive)) e else endInclusive
            val mins = Duration.between(overlapStart, overlapEnd).toMinutes()
            if (mins > 0) p.period to mins else null
        }
        val strong = overlaps.filter { it.second >= 25 }.map { it.first }
        if (strong.isNotEmpty()) return strong
        return overlaps.maxByOrNull { it.second }?.let { listOf(it.first) } ?: emptyList()
    }

    fun periodAtClockTime(
        clock: LocalTime,
        periods: List<TimetablePeriodJson>
    ): Int? {
        return periods.firstOrNull { p ->
            val (s, e) = parsePeriodRange(p.time) ?: return@firstOrNull false
            !clock.isBefore(s) && clock.isBefore(e)
        }?.period
    }

    fun computeLiveProgress(
        todayDate: LocalDate,
        nowTime: LocalTime,
        periods: List<TimetablePeriodJson>,
        todaySlots: List<TimetableSlotEntity>,
        selectedElective: ElectiveOption?,
        todayDayKey: String?,
        overriddenDates: Set<String> = emptySet(),
        addedHolidays: Map<String, String> = emptyMap(),
        defaultRoom: String = "S-102",
        activeCancelledPeriods: Set<Int> = emptySet(),
        activeHallEventsToday: List<HallSessionEvent> = emptyList()
    ): LiveScheduleProgress {
        val holiday = AcademicCalendar.getHoliday(todayDate, overriddenDates, addedHolidays)
        if (holiday != null) {
            return LiveScheduleProgress(
                headline = "Holiday · ${holiday.title}",
                nextHourLabel = "No classes scheduled today",
                progressFraction = 1f,
                isHoliday = true
            )
        }

        val periodBounds = periods.mapNotNull { p ->
            parsePeriodRange(p.time)?.let { (s, e) -> p.period to (s to e) }
        }.toMap()

        val sortedSlots = todaySlots.sortedBy { it.startPeriod }
        val slotWindows = sortedSlots.mapNotNull { slot ->
            val start = periodBounds[slot.startPeriod]?.first ?: return@mapNotNull null
            val endPeriod = (slot.startPeriod + slot.span - 1).coerceAtMost(9)
            val end = periodBounds[endPeriod]?.second ?: return@mapNotNull null
            Triple(slot, start, end)
        }

        // Ongoing all-class / demographic-matched hall event replaces the normal class progress bar
        val activeHall = activeHallEventsToday.firstOrNull { ev ->
            !nowTime.isBefore(ev.startTime) && nowTime.isBefore(ev.endTime)
        }
        if (activeHall != null) {
            val totalSecs = Duration.between(activeHall.startTime, activeHall.endTime).seconds.coerceAtLeast(1L)
            val elapsedSecs = Duration.between(activeHall.startTime, nowTime).seconds.coerceIn(0L, totalSecs)
            val remMins = ((totalSecs - elapsedSecs + 59) / 60).toInt()
            val fraction = (elapsedSecs.toFloat() / totalSecs.toFloat()).coerceIn(0f, 1f)
            val nextEntryAfterHall = if (todayDayKey != null) {
                slotWindows.firstOrNull { (slot, s, _) ->
                    !s.isBefore(activeHall.endTime) && slot.startPeriod !in activeHall.coveredPeriods
                }
            } else {
                null
            }
            val nextLabel = if (nextEntryAfterHall != null && todayDayKey != null) {
                val (nextSlot, nextStart, _) = nextEntryAfterHall
                val minsUntilNext = ((Duration.between(nowTime, nextStart).seconds + 59) / 60).toInt()
                "Ends ${activeHall.endTime.format(timeFmt)} · Next: P${nextSlot.startPeriod} ${resolveSlotDisplay(nextSlot, selectedElective, todayDayKey)} in ${minsUntilNext}m"
            } else {
                "Hall session until ${activeHall.endTime.format(timeFmt)}"
            }
            return LiveScheduleProgress(
                activePeriodNumbers = activeHall.coveredPeriods.toSet(),
                headline = "${activeHall.hallName} (${activeHall.startTime.format(timeFmt)} – ${activeHall.endTime.format(timeFmt)})",
                nextHourLabel = nextLabel,
                progressFraction = fraction,
                minutesRemaining = remMins,
                windowEndTime = activeHall.endTime,
                isHallEvent = true,
                currentRoom = activeHall.hallName,
                roomGuidanceText = RoomExtractor.formatGuidanceText(activeHall.hallName),
                roomGuidanceLabel = if (activeHall.isElectiveScoped && activeHall.matchedElectives.isNotEmpty()) {
                    "Scheduled hall session · ${activeHall.matchedElectives.joinToString(", ") { it.code }}"
                } else {
                    "Scheduled hall session · All classes paused"
                }
            )
        }

        if (todayDayKey == null || todaySlots.isEmpty() || periods.isEmpty()) {
            return LiveScheduleProgress(
                headline = "No classes today",
                nextHourLabel = "Enjoy your day off",
                progressFraction = 0f
            )
        }

        if (slotWindows.isEmpty()) {
            return LiveScheduleProgress(headline = "Schedule unavailable")
        }

        val firstStart = slotWindows.first().second
        val lastEnd = slotWindows.last().third

        // Check if currently inside a slot
        val currentEntry = slotWindows.firstOrNull { (_, s, e) ->
            !nowTime.isBefore(s) && nowTime.isBefore(e)
        }

        if (currentEntry != null) {
            val (slot, start, end) = currentEntry
            val totalSecs = Duration.between(start, end).seconds.coerceAtLeast(1L)
            val elapsedSecs = Duration.between(start, nowTime).seconds.coerceIn(0L, totalSecs)
            val remMins = ((totalSecs - elapsedSecs + 59) / 60).toInt()
            val fraction = (elapsedSecs.toFloat() / totalSecs.toFloat()).coerceIn(0f, 1f)

            val slotDisplayName = resolveSlotDisplay(slot, selectedElective, todayDayKey)
            val slotGuidanceName = resolveSlotGuidanceDisplay(slot, selectedElective, todayDayKey)
            val nextEntry = slotWindows.firstOrNull { (_, s, _) -> !s.isBefore(end) }
            val nextLabel = if (nextEntry != null) {
                val (nextSlot, nextStart, _) = nextEntry
                val minsUntilNext = ((Duration.between(nowTime, nextStart).seconds + 59) / 60).toInt()
                "Next: P${nextSlot.startPeriod} · ${resolveSlotDisplay(nextSlot, selectedElective, todayDayKey)} in ${minsUntilNext}m (${nextStart.format(timeFmt)})"
            } else {
                "Next: Done for the day"
            }

            val isCurrentCancelled = slot.subjectCode != "HALL" &&
                (slot.startPeriod until (slot.startPeriod + slot.span)).any { it in activeCancelledPeriods }
            val currentEffectiveRoom = if (!isCurrentCancelled) {
                resolveEffectiveRoom(slot, selectedElective, todayDayKey, defaultRoom)
            } else {
                null
            }
            val nextClassGuidance = findNextClassRoom(slotWindows, end, selectedElective, todayDayKey, defaultRoom, activeCancelledPeriods)
                ?.let { (nextSlot, r) -> "Up next · ${resolveSlotGuidanceDisplay(nextSlot, selectedElective, todayDayKey)}" to r }
            val isExplicitFreeOverride = slot.id < 0L && slot.subjectCode in setOf("SELF_LEARNING", "TUTORIAL", "ADVISORY") && slot.room.isNotBlank()
            val preferNextAfterHalf = fraction >= 0.5f && slot.subjectCode != "HALL" && !isExplicitFreeOverride
            val guidanceSlotAndRoom = when {
                preferNextAfterHalf && nextClassGuidance != null -> nextClassGuidance
                currentEffectiveRoom != null -> slotGuidanceName to currentEffectiveRoom
                else -> nextClassGuidance
            }
            val guidanceText = guidanceSlotAndRoom?.second?.let { RoomExtractor.formatGuidanceText(it) }
            val guidanceLabel = when {
                preferNextAfterHalf && nextClassGuidance != null -> nextClassGuidance.first
                currentEffectiveRoom != null -> "Current class · $slotGuidanceName"
                guidanceSlotAndRoom != null -> guidanceSlotAndRoom.first
                else -> null
            }

            return LiveScheduleProgress(
                activeSlotId = slot.id,
                activePeriodNumbers = (slot.startPeriod until (slot.startPeriod + slot.span)).toSet(),
                headline = "Now: $slotDisplayName (${start.format(timeFmt)} – ${end.format(timeFmt)})",
                nextHourLabel = nextLabel,
                progressFraction = fraction,
                minutesRemaining = remMins,
                windowEndTime = end,
                currentRoom = guidanceSlotAndRoom?.second,
                roomGuidanceText = guidanceText,
                roomGuidanceLabel = guidanceLabel
            )
        }

        // Before first class
        if (nowTime.isBefore(firstStart)) {
            val (firstSlot, s, _) = slotWindows.first()
            val firstRoom = findNextClassRoom(slotWindows, LocalTime.MIN, selectedElective, todayDayKey, defaultRoom, activeCancelledPeriods)
            return LiveScheduleProgress(
                headline = "Classes haven't started yet",
                nextHourLabel = "Next: P${firstSlot.startPeriod} · ${resolveSlotDisplay(firstSlot, selectedElective, todayDayKey)} (${s.format(timeFmt)})",
                progressFraction = 0f,
                currentRoom = firstRoom?.second,
                roomGuidanceText = firstRoom?.second?.let { RoomExtractor.formatGuidanceText(it) },
                roomGuidanceLabel = firstRoom?.let { "First class · ${resolveSlotGuidanceDisplay(it.first, selectedElective, todayDayKey)}" }
            )
        }

        // Short break gap between periods (e.g. 10:40-10:50 or 3:00-3:10)
        val upcoming = slotWindows.firstOrNull { (_, s, _) -> s.isAfter(nowTime) }
        if (upcoming != null && nowTime.isBefore(lastEnd)) {
            val prev = slotWindows.lastOrNull { (_, _, e) -> !e.isAfter(nowTime) }
            val gapStart = prev?.third ?: firstStart
            val gapEnd = upcoming.second
            val totalSecs = Duration.between(gapStart, gapEnd).seconds.coerceAtLeast(1L)
            val elapsedSecs = Duration.between(gapStart, nowTime).seconds.coerceIn(0L, totalSecs)
            val remMins = ((totalSecs - elapsedSecs + 59) / 60).toInt()
            val gapTotalMins = Duration.between(gapStart, gapEnd).toMinutes()
            val headlineText = if (gapTotalMins in 1L..15L) {
                "${gapTotalMins} min Break (${gapStart.format(timeFmt)} – ${gapEnd.format(timeFmt)})"
            } else {
                "Break (${gapStart.format(timeFmt)} – ${gapEnd.format(timeFmt)})"
            }
            val nextRoom = findNextClassRoom(slotWindows, nowTime, selectedElective, todayDayKey, defaultRoom, activeCancelledPeriods)
            return LiveScheduleProgress(
                headline = headlineText,
                nextHourLabel = "Next: P${upcoming.first.startPeriod} · ${resolveSlotDisplay(upcoming.first, selectedElective, todayDayKey)} in ${remMins}m (${gapEnd.format(timeFmt)})",
                progressFraction = (elapsedSecs.toFloat() / totalSecs.toFloat()).coerceIn(0f, 1f),
                minutesRemaining = remMins,
                windowEndTime = gapEnd,
                isShortBreak = true,
                currentRoom = nextRoom?.second,
                roomGuidanceText = nextRoom?.second?.let { RoomExtractor.formatGuidanceText(it) },
                roomGuidanceLabel = nextRoom?.let { "Up next · ${resolveSlotGuidanceDisplay(it.first, selectedElective, todayDayKey)}" }
            )
        }

        return LiveScheduleProgress(
            headline = "Classes finished for today",
            nextHourLabel = "Last period ended at ${lastEnd.format(timeFmt)}",
            progressFraction = 1f
        )
    }

    private fun findNextClassRoom(
        slotWindows: List<Triple<TimetableSlotEntity, LocalTime, LocalTime>>,
        atOrAfter: LocalTime,
        selectedElective: ElectiveOption?,
        dayKey: String,
        defaultRoom: String,
        activeCancelledPeriods: Set<Int>
    ): Pair<TimetableSlotEntity, String>? {
        for ((slot, s, _) in slotWindows) {
            if (s.isBefore(atOrAfter)) continue
            val isCancelled = (slot.startPeriod until (slot.startPeriod + slot.span)).any { it in activeCancelledPeriods }
            if (isCancelled) continue
            val room = resolveEffectiveRoom(slot, selectedElective, dayKey, defaultRoom)
            if (!room.isNullOrBlank()) return slot to room
        }
        return null
    }

    fun resolveEffectiveRoom(
        slot: TimetableSlotEntity,
        selectedElective: ElectiveOption?,
        dayKey: String,
        defaultRoom: String
    ): String? {
        if (slot.isBreak) return null
        if (slot.subjectCode == "SELF_LEARNING") {
            return if (slot.id < 0L && slot.room.isNotBlank()) slot.room.trim() else null
        }
        if (slot.subjectCode == "ADVISORY" && slot.id > 0L) return null
        if (slot.subjectCode == "TUTORIAL" && slot.id > 0L) return null
        if (slot.subjectCode == "FREE_ELECTIVE" && selectedElective != null) {
            return if (slot.id < 0L || selectedElective.hasSlot(dayKey, slot.startPeriod)) {
                slot.room.ifBlank { selectedElective.room }
            } else {
                null
            }
        }
        if (slot.room.isNotBlank()) return slot.room.trim()
        if (SubjectMatcher.isRegularTheorySubject(slot) || (slot.subjectCode in setOf("TUTORIAL", "ADVISORY") && slot.id < 0L)) {
            return defaultRoom.takeIf { it.isNotBlank() }
        }
        return null
    }

    fun resolveSlotGuidanceDisplay(
        slot: TimetableSlotEntity,
        selectedElective: ElectiveOption?,
        dayKey: String
    ): String {
        val rawTitle = when {
            slot.isBreak -> return "Lunch Break"
            slot.subjectCode == "HALL" -> return slot.title.trim().ifBlank { slot.room.ifBlank { "Hall Session" } }
            slot.subjectCode == "SELF_LEARNING" -> {
                if (slot.id < 0L && slot.room.isNotBlank()) return "Free Hour (${slot.room})"
                return "Free (Self Learning)"
            }
            slot.subjectCode == "ADVISORY" && slot.id > 0L -> return "Free (Advisory)"
            slot.subjectCode == "TUTORIAL" && slot.id > 0L -> return "Free (Tutorial)"
            slot.subjectCode == "FREE_ELECTIVE" && selectedElective != null -> {
                if (slot.id < 0L || selectedElective.hasSlot(dayKey, slot.startPeriod)) {
                    selectedElective.shortTitle
                } else {
                    return "Free (No ${selectedElective.shortTitle})"
                }
            }
            else -> {
                val t = slot.title.trim()
                val looksLikeCode = Regex("""^(?:2[234][A-Z]{3}\d{3}|[A-Z]{2,5}\d{3})$""", RegexOption.IGNORE_CASE).matches(t)
                if (t.isBlank() || looksLikeCode || t.equals(slot.subjectCode, ignoreCase = true)) {
                    SubjectMatcher.shortSubjectNames[slot.subjectCode] ?: t.ifBlank { slot.subjectCode }
                } else {
                    t
                }
            }
        }
        val cleanTitle = rawTitle
            .replace(Regex("""\s*\((?:Theory|Lab)\)\s*$""", RegexOption.IGNORE_CASE), "")
            .trim()
        val isLab = SubjectMatcher.isSlotLab(slot)
        val isTheory = !isLab && (slot.subjectCode == "FREE_ELECTIVE" || SubjectMatcher.isRegularTheorySubject(slot))
        return when {
            isLab -> if (cleanTitle.contains("lab", ignoreCase = true)) cleanTitle else "$cleanTitle (Lab)"
            isTheory -> "$cleanTitle (Theory)"
            else -> cleanTitle
        }
    }

    private fun resolveSlotDisplay(
        slot: TimetableSlotEntity,
        selectedElective: ElectiveOption?,
        dayKey: String
    ): String {
        return resolveSlotGuidanceDisplay(slot, selectedElective, dayKey)
    }
}
