package com.notitia.app.domain.timetable

import com.notitia.app.data.local.DateSlotOverrideEntity
import com.notitia.app.data.local.TimetableSlotEntity

data class ResolvedTimetableSlot(
    val slot: TimetableSlotEntity,
    val isLab: Boolean,
    val isTheory: Boolean,
    val isReplaced: Boolean = false,
    val isMovedOverride: Boolean = false,
    val isRelocated: Boolean = false,
    val replacedNonFreeSlot: Boolean = false,
    val replacementMessageId: Long? = null
)

object TimetableOverrideResolver {

    fun resolveDaySlots(
        baseSlots: List<TimetableSlotEntity>,
        overrides: List<DateSlotOverrideEntity>,
        dayKey: String
    ): List<ResolvedTimetableSlot> {
        val periodSlots = arrayOfNulls<ResolvedTimetableSlot>(10)
        val baseBlockIndex = IntArray(10) { -1 }

        for ((index, slot) in baseSlots.withIndex()) {
            val lab = SubjectMatcher.isSlotLab(slot)
            val theory = SubjectMatcher.isRegularTheorySubject(slot)
            val end = (slot.startPeriod + slot.span).coerceAtMost(10)
            for (p in slot.startPeriod.coerceAtLeast(1) until end) {
                periodSlots[p] = ResolvedTimetableSlot(
                    slot = slot,
                    isLab = lab,
                    isTheory = theory,
                    isReplaced = false,
                    isMovedOverride = false,
                    replacementMessageId = null
                )
                baseBlockIndex[p] = index
            }
        }

        for (ovr in overrides) {
            if (ovr.periodNumber !in 1..9) continue
            val prevResolved = periodSlots[ovr.periodNumber]
            val prevSlot = prevResolved?.slot
            val wasNonFreeSlot = prevResolved != null && prevSlot != null && !prevSlot.isBreak &&
                prevSlot.subjectCode !in setOf("SELF_LEARNING", "TUTORIAL", "ADVISORY", "LB", "FREE")
            val isMovedBreak = ovr.subjectCode == "LB"
            val slotEntity = TimetableSlotEntity(
                id = if (ovr.id > 0L) -ovr.id else -(ovr.periodNumber.toLong() + 10_000L),
                dayOfWeek = dayKey,
                startPeriod = ovr.periodNumber,
                span = 1,
                subjectCode = ovr.subjectCode,
                title = ovr.title,
                room = ovr.room,
                colorHex = ovr.colorHex,
                isBreak = isMovedBreak
            )
            val lab = if (ovr.subjectCode == "HALL" || isMovedBreak) false else (ovr.isLabOverride ?: SubjectMatcher.isSlotLab(slotEntity))
            val theory = when {
                ovr.subjectCode == "HALL" || isMovedBreak -> false
                ovr.isLabOverride == false -> true
                ovr.isLabOverride == true -> false
                else -> !lab && (ovr.subjectCode == "ADVISORY" || SubjectMatcher.isRegularTheorySubject(slotEntity))
            }
            val isVenueRelocated = prevSlot != null &&
                !prevSlot.isBreak &&
                !ovr.isMoved &&
                prevSlot.subjectCode == ovr.subjectCode &&
                ovr.room.isNotBlank() &&
                !prevSlot.room.equals(ovr.room, ignoreCase = true)
            periodSlots[ovr.periodNumber] = ResolvedTimetableSlot(
                slot = slotEntity,
                isLab = lab,
                isTheory = theory,
                isReplaced = true,
                isMovedOverride = ovr.isMoved,
                isRelocated = isVenueRelocated,
                replacedNonFreeSlot = wasNonFreeSlot,
                replacementMessageId = ovr.sourceMessageId
            )
            baseBlockIndex[ovr.periodNumber] = -1
        }

        val merged = mutableListOf<ResolvedTimetableSlot>()
        var p = 1
        while (p <= 9) {
            val cur = periodSlots[p]
            if (cur == null) {
                p++
                continue
            }
            var endP = p + 1
            while (endP <= 9) {
                val next = periodSlots[endP] ?: break
                val canMerge = if (!cur.isReplaced && !next.isReplaced) {
                    baseBlockIndex[p] >= 0 && baseBlockIndex[p] == baseBlockIndex[endP]
                } else if (cur.isReplaced && next.isReplaced) {
                    cur.replacementMessageId == next.replacementMessageId &&
                        cur.slot.subjectCode == next.slot.subjectCode &&
                        cur.slot.title == next.slot.title &&
                        cur.isLab == next.isLab &&
                        cur.isMovedOverride == next.isMovedOverride &&
                        cur.isRelocated == next.isRelocated
                } else {
                    false
                }
                if (!canMerge) break
                endP++
            }
            val span = endP - p
            val mergedSlot = cur.slot.copy(
                startPeriod = p,
                span = span
            )
            // Never turn an explicit single/multi-period THEORY or HALL override into LAB just because span >= 2
            val finalLab = if (cur.slot.subjectCode == "HALL") false else (cur.isLab || (cur.isReplaced && span >= 2 && cur.isLab))
            val finalTheory = if (cur.slot.subjectCode == "HALL") false else (!finalLab && (cur.isTheory || cur.slot.subjectCode == "ADVISORY"))
            val anyReplacedNonFree = (p until endP).any { periodSlots[it]?.replacedNonFreeSlot == true }
            merged.add(
                cur.copy(
                    slot = mergedSlot,
                    isLab = finalLab,
                    isTheory = finalTheory,
                    replacedNonFreeSlot = anyReplacedNonFree
                )
            )
            p = endP
        }

        return merged
    }
}
