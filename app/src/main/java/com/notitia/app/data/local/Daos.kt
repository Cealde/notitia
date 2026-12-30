package com.notitia.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface WatchedGroupDao {
    @Query("SELECT * FROM watched_groups ORDER BY isEnabled DESC, lastSeenAt DESC")
    fun observeAll(): Flow<List<WatchedGroupEntity>>

    @Query("SELECT * FROM watched_groups")
    suspend fun getAllSnapshot(): List<WatchedGroupEntity>

    @Query("SELECT * FROM watched_groups WHERE groupName = :groupName LIMIT 1")
    suspend fun getByName(groupName: String): WatchedGroupEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(group: WatchedGroupEntity): Long

    @Query("UPDATE watched_groups SET lastSeenAt = :timestamp WHERE groupName = :groupName")
    suspend fun updateLastSeen(groupName: String, timestamp: Long)

    @Query("UPDATE watched_groups SET isEnabled = :enabled WHERE groupName = :groupName")
    suspend fun setEnabled(groupName: String, enabled: Boolean)

    @Query("UPDATE watched_groups SET mappedSubjectCode = :subjectCode WHERE groupName = :groupName")
    suspend fun setMappedSubject(groupName: String, subjectCode: String?)

    @Query("DELETE FROM watched_groups WHERE groupName = :groupName")
    suspend fun deleteByName(groupName: String)
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): MessageEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(message: MessageEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(messages: List<MessageEntity>)

    @Query("SELECT * FROM messages")
    suspend fun getAllSnapshot(): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE batchId = :batchId AND groupName = :groupName AND timestamp >= :sinceMillis ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecentInGroup(batchId: String, groupName: String, sinceMillis: Long, limit: Int = 10): List<MessageEntity>

    @Query("UPDATE messages SET category = :category WHERE id = :messageId")
    suspend fun updateCategory(messageId: Long, category: MessageCategory)

    @Query("UPDATE messages SET detectedSubjectCode = :subjectCode WHERE id = :messageId")
    suspend fun updateDetectedSubject(messageId: Long, subjectCode: String)

    @Query("UPDATE messages SET extractedDueDateText = :dueDateText WHERE id = :messageId")
    suspend fun updateExtractedDueDate(messageId: Long, dueDateText: String)

    @Query("DELETE FROM messages WHERE id = :messageId")
    suspend fun deleteById(messageId: Long)

    @Query("DELETE FROM messages WHERE timestamp < :cutoffMillis")
    suspend fun deleteOlderThan(cutoffMillis: Long): Int

    @Query(
        """
        DELETE FROM messages
        WHERE timestamp < :cutoffMillis
          AND id NOT IN (
            SELECT sourceMessageId FROM todo_items
            WHERE sourceMessageId IS NOT NULL
              AND dueAtMillis IS NOT NULL
              AND (dueAtMillis + :postDeadlineGraceMillis) > :nowMillis
          )
        """
    )
    suspend fun deleteExpiredMessagesPreservingActiveDeadlines(
        cutoffMillis: Long,
        nowMillis: Long,
        postDeadlineGraceMillis: Long
    ): Int

    @Query("DELETE FROM messages WHERE batchId = :batchId")
    suspend fun deleteAllForBatch(batchId: String)

    @Query("DELETE FROM messages")
    suspend fun deleteAll()
}

@Dao
interface TodoDao {
    @Query("SELECT * FROM todo_items ORDER BY isDone ASC, COALESCE(dueAtMillis, 9223372036854775807) ASC, createdAt DESC")
    fun observeAll(): Flow<List<TodoItemEntity>>

