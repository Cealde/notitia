package com.notitia.app

import com.notitia.app.data.local.ClassCancellationDao
import com.notitia.app.data.local.ClassCancellationEntity
import com.notitia.app.data.local.DateSlotOverrideDao
import com.notitia.app.data.local.DateSlotOverrideEntity
import com.notitia.app.data.local.MessageCategory
import com.notitia.app.data.local.MessageEntity
import com.notitia.app.data.local.TimetableDao
import com.notitia.app.data.local.TimetableSlotEntity
import com.notitia.app.data.timetable.TimetableDocumentJson
import com.notitia.app.domain.classifier.RuleBasedMessageClassifier
import com.notitia.app.domain.timetable.ElectiveCatalog
import com.notitia.app.domain.timetable.TimetableCancellationEngine
import com.notitia.app.domain.timetable.TimetableOverrideResolver
import com.notitia.app.domain.timetable.TimetableReplacementEngine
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

class AlgorithmStressAndTrainingTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    private val classifier = RuleBasedMessageClassifier(zone)
    private val json = Json { ignoreUnknownKeys = true }
    private val monMorning = ZonedDateTime.of(2026, 12, 21, 9, 15, 0, 0, zone).toInstant().toEpochMilli()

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
    fun simpleMessagesAreNotPoisonedWhileComplexTrainingMessagesClassifyCleanly() {
        val expected = listOf(
            // Simple baseline messages (must stay rock solid)
            "2nd hr is cancelled" to MessageCategory.CLASS_CANCELLED,
            "Today's 8th hr is cancelled" to MessageCategory.CLASS_CANCELLED,
            "OS class cancelled today" to MessageCategory.CLASS_CANCELLED,
            "24 present" to MessageCategory.OTHER,
            "35 present mam" to MessageCategory.OTHER,
            "Attendance will be taken in 5 min" to MessageCategory.OTHER,
            "Good morning everyone" to MessageCategory.OTHER,
            "Mam is coming in 5 mins" to MessageCategory.OTHER,
            "is OS class cancelled today?" to MessageCategory.QUESTION,
            "Are classes cancelled tomorrow?" to MessageCategory.QUESTION,
            "Anyone completed tutorial 3?" to MessageCategory.QUESTION,
            "Is advisory meeting at 12:30?" to MessageCategory.QUESTION,
            "COA submission tomorrow" to MessageCategory.ASSIGNMENT,
            "Submit OS record by Friday 5 pm" to MessageCategory.ASSIGNMENT,
            "Holiday tomorrow" to MessageCategory.HOLIDAY,
            "No holiday tomorrow" to MessageCategory.NO_HOLIDAY,

            // Fabricated chat-inspired stress messages
            "2nd hr cancelled 👍" to MessageCategory.CLASS_CANCELLED,
            "tmrw 3rd and 4th hr os lab cancelled" to MessageCategory.CLASS_CANCELLED,
            "1st, 2nd, 3rd hrs cancelled today!!" to MessageCategory.CLASS_CANCELLED,
            "No class after 1:20 today" to MessageCategory.CLASS_CANCELLED,
            "Classes only till 12:30 tmrw" to MessageCategory.CLASS_CANCELLED,
            "Prob class till 10:40" to MessageCategory.OTHER,
            "Lab postponed today" to MessageCategory.CLASS_CANCELLED,
            "Reminder: upload OS labsheet tonight" to MessageCategory.ASSIGNMENT,
            "DSA viva on Monday" to MessageCategory.ASSIGNMENT,
            "Daa assignment extended to 10th jan" to MessageCategory.ASSIGNMENT,
            "Saturday is a working day, follow Tuesday timetable" to MessageCategory.NO_HOLIDAY,
            "Classes on 28th" to MessageCategory.NO_HOLIDAY,
            "Tomorrow is a holiday due to rain" to MessageCategory.HOLIDAY,
            "DSA lab on 6th hour tomorrow" to MessageCategory.CLASS_REPLACED,
            "DSA lab on 6th hour for 2 hours tomorrow" to MessageCategory.CLASS_REPLACED,
            "OS lab moved to 7th hour tomorrow" to MessageCategory.CLASS_REPLACED,
            "Soft skills instead of tutorial tomorrow" to MessageCategory.CLASS_REPLACED,
            "First hour COA and second hour DAA tomorrow" to MessageCategory.CLASS_REPLACED,
            "3rd hr cancelled.\n4th hr will be COA" to MessageCategory.CLASS_REPLACED,
            "Today's 6th hr OS cancelled.\n7th hr COA moved to 6th hr" to MessageCategory.CLASS_REPLACED,
            "Advisory meeting today at 4:00" to MessageCategory.CLASS_REPLACED
        )

        expected.forEach { (text, cat) ->
            assertEquals("Misclassified: $text", cat, classifier.classify(text, monMorning).category)
        }
    }

    @Test
    fun labUsualLengthExpansionAndMixedCancelReplaceClausesWorkAccurately() = runTest {
        val slots = loadDefaultSlots()
        val timetableDao = FakeStressTimetableDao(slots)
        val overrideDao = FakeStressDateSlotOverrideDao()
        val cancelDao = FakeStressCancellationDao()
        val replEngine = TimetableReplacementEngine(timetableDao, overrideDao, cancelDao, zone)

        // 1. "DSA lab on 6th hour tomorrow" -> DSA lab is usually 3 hours (THU P1-3), so expands to P6, P7, P8!
        val dsaLabMsg = MessageEntity(
            id = 500L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "DSA lab on 6th hour tomorrow",
            timestamp = monMorning,
            category = MessageCategory.CLASS_REPLACED,
            dedupHash = "st1"
        )
        val dsaPlan = replEngine.processReplacementMessage(dsaLabMsg, null)
        assertEquals("2026-12-22", dsaPlan.targetDate.toString())
        assertEquals(listOf(6, 7, 8), dsaPlan.replacedPeriods)

        val tueResolved = TimetableOverrideResolver.resolveDaySlots(
            baseSlots = slots.filter { it.dayOfWeek == "TUE" },
            overrides = overrideDao.getForDate("2026-12-22"),
            dayKey = "TUE"
        )
        val dsaBlock = tueResolved.first { it.slot.startPeriod == 6 }
        assertEquals(3, dsaBlock.slot.span)
        assertTrue(dsaBlock.isLab)
        assertFalse(dsaBlock.isMovedOverride)

        // 2. Explicit duration overrides usual length: "DSA lab on 6th hour for 2 hours tomorrow" -> P6, P7 only
        overrideDao.deleteBySourceMessageId(500L)
        val dsa2hMsg = dsaLabMsg.copy(
            id = 501L,
            text = "DSA lab on 6th hour for 2 hours tomorrow",
            timestamp = monMorning + 10_000L,
            dedupHash = "st2"
        )
        val dsa2hPlan = replEngine.processReplacementMessage(dsa2hMsg, null)
        assertEquals(listOf(6, 7), dsa2hPlan.replacedPeriods)

        // 3. "OS lab moved to 7th hour tomorrow" -> OS lab is usually 2 hours -> P7, P8 (LAB, MOVED)
        val osLabMove = dsaLabMsg.copy(
            id = 502L,
            text = "OS lab moved to 7th hour tomorrow",
            timestamp = monMorning + 20_000L,
            dedupHash = "st3"
        )
        val osMovePlan = replEngine.processReplacementMessage(osLabMove, null)
        assertEquals(listOf(7, 8), osMovePlan.replacedPeriods)

        // 4. "Soft skills instead of tutorial tomorrow" (on Friday P8 is TUTORIAL) -> replaces P8 with Soft Skills
        val thuMorning = ZonedDateTime.of(2026, 12, 24, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val insteadMsg = MessageEntity(
            id = 503L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "Soft skills instead of tutorial tomorrow",
            timestamp = thuMorning,
            category = MessageCategory.CLASS_REPLACED,
            dedupHash = "st4"
        )
        val insteadPlan = replEngine.processReplacementMessage(insteadMsg, null)
        assertEquals("2026-12-25", insteadPlan.targetDate.toString())
        assertEquals(listOf(8), insteadPlan.replacedPeriods)
        assertEquals("23LSE211", insteadPlan.subjectCode)

        // 5. Mixed cancel + replace: "3rd hr cancelled.\n4th hr will be COA" on Monday
        val mixedMsg = MessageEntity(
            id = 504L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "3rd hr cancelled.\n4th hr will be COA",
            timestamp = monMorning + 30_000L,
            category = MessageCategory.CLASS_REPLACED,
            dedupHash = "st5"
        )
        val mixedPlan = replEngine.processReplacementMessage(mixedMsg, null)
        assertEquals(listOf(4), mixedPlan.replacedPeriods)
        assertTrue(3 in mixedPlan.cancelledSourcePeriods)

        // 6. "First hour COA and second hour DAA tomorrow"
        val firstSecondMsg = MessageEntity(
            id = 505L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "First hour COA and second hour DAA tomorrow",
            timestamp = monMorning + 40_000L,
            category = MessageCategory.CLASS_REPLACED,
            dedupHash = "st6"
        )
        val fsPlan = replEngine.processReplacementMessage(firstSecondMsg, null)
        assertEquals(listOf(1, 2), fsPlan.replacedPeriods)

        // 7. Also verify generic lab cancellation still cancels full lab block on Wed (AI Lab P1-2)
        val wedMorning = ZonedDateTime.of(2026, 12, 23, 8, 30, 0, 0, zone).toInstant().toEpochMilli()
        val cancelEngine = TimetableCancellationEngine(timetableDao, cancelDao, zone, overrideDao)
        val labCancelMsg = MessageEntity(
            id = 506L,
            groupName = "S4 CSE B",
            sender = "CR",
            text = "Lab postponed today",
            timestamp = wedMorning,
            category = MessageCategory.CLASS_CANCELLED,
            dedupHash = "st7"
        )
        val labCancelPlan = cancelEngine.processCancellationMessage(labCancelMsg, null, selectedElective = ElectiveCatalog.findById("23MAL230"))
        assertEquals(listOf(1, 2), labCancelPlan.cancellations.mapNotNull { it.periodNumber }.sorted())
    }
}

