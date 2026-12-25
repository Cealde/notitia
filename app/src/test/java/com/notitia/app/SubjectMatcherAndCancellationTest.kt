package com.notitia.app

import com.notitia.app.data.local.ClassCancellationDao
import com.notitia.app.data.local.ClassCancellationEntity
import com.notitia.app.data.local.MessageCategory
import com.notitia.app.data.local.MessageEntity
import com.notitia.app.data.local.TimetableDao
import com.notitia.app.data.local.TimetableSlotEntity
import com.notitia.app.data.timetable.TimetableDocumentJson
import com.notitia.app.domain.timetable.ElectiveCatalog
import com.notitia.app.domain.timetable.SubjectMatcher
import com.notitia.app.domain.timetable.TimetableCancellationEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime

class SubjectMatcherAndCancellationTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    private val json = Json { ignoreUnknownKeys = true }

    private fun loadDefaultSlots(): List<TimetableSlotEntity> {
        val candidates = listOf(
            File("src/main/assets/default_timetable.json"),
            File("app/src/main/assets/default_timetable.json")
        )
        val file = candidates.first { it.exists() }
        val doc = json.decodeFromString<TimetableDocumentJson>(file.readText())
        return doc.toEntities()
    }

    @Test
    fun subjectMatcherRecognizesAliasesAndStudentSlang() {
        assertEquals(listOf("23MAT216"), SubjectMatcher.extractSubjects("Prob class off"))
        assertEquals(listOf("23CSE211"), SubjectMatcher.extractSubjects("4th hour DAA cancelled"))
        assertEquals(listOf("23CSE213"), SubjectMatcher.extractSubjects("COA lecture postponed"))
        assertEquals(listOf("23LSE211"), SubjectMatcher.extractSubjects("7th hour verbal cancelled"))
        assertEquals(listOf("ADM"), SubjectMatcher.extractSubjects("22ADM211 Ramayana class off"))
        assertEquals(listOf("FREE_ELECTIVE"), SubjectMatcher.extractSubjects("Malayalam class off"))
        assertEquals(listOf("FREE_ELECTIVE"), SubjectMatcher.extractSubjects("bcomm class off"))
        assertEquals(
            listOf("23MAT216", "23LSE211"),
            SubjectMatcher.extractSubjects("6th hr (prob) & 8th hr (apti) cancelled")
        )
    }

    @Test
    fun electiveSlotFilteringSkipsUnusedFreeElectiveSlots() = runTest {
        val fakeTimetableDao = FakeTimetableDao(loadDefaultSlots())
        val fakeCancelDao = FakeClassCancellationDao()
        val engine = TimetableCancellationEngine(fakeTimetableDao, fakeCancelDao, zone)

        val malayalam = ElectiveCatalog.findById("23MAL230")!!
        // Wednesday 23 Dec 2026 has FREE_ELECTIVE at periods 3 and 9, but Malayalam only meets at WED 3 (not WED 9)
        val wedTs = ZonedDateTime.of(2026, 12, 23, 8, 30, 0, 0, zone).toInstant().toEpochMilli()
        val msg = MessageEntity(
            id = 20L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "Malayalam class cancelled today",
            timestamp = wedTs,
            category = MessageCategory.CLASS_CANCELLED,
            dedupHash = "hash_mal"
        )

        val plan = engine.processCancellationMessage(msg, null, selectedElective = malayalam)
        assertEquals(1, plan.cancellations.size)
        assertEquals(3, plan.cancellations[0].periodNumber)
    }

    @Test
    fun cancellationEngineHandlesMultiHourAndTomorrowMessages() = runTest {
        val fakeTimetableDao = FakeTimetableDao(loadDefaultSlots())
        val fakeCancelDao = FakeClassCancellationDao()
        val engine = TimetableCancellationEngine(fakeTimetableDao, fakeCancelDao, zone)

        // Tuesday 22 Dec 2026 -> tomorrow is Wednesday 23 Dec 2026
        val tuesdayTs = ZonedDateTime.of(2026, 12, 22, 19, 0, 0, 0, zone).toInstant().toEpochMilli()
        val msg = MessageEntity(
            id = 10L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "Tomorrow's 6th hr (probability) & 8th hr (aptitude) is cancelled",
            timestamp = tuesdayTs,
            category = MessageCategory.CLASS_CANCELLED,
            dedupHash = "hash1"
        )

        val plan = engine.processCancellationMessage(msg, mappedGroupSubjectCode = null)
        assertEquals("2026-12-23", plan.targetDate.toString())
        assertEquals("WED", plan.dayKey)
        assertEquals(listOf(6, 8), plan.periods)
        assertEquals(2, plan.cancellations.size)
        assertTrue(plan.cancellations.any { it.periodNumber == 6 && it.subjectCode == "23MAT216" })
        assertTrue(plan.cancellations.any { it.periodNumber == 8 && it.subjectCode == "23LSE211" })
    }

    @Test
    fun cancellationEngineHandlesHourOnlyAndSubjectOnlyMessages() = runTest {
        val fakeTimetableDao = FakeTimetableDao(loadDefaultSlots())
        val fakeCancelDao = FakeClassCancellationDao()
        val engine = TimetableCancellationEngine(fakeTimetableDao, fakeCancelDao, zone)

        // Monday 21 Dec 2026
        val mondayTs = ZonedDateTime.of(2026, 12, 21, 8, 30, 0, 0, zone).toInstant().toEpochMilli()
        val hourOnly = MessageEntity(
            id = 11L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "2nd hr is cancelled",
            timestamp = mondayTs,
            category = MessageCategory.CLASS_CANCELLED,
            dedupHash = "hash2"
        )
        val plan1 = engine.processCancellationMessage(hourOnly, null)
        assertEquals(1, plan1.cancellations.size)
        assertEquals("23MAT216", plan1.cancellations[0].subjectCode)
        assertEquals(2, plan1.cancellations[0].periodNumber)

        val subjectOnly = MessageEntity(
            id = 12L,
            groupName = "OS Group",
            sender = "Faculty",
            text = "No lecture today",
            timestamp = mondayTs,
            category = MessageCategory.CLASS_CANCELLED,
            dedupHash = "hash3"
        )
        val plan2 = engine.processCancellationMessage(subjectOnly, mappedGroupSubjectCode = "23CSE214")
        assertEquals("MON", plan2.dayKey)
        // Monday has 23CSE214 on periods 3-4 (span 2) and period 7 (span 1) => 3 periods cancelled
        assertEquals(listOf(3, 4, 7), plan2.cancellations.mapNotNull { it.periodNumber }.sorted())
    }

    @Test
    fun literatureHalfWordsAndOtherElectiveFilteringWorkCorrectly() = runTest {
        val malayalam = ElectiveCatalog.findById("23MAL230")!!

        val litAnalysis = SubjectMatcher.analyze("Literature assignment due tomorrow", selectedElective = null)
        assertTrue("FREE_ELECTIVE" in litAnalysis.subjectCodes)
        assertTrue(litAnalysis.matchedElectiveOptions.any { it.code == "23ENG232" })

        val halfWordProb = SubjectMatcher.analyze("probab class off today", selectedElective = malayalam)
        assertTrue("23MAT216" in halfWordProb.subjectCodes)
        assertFalse(halfWordProb.isOnlyUnselectedElective)

        val halfWordLit = SubjectMatcher.analyze("literat lecture postponed", selectedElective = malayalam)
        assertTrue(halfWordLit.matchedElectiveOptions.any { it.code == "23ENG232" })
        assertTrue(halfWordLit.subjectCodes.isEmpty())
        assertTrue(halfWordLit.isOnlyUnselectedElective)

        val fakeTimetableDao = FakeTimetableDao(loadDefaultSlots())
        val fakeCancelDao = FakeClassCancellationDao()
        val engine = TimetableCancellationEngine(fakeTimetableDao, fakeCancelDao, zone)

        val satTs = ZonedDateTime.of(2026, 12, 26, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val litCancel = MessageEntity(
            id = 30L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "Literature class cancelled",
            timestamp = satTs,
            category = MessageCategory.CLASS_CANCELLED,
            dedupHash = "hash_lit"
        )
        val ignoredPlan = engine.processCancellationMessage(litCancel, null, selectedElective = malayalam)
        assertTrue(ignoredPlan.cancellations.isEmpty())

        // Working Saturday running Friday timetable -> 2nd hr on FRI is 23CSE214
        val workingSatCancel = MessageEntity(
            id = 31L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "2nd hr cancelled",
            timestamp = satTs,
            category = MessageCategory.CLASS_CANCELLED,
            dedupHash = "hash_sat_fri"
        )
        val satPlan = engine.processCancellationMessage(workingSatCancel, null, selectedElective = malayalam, templateDayKeyOverride = "FRI")
        assertEquals("FRI", satPlan.dayKey)
        assertEquals(1, satPlan.cancellations.size)
        assertEquals("23CSE214", satPlan.cancellations[0].subjectCode)
    }

    @Test
    fun multiPeriodListsNextDayFallbackAndTimeCutoffCancellationsWork() = runTest {
        val fakeTimetableDao = FakeTimetableDao(loadDefaultSlots())
        val fakeCancelDao = FakeClassCancellationDao()
        val engine = TimetableCancellationEngine(fakeTimetableDao, fakeCancelDao, zone)

        assertEquals(listOf(1, 2, 3), engine.extractPeriodNumbers("1st, 2nd & 3rd hr cancelled"))
        assertEquals(listOf(3, 4, 6), engine.extractPeriodNumbers("Periods 3, 4 and 6 cancelled"))
        assertEquals(listOf(2, 3, 4), engine.extractPeriodNumbers("2nd to 4th hr cancelled"))
        assertEquals(listOf(1, 2, 4), engine.extractPeriodNumbers("P1, P2 & P4 cancelled"))

        // Wednesday 23 Dec 2026 has NO Operating Systems (23CSE214); Thursday 24 Dec 2026 has 23CSE214 at P6 -> assumes next day
        val wedTs = ZonedDateTime.of(2026, 12, 23, 8, 30, 0, 0, zone).toInstant().toEpochMilli()
        val nextDayFallbackMsg = MessageEntity(
            id = 40L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "OS class cancelled",
            timestamp = wedTs,
            category = MessageCategory.CLASS_CANCELLED,
            dedupHash = "hash_next_day"
        )
        val fallbackPlan = engine.processCancellationMessage(nextDayFallbackMsg, null)
        assertEquals("2026-12-24", fallbackPlan.targetDate.toString())
        assertEquals("THU", fallbackPlan.dayKey)
        assertEquals(listOf(6), fallbackPlan.cancellations.mapNotNull { it.periodNumber })

        // Monday 21 Dec 2026: "Classes cancelled after 10:40" cancels P3..P9 (leaving P1-P2 active)
        val monTs = ZonedDateTime.of(2026, 12, 21, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val cutoffMsg = MessageEntity(
            id = 41L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "Classes cancelled after 10:40",
            timestamp = monTs,
            category = MessageCategory.CLASS_CANCELLED,
            dedupHash = "hash_cutoff"
        )
        val cutoffPlan = engine.processCancellationMessage(cutoffMsg, null)
        val cancelledPeriods = cutoffPlan.cancellations.mapNotNull { it.periodNumber }.sorted()
        assertEquals(listOf(3, 4, 6, 7, 8, 9), cancelledPeriods)

        // Safeguard: subject + "till 10:40" returns null cutoff
        assertEquals(null, engine.extractCancellationCutoffTime("OS lab class till 10:40"))
    }
}

private class FakeTimetableDao(initial: List<TimetableSlotEntity>) : TimetableDao {
    private val flow = MutableStateFlow(initial)
    override fun observeAll(): Flow<List<TimetableSlotEntity>> = flow
    override suspend fun getSlotsForDay(dayOfWeek: String): List<TimetableSlotEntity> =
        flow.value.filter { it.dayOfWeek == dayOfWeek }.sortedBy { it.startPeriod }
    override suspend fun getAllSnapshot(): List<TimetableSlotEntity> = flow.value
    override suspend fun count(): Int = flow.value.size
    override suspend fun insertAll(slots: List<TimetableSlotEntity>) { flow.value = slots }
    override suspend fun update(slot: TimetableSlotEntity) {
        flow.value = flow.value.map { if (it.id == slot.id) slot else it }
    }
    override suspend fun countForBatch(batchId: String): Int = flow.value.count { it.batchId == batchId }
    override suspend fun clearBatch(batchId: String) { flow.value = flow.value.filter { it.batchId != batchId } }
    override suspend fun clearAll() { flow.value = emptyList() }
}

private class FakeClassCancellationDao : ClassCancellationDao {
    private val list = mutableListOf<ClassCancellationEntity>()
    private val flow = MutableStateFlow<List<ClassCancellationEntity>>(emptyList())
    private var nextId = 1L

    override fun observeActive(): Flow<List<ClassCancellationEntity>> = flow
    override suspend fun getActiveForDate(dateIso: String): List<ClassCancellationEntity> =
        list.filter { it.dateIso == dateIso && it.isActive }
    override suspend fun insert(cancellation: ClassCancellationEntity): Long {
        val withId = cancellation.copy(id = nextId++)
        list.add(withId)
        flow.value = list.filter { it.isActive }
        return withId.id
    }
    override suspend fun setActive(id: Long, active: Boolean) {
        val idx = list.indexOfFirst { it.id == id }
        if (idx >= 0) list[idx] = list[idx].copy(isActive = active)
        flow.value = list.filter { it.isActive }
    }
    override suspend fun deleteBySourceMessageId(messageId: Long) {
        list.removeAll { it.sourceMessageId == messageId }
        flow.value = list.filter { it.isActive }
    }
    override suspend fun deleteByBatchDateAndPeriod(batchId: String, dateIso: String, periodNumber: Int) {
        list.removeAll { it.batchId == batchId && it.dateIso == dateIso && it.periodNumber == periodNumber }
        flow.value = list.filter { it.isActive }
    }
    override suspend fun deleteMatchingForBatch(batchId: String, dateIso: String, subjectCode: String, periodNumber: Int?) {
        list.removeAll { it.batchId == batchId && it.dateIso == dateIso && it.subjectCode == subjectCode && it.periodNumber == periodNumber }
        flow.value = list.filter { it.isActive }
    }
    override suspend fun deleteByDateAndPeriod(dateIso: String, periodNumber: Int) {
        list.removeAll { it.dateIso == dateIso && it.periodNumber == periodNumber }
        flow.value = list.filter { it.isActive }
    }
    override suspend fun deleteMatching(dateIso: String, subjectCode: String, periodNumber: Int?) {
        list.removeAll { it.dateIso == dateIso && it.subjectCode == subjectCode && it.periodNumber == periodNumber }
        flow.value = list.filter { it.isActive }
    }
}