    @Query("SELECT * FROM todo_items WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): TodoItemEntity?

    @Query("SELECT * FROM todo_items WHERE sourceMessageId = :messageId LIMIT 1")
    suspend fun getBySourceMessageId(messageId: Long): TodoItemEntity?

    @Query("SELECT * FROM todo_items WHERE category IN ('ASSIGNMENT', 'TEST_EXAM') AND isDone = 0 AND dueAtMillis IS NOT NULL")
    suspend fun getPendingAssignmentsWithDeadlines(): List<TodoItemEntity>

    @Query("SELECT * FROM todo_items WHERE category = 'ASSIGNMENT' ORDER BY createdAt DESC")
    suspend fun getAllAssignmentsSnapshot(): List<TodoItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(todo: TodoItemEntity): Long

    @Update
    suspend fun update(todo: TodoItemEntity)

    @Query("UPDATE todo_items SET isDone = :isDone, completedAtMillis = :completedAtMillis WHERE id = :id")
    suspend fun setDone(id: Long, isDone: Boolean, completedAtMillis: Long?)

    @Query("DELETE FROM todo_items WHERE isDone = 1 AND completedAtMillis IS NOT NULL AND completedAtMillis <= :cutoffMillis")
    suspend fun deleteOldDoneTodos(cutoffMillis: Long): Int

    @Query("UPDATE todo_items SET reminderNotified = :notified WHERE id = :id")
    suspend fun setReminderNotified(id: Long, notified: Boolean)

    @Query("UPDATE todo_items SET reminderNotified = 1 WHERE id = :id AND reminderNotified = 0")
    suspend fun claimReminderNotification(id: Long): Int

    @Query("UPDATE todo_items SET emergencyNotified = :notified WHERE id = :id")
    suspend fun setEmergencyNotified(id: Long, notified: Boolean)

    @Query("UPDATE todo_items SET emergencyNotified = 1 WHERE id = :id AND emergencyNotified = 0")
    suspend fun claimEmergencyNotification(id: Long): Int

    @Query("DELETE FROM todo_items WHERE sourceMessageId = :messageId")
    suspend fun deleteBySourceMessageId(messageId: Long)

    @Query("DELETE FROM todo_items WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM todo_items WHERE expiresAtMillis IS NOT NULL AND expiresAtMillis <= :nowMillis")
    suspend fun deleteExpiredAlerts(nowMillis: Long): Int
}

@Dao
interface BringReminderDao {
    @Query("SELECT * FROM bring_reminders WHERE batchId = :batchId AND dateIso = :dateIso ORDER BY createdAt ASC")
    suspend fun getForBatchAndDate(batchId: String, dateIso: String): List<BringReminderEntity>

    @Query("SELECT * FROM bring_reminders WHERE isNotified = 0 ORDER BY dateIso ASC")
    suspend fun getPendingAll(): List<BringReminderEntity>

    @Query("SELECT * FROM bring_reminders")
    fun observeAll(): Flow<List<BringReminderEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: BringReminderEntity): Long

    @Query("UPDATE bring_reminders SET isNotified = 1 WHERE batchId = :batchId AND dateIso = :dateIso")
    suspend fun markNotifiedForBatchAndDate(batchId: String, dateIso: String)

    @Query("DELETE FROM bring_reminders WHERE sourceMessageId = :messageId")
    suspend fun deleteBySourceMessageId(messageId: Long)
}

@Dao
interface TimetableDao {
    @Query("SELECT * FROM timetable_slots ORDER BY dayOfWeek, startPeriod")
    fun observeAll(): Flow<List<TimetableSlotEntity>>

    @Query("SELECT * FROM timetable_slots WHERE dayOfWeek = :dayOfWeek ORDER BY startPeriod")
    suspend fun getSlotsForDay(dayOfWeek: String): List<TimetableSlotEntity>

    @Query("SELECT * FROM timetable_slots ORDER BY dayOfWeek, startPeriod")
    suspend fun getAllSnapshot(): List<TimetableSlotEntity>

    @Query("SELECT COUNT(*) FROM timetable_slots")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(slots: List<TimetableSlotEntity>)

    @Update
    suspend fun update(slot: TimetableSlotEntity)

    @Query("SELECT COUNT(*) FROM timetable_slots WHERE batchId = :batchId")
    suspend fun countForBatch(batchId: String): Int

    @Query("DELETE FROM timetable_slots WHERE batchId = :batchId")
    suspend fun clearBatch(batchId: String)