private class FakeStressTimetableDao(initial: List<TimetableSlotEntity>) : TimetableDao {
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

private class FakeStressDateSlotOverrideDao : DateSlotOverrideDao {
    private val list = mutableListOf<DateSlotOverrideEntity>()
    private val flow = MutableStateFlow<List<DateSlotOverrideEntity>>(emptyList())
    private var nextId = 1L

    override fun observeAll(): Flow<List<DateSlotOverrideEntity>> = flow
    override suspend fun getForDate(dateIso: String): List<DateSlotOverrideEntity> =
        list.filter { it.dateIso == dateIso }.sortedBy { it.periodNumber }
    override suspend fun insert(override: DateSlotOverrideEntity): Long {
        val id = nextId++
        list.add(override.copy(id = id))
        flow.value = list.toList()
        return id
    }
    override suspend fun deleteByBatchDateAndPeriod(batchId: String, dateIso: String, periodNumber: Int) {
        list.removeAll { it.batchId == batchId && it.dateIso == dateIso && it.periodNumber == periodNumber }
        flow.value = list.toList()
    }
    override suspend fun deleteByDateAndPeriod(dateIso: String, periodNumber: Int) {
        list.removeAll { it.dateIso == dateIso && it.periodNumber == periodNumber }
        flow.value = list.toList()
    }
    override suspend fun deleteBySourceMessageId(messageId: Long) {
        list.removeAll { it.sourceMessageId == messageId }
        flow.value = list.toList()
    }
}

private class FakeStressCancellationDao : ClassCancellationDao {
    private val list = mutableListOf<ClassCancellationEntity>()
    private val flow = MutableStateFlow<List<ClassCancellationEntity>>(emptyList())
    private var nextId = 1L

