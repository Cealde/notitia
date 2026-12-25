package com.notitia.app.data.timetable

import com.notitia.app.data.local.TimetableSlotEntity
import kotlinx.serialization.Serializable

@Serializable
data class TimetablePeriodJson(
    val period: Int,
    val time: String
)

@Serializable
data class TimetableSlotJson(
    val startPeriod: Int,
    val span: Int,
    val subjectCode: String,
    val title: String,
    val room: String = "",
    val colorHex: String = "#FFFFFF",
    val isBreak: Boolean = false
)

@Serializable
data class TimetableDocumentJson(
    val className: String,
    val defaultRoom: String,
    val periods: List<TimetablePeriodJson>,
    val schedule: Map<String, List<TimetableSlotJson>>
) {
    fun toEntities(batchId: String = "B"): List<TimetableSlotEntity> {
        val orderedDays = listOf("MON", "TUE", "WED", "THU", "FRI")
        val entities = mutableListOf<TimetableSlotEntity>()
        for (day in orderedDays) {
            val daySlots = schedule[day].orEmpty()
            for (slot in daySlots) {
                entities.add(
                    TimetableSlotEntity(
                        dayOfWeek = day,
                        startPeriod = slot.startPeriod,
                        span = slot.span,
                        subjectCode = slot.subjectCode,
                        title = slot.title,
                        room = slot.room,
                        colorHex = slot.colorHex,
                        isBreak = slot.isBreak,
                        batchId = batchId
                    )
                )
            }
        }
        return entities
    }

    companion object {
        fun fromEntities(
            className: String,
            defaultRoom: String,
            periods: List<TimetablePeriodJson>,
            entities: List<TimetableSlotEntity>
        ): TimetableDocumentJson {
            val grouped = linkedMapOf<String, List<TimetableSlotJson>>()
            val orderedDays = listOf("MON", "TUE", "WED", "THU", "FRI")
            for (day in orderedDays) {
                grouped[day] = entities
                    .filter { it.dayOfWeek == day }
                    .sortedBy { it.startPeriod }
                    .map {
                        TimetableSlotJson(
                            startPeriod = it.startPeriod,
                            span = it.span,
                            subjectCode = it.subjectCode,
                            title = it.title,
                            room = it.room,
                            colorHex = it.colorHex,
                            isBreak = it.isBreak
                        )
                    }
            }
            return TimetableDocumentJson(
                className = className,
                defaultRoom = defaultRoom,
                periods = periods,
                schedule = grouped
            )
        }
    }
}