    @Query("DELETE FROM timetable_slots")
    suspend fun clearAll()
}

@Dao
interface ClassCancellationDao {
    @Query("SELECT * FROM class_cancellations WHERE isActive = 1")
    fun observeActive(): Flow<List<ClassCancellationEntity>>

    @Query("SELECT * FROM class_cancellations WHERE dateIso = :dateIso AND isActive = 1")
    suspend fun getActiveForDate(dateIso: String): List<ClassCancellationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(cancellation: ClassCancellationEntity): Long

    @Query("UPDATE class_cancellations SET isActive = :active WHERE id = :id")
    suspend fun setActive(id: Long, active: Boolean)

    @Query("DELETE FROM class_cancellations WHERE sourceMessageId = :messageId")
    suspend fun deleteBySourceMessageId(messageId: Long)

    @Query("DELETE FROM class_cancellations WHERE batchId = :batchId AND dateIso = :dateIso AND periodNumber = :periodNumber")
    suspend fun deleteByBatchDateAndPeriod(batchId: String, dateIso: String, periodNumber: Int)

    @Query(
        "DELETE FROM class_cancellations WHERE batchId = :batchId AND dateIso = :dateIso AND subjectCode = :subjectCode " +
            "AND ((periodNumber IS NULL AND :periodNumber IS NULL) OR periodNumber = :periodNumber)"
    )
    suspend fun deleteMatchingForBatch(batchId: String, dateIso: String, subjectCode: String, periodNumber: Int?)

    @Query("DELETE FROM class_cancellations WHERE dateIso = :dateIso AND periodNumber = :periodNumber")
    suspend fun deleteByDateAndPeriod(dateIso: String, periodNumber: Int)

    @Query("DELETE FROM class_cancellations WHERE dateIso = :dateIso AND subjectCode = :subjectCode AND (periodNumber = :periodNumber OR (:periodNumber IS NULL AND periodNumber IS NULL))")
    suspend fun deleteMatching(dateIso: String, subjectCode: String, periodNumber: Int?)
}

@Dao
interface HolidayOverrideDao {
    @Query("SELECT * FROM holiday_overrides")
    fun observeAll(): Flow<List<HolidayOverrideEntity>>

    @Query("SELECT * FROM holiday_overrides")
    suspend fun getAllSnapshot(): List<HolidayOverrideEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(override: HolidayOverrideEntity)

    @Query("DELETE FROM holiday_overrides WHERE batchId = :batchId AND dateIso = :dateIso")
    suspend fun deleteByBatchAndDate(batchId: String, dateIso: String)

    @Query("DELETE FROM holiday_overrides WHERE dateIso = :dateIso")
    suspend fun deleteByDate(dateIso: String)

    @Query("DELETE FROM holiday_overrides WHERE sourceMessageId = :messageId")
    suspend fun deleteBySourceMessageId(messageId: Long)
}

@Dao
interface DateSlotOverrideDao {
    @Query("SELECT * FROM date_slot_overrides")
    fun observeAll(): Flow<List<DateSlotOverrideEntity>>

    @Query("SELECT * FROM date_slot_overrides WHERE dateIso = :dateIso ORDER BY periodNumber")
    suspend fun getForDate(dateIso: String): List<DateSlotOverrideEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(override: DateSlotOverrideEntity): Long

    @Query("DELETE FROM date_slot_overrides WHERE batchId = :batchId AND dateIso = :dateIso AND periodNumber = :periodNumber")
    suspend fun deleteByBatchDateAndPeriod(batchId: String, dateIso: String, periodNumber: Int)

    @Query("DELETE FROM date_slot_overrides WHERE dateIso = :dateIso AND periodNumber = :periodNumber")
    suspend fun deleteByDateAndPeriod(dateIso: String, periodNumber: Int)

    @Query("DELETE FROM date_slot_overrides WHERE sourceMessageId = :messageId")
    suspend fun deleteBySourceMessageId(messageId: Long)
}
