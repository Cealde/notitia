package com.notitia.app

import com.notitia.app.data.local.ClassCancellationDao
import com.notitia.app.data.local.ClassCancellationEntity
import com.notitia.app.data.local.MessageCategory
import com.notitia.app.data.local.MessageEntity
import com.notitia.app.data.local.TimetableDao
import com.notitia.app.data.local.TimetableSlotEntity
import com.notitia.app.domain.classifier.RuleBasedMessageClassifier
import com.notitia.app.domain.timetable.TimetableCancellationEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class FirstLastHoursCancellationTest {

    private class FakeTimetableDao(private val slots: List<TimetableSlotEntity>) : TimetableDao {
        private val flow = MutableStateFlow(slots)
        override fun observeAll(): Flow<List<TimetableSlotEntity>> = flow
        override suspend fun getSlotsForDay(dayOfWeek: String): List<TimetableSlotEntity> =
            slots.filter { it.dayOfWeek == dayOfWeek }
        override suspend fun getAllSnapshot(): List<TimetableSlotEntity> = slots
        override suspend fun count(): Int = slots.size
        override suspend fun insertAll(slots: List<TimetableSlotEntity>) {}
        override suspend fun update(slot: TimetableSlotEntity) {}
        override suspend fun countForBatch(batchId: String): Int = slots.count { it.batchId == batchId }
        override suspend fun clearBatch(batchId: String) {}
        override suspend fun clearAll() {}
    }

    private class FakeCancelDao : ClassCancellationDao {
        val list = mutableListOf<ClassCancellationEntity>()
        private val flow = MutableStateFlow<List<ClassCancellationEntity>>(emptyList())
        private var nextId = 1L
        override fun observeActive(): Flow<List<ClassCancellationEntity>> = flow
        override suspend fun getActiveForDate(dateIso: String): List<ClassCancellationEntity> =
            list.filter { it.dateIso == dateIso && it.isActive }
        override suspend fun insert(cancellation: ClassCancellationEntity): Long {
            val id = nextId++
            list.add(cancellation.copy(id = id))
            flow.value = list.toList()
            return id
        }
        override suspend fun setActive(id: Long, active: Boolean) {}
        override suspend fun deleteBySourceMessageId(messageId: Long) {}
        override suspend fun deleteByBatchDateAndPeriod(batchId: String, dateIso: String, periodNumber: Int) {}
        override suspend fun deleteMatchingForBatch(batchId: String, dateIso: String, subjectCode: String, periodNumber: Int?) {}
        override suspend fun deleteByDateAndPeriod(dateIso: String, periodNumber: Int) {}
        override suspend fun deleteMatching(dateIso: String, subjectCode: String, periodNumber: Int?) {}
    }

    private fun sampleDaySlots(dayKey: String, lastEndPeriod: Int = 9): List<TimetableSlotEntity> {
        val base = mutableListOf(
            TimetableSlotEntity(1, dayKey, 1, 1, "23CSE211", "DAA", "S-102", "#C7F0C7", false, "B"),
            TimetableSlotEntity(2, dayKey, 2, 1, "23MAT216", "PRP", "S-102", "#7ED932", false, "B"),
            TimetableSlotEntity(3, dayKey, 3, 1, "23CSE213", "COA", "S-102", "#EDE600", false, "B"),
            TimetableSlotEntity(4, dayKey, 4, 1, "23CSE401", "AI", "S-102", "#F5B88C", false, "B"),
            TimetableSlotEntity(5, dayKey, 5, 1, "LB", "Lunch", "", "#CCCCCC", true, "B"),
            TimetableSlotEntity(6, dayKey, 6, 1, "23CSE214", "OS", "S-102", "#F4A4E8", false, "B")
        )
        if (lastEndPeriod >= 7) base.add(TimetableSlotEntity(7, dayKey, 7, 1, "23CSE211", "DAA", "S-102", "#C7F0C7", false, "B"))
        if (lastEndPeriod >= 8) base.add(TimetableSlotEntity(8, dayKey, 8, 1, "23MAT216", "PRP", "S-102", "#7ED932", false, "B"))
        if (lastEndPeriod >= 9) base.add(TimetableSlotEntity(9, dayKey, 9, 1, "23CSE213", "COA", "S-102", "#EDE600", false, "B"))
        return base
    }

    @Test
    fun extractsCountedFirstAndLastHoursWithoutLeakingSinglePeriod() {
        assertEquals(3, TimetableCancellationEngine.extractLastNHoursCount("last 3 hours are cancelled"))
        assertEquals(2, TimetableCancellationEngine.extractFirstNHoursCount("first 2 hours are cancelled"))
        assertEquals(2, TimetableCancellationEngine.extractFirstNHoursCount("1st 2 hours are cancelled"))
        assertEquals(1, TimetableCancellationEngine.extractLastNHoursCount("last hour is cancelled"))
        assertEquals(emptyList<Int>(), TimetableCancellationEngine.extractPeriodNumbersStatic("last 3 hours are cancelled"))
        assertEquals(emptyList<Int>(), TimetableCancellationEngine.extractPeriodNumbersStatic("first 2 hours are cancelled"))
        assertEquals(emptyList<Int>(), TimetableCancellationEngine.extractPeriodNumbersStatic("1st 2 hours are cancelled"))

        val classifier = RuleBasedMessageClassifier()
        assertEquals(MessageCategory.CLASS_CANCELLED, classifier.classify("last 3 hours are cancelled", 0L).category)
        assertEquals(MessageCategory.CLASS_CANCELLED, classifier.classify("first 2 hours are cancelled", 0L).category)
        assertEquals(MessageCategory.CLASS_CANCELLED, classifier.classify("1st 2 hours are cancelled", 0L).category)
    }

    @Test
    fun cancelsActualLast3PeriodsOfTodayAndFirst2OfNextDayWhenMidDay() = runBlocking {
        val zone = ZoneId.of("Asia/Kolkata")
        // Wednesday 2026-02-18 at 12:40 PM (normal semester working day, during lunch / period 5)
        val wedMidDayMs = LocalDate.of(2026, 2, 18).atTime(12, 40).atZone(zone).toInstant().toEpochMilli()
        val slots = sampleDaySlots("WED", lastEndPeriod = 9) + sampleDaySlots("THU", lastEndPeriod = 9) +
            sampleDaySlots("FRI", lastEndPeriod = 6)

        val cancelDao1 = FakeCancelDao()
        val engine1 = TimetableCancellationEngine(FakeTimetableDao(slots), cancelDao1, zone)
        val planLast3 = engine1.processCancellationMessage(
            message = MessageEntity(
                id = 1L, groupName = "CSE B", sender = "CR",
                text = "last 3 hours are cancelled", timestamp = wedMidDayMs,
                category = MessageCategory.CLASS_CANCELLED, dedupHash = "h1", batchId = "B"
            ),
            mappedGroupSubjectCode = null
        )
        assertEquals(LocalDate.of(2026, 2, 18), planLast3.targetDate)
        assertEquals(listOf(7, 8, 9), planLast3.cancellations.mapNotNull { it.periodNumber }.sorted())

        // Sent at 12:40 PM with no date -> "1st 2 hours are cancelled" rolls over to Thursday [1, 2]
        val cancelDao2 = FakeCancelDao()
        val engine2 = TimetableCancellationEngine(FakeTimetableDao(slots), cancelDao2, zone)
        val planFirst2 = engine2.processCancellationMessage(
            message = MessageEntity(
                id = 2L, groupName = "CSE B", sender = "CR",
                text = "1st 2 hours are cancelled", timestamp = wedMidDayMs,
                category = MessageCategory.CLASS_CANCELLED, dedupHash = "h2", batchId = "B"
            ),
            mappedGroupSubjectCode = null
        )
        assertEquals(LocalDate.of(2026, 2, 19), planFirst2.targetDate)
        assertEquals(listOf(1, 2), planFirst2.cancellations.mapNotNull { it.periodNumber }.sorted())

        // Sent early morning at 8:00 AM -> "first 2 hours are cancelled" targets TODAY [1, 2]
        val wedMorningMs = LocalDate.of(2026, 2, 18).atTime(8, 0).atZone(zone).toInstant().toEpochMilli()
        val cancelDao3 = FakeCancelDao()
        val engine3 = TimetableCancellationEngine(FakeTimetableDao(slots), cancelDao3, zone)
        val planMorning = engine3.processCancellationMessage(
            message = MessageEntity(
                id = 3L, groupName = "CSE B", sender = "CR",
                text = "first 2 hours are cancelled", timestamp = wedMorningMs,
                category = MessageCategory.CLASS_CANCELLED, dedupHash = "h3", batchId = "B"
            ),
            mappedGroupSubjectCode = null
        )
        assertEquals(LocalDate.of(2026, 2, 18), planMorning.targetDate)
        assertEquals(listOf(1, 2), planMorning.cancellations.mapNotNull { it.periodNumber }.sorted())

        // Half-day Friday ending at period 6 (period 5 is lunch break) -> "last 2 hours" cancels [4, 6]
        val friMorningMs = LocalDate.of(2026, 2, 20).atTime(8, 0).atZone(zone).toInstant().toEpochMilli()
        val cancelDao4 = FakeCancelDao()
        val engine4 = TimetableCancellationEngine(FakeTimetableDao(slots), cancelDao4, zone)
        val planFri = engine4.processCancellationMessage(
            message = MessageEntity(
                id = 4L, groupName = "CSE B", sender = "CR",
                text = "last 2 hours are cancelled", timestamp = friMorningMs,
                category = MessageCategory.CLASS_CANCELLED, dedupHash = "h4", batchId = "B"
            ),
            mappedGroupSubjectCode = null
        )
        assertEquals(LocalDate.of(2026, 2, 20), planFri.targetDate)
        assertEquals(listOf(4, 6), planFri.cancellations.mapNotNull { it.periodNumber }.sorted())
    }
}