    override fun observeActive(): Flow<List<ClassCancellationEntity>> = flow
    override suspend fun getActiveForDate(dateIso: String): List<ClassCancellationEntity> =
        list.filter { it.dateIso == dateIso && it.isActive }
    override suspend fun insert(cancellation: ClassCancellationEntity): Long {
        val id = nextId++
        list.add(cancellation.copy(id = id))
        flow.value = list.filter { it.isActive }
        return id
    }
    override suspend fun setActive(id: Long, active: Boolean) {
        val idx = list.indexOfFirst { it.id == id }
        if (idx >= 0) {
            list[idx] = list[idx].copy(isActive = active)
            flow.value = list.filter { it.isActive }
        }
    }
    override suspend fun deleteBySourceMessageId(messageId: Long) {
        list.removeAll { it.sourceMessageId == messageId }
        flow.value = list.filter { it.isActive }
    }
    override suspend fun deleteByDateAndPeriod(dateIso: String, periodNumber: Int) {
        list.removeAll { it.dateIso == dateIso && it.periodNumber == periodNumber }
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
    override suspend fun deleteMatching(dateIso: String, subjectCode: String, periodNumber: Int?) {
        list.removeAll { it.dateIso == dateIso && it.subjectCode == subjectCode && it.periodNumber == periodNumber }
        flow.value = list.filter { it.isActive }
    }
}
