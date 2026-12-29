package com.notitia.app.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class MessageCategory {
    ASSIGNMENT,
    TEST_EXAM,
    MISSED_TEST,
    CLASS_CANCELLED,
    CLASS_REPLACED,
    HOLIDAY,
    NO_HOLIDAY,
    QUESTION,
    TEACHER_ALERT,
    BRING_ITEM,
    OTHER
}

@Entity(tableName = "watched_groups")
data class WatchedGroupEntity(
    @PrimaryKey
    val groupName: String,
    val isEnabled: Boolean = false,
    val mappedSubjectCode: String? = null,
    val lastSeenAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "messages",
    indices = [
        Index(value = ["batchId", "dedupHash"], unique = true),
        Index(value = ["groupName"]),
        Index(value = ["timestamp"]),
        Index(value = ["batchId"])
    ]
)
data class MessageEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val groupName: String,
    val sender: String,
    val text: String,
    val timestamp: Long,
    val category: MessageCategory,
    val detectedSubjectCode: String? = null,
    val extractedDueDateText: String? = null,
    val dedupHash: String,
    val batchId: String = "B"
)

@Entity(
    tableName = "todo_items",
    foreignKeys = [
        ForeignKey(
            entity = MessageEntity::class,
            parentColumns = ["id"],
            childColumns = ["sourceMessageId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["sourceMessageId"]),
        Index(value = ["dueAtMillis"])
    ]
)
data class TodoItemEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val sourceMessageId: Long? = null,
    val groupName: String,
    val category: MessageCategory,
    val title: String,
    val dueDateText: String? = null,
    val dueAtMillis: Long? = null,
    val customLeadHours: Int? = null,
    val customLeadHoursExact: Float? = null,
    val notes: String? = null,
    val reminderNotified: Boolean = false,
    val emergencyNotified: Boolean = false,
    val isDone: Boolean = false,
    val completedAtMillis: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val batchId: String = "B",
    val expiresAtMillis: Long? = null,
    val isImportantToUser: Boolean = false
) {
    fun effectiveLeadHours(defaultHours: Float): Float =
        customLeadHoursExact ?: customLeadHours?.toFloat() ?: defaultHours

    fun customLeadHoursOrNull(): Float? =
        customLeadHoursExact ?: customLeadHours?.toFloat()
}

@Entity(
    tableName = "timetable_slots",
    indices = [
        Index(value = ["dayOfWeek", "startPeriod"]),
        Index(value = ["batchId"])
    ]
)
data class TimetableSlotEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val dayOfWeek: String,
    val startPeriod: Int,
    val span: Int,
    val subjectCode: String,
    val title: String,
    val room: String,
    val colorHex: String,
    val isBreak: Boolean = false,
    val batchId: String = "B"
)

@Entity(
    tableName = "class_cancellations",
    indices = [
        Index(value = ["dateIso", "subjectCode"]),
        Index(value = ["sourceMessageId"]),
        Index(value = ["batchId"])
    ]
)
data class ClassCancellationEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val dateIso: String,
    val dayOfWeek: String,
    val subjectCode: String,
    val periodNumber: Int? = null,
    val sourceMessageId: Long? = null,
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val batchId: String = "B"
)

@Entity(
    tableName = "holiday_overrides",
    primaryKeys = ["batchId", "dateIso"]
)
data class HolidayOverrideEntity(
    val dateIso: String,
    val isHoliday: Boolean = false,
    val title: String? = null,
    val timetableTemplateDayKey: String? = null,
    val sourceMessageId: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val batchId: String = "B"
)

@Entity(
    tableName = "date_slot_overrides",
    indices = [
        Index(value = ["dateIso"]),
        Index(value = ["sourceMessageId"]),
        Index(value = ["batchId"])
    ]
)
data class DateSlotOverrideEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val dateIso: String,
    val periodNumber: Int,
    val subjectCode: String,
    val title: String,
    val room: String,
    val colorHex: String,
    val isLabOverride: Boolean? = null,
    val isMoved: Boolean = false,
    val sourceMessageId: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val batchId: String = "B"
)

@Entity(
    tableName = "bring_reminders",
    indices = [
        Index(value = ["batchId", "dateIso"]),
        Index(value = ["sourceMessageId"])
    ]
)
data class BringReminderEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val dateIso: String,
    val itemText: String,
    val subjectName: String? = null,
    val sourceMessageId: Long? = null,
    val batchId: String = "B",
    val isNotified: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)
