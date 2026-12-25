package com.notitia.app

import com.notitia.app.data.local.ClassCancellationDao
import com.notitia.app.data.local.ClassCancellationEntity
import com.notitia.app.data.local.DateSlotOverrideDao
import com.notitia.app.data.local.DateSlotOverrideEntity
import com.notitia.app.data.local.MessageCategory
import com.notitia.app.data.local.MessageEntity
import com.notitia.app.data.local.TimetableDao
import com.notitia.app.data.local.TimetableSlotEntity
import com.notitia.app.data.preferences.CseBatch
import com.notitia.app.data.timetable.TimetableDocumentJson
import com.notitia.app.data.timetable.TimetableHeaderMetadata
import com.notitia.app.domain.classifier.RuleBasedMessageClassifier
import com.notitia.app.domain.timetable.RoomExtractor
import com.notitia.app.domain.timetable.TimetableClockHelper
import com.notitia.app.domain.timetable.TimetableOverrideResolver
import com.notitia.app.domain.timetable.TimetableReplacementEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class ClassroomChangeFiveHundredTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    private val json = Json { ignoreUnknownKeys = true }
    private val classifier = RuleBasedMessageClassifier(zone)

    private fun loadBatchDoc(batch: CseBatch): TimetableDocumentJson {
        val candidates = listOf(
            File("src/main/assets/${batch.assetFileName}"),
            File("app/src/main/assets/${batch.assetFileName}")
        )
        val file = candidates.first { it.exists() }
        return json.decodeFromString(file.readText())
    }

    @Test
    fun screenshotClassroomMessagesAndDefaultTheoryRoomsAndFloorGuidanceWork() = runTest {
        val docD = loadBatchDoc(CseBatch.D)
        val slotsD = docD.toEntities(batchId = "D")
        val timetableDao = FakeRoomTimetableDao(slotsD)
        val overrideDao = FakeRoomOverrideDao()
        val cancelDao = FakeRoomCancelDao()
        val engine = TimetableReplacementEngine(timetableDao, overrideDao, cancelDao, zone)

        // Monday Dec 7, 2026 at 10:47 AM -> Today P9 in D is ADM; Thu Dec 10 at 11:52 AM -> regular instructional day
        val monMorning = ZonedDateTime.of(2026, 12, 7, 10, 47, 0, 0, zone).toInstant().toEpochMilli()
        val thuMorning = ZonedDateTime.of(2026, 12, 10, 11, 52, 0, 0, zone).toInstant().toEpochMilli()

        // 1. Screenshot 1: "Today's 4:00-4:50 hour will be handed by Bindhya miss in A207B"
        val s1Text = "Today's 4:00-4:50 hour will be handed by Bindhya miss in A207B"
        assertEquals(MessageCategory.CLASS_REPLACED, classifier.classify(s1Text, monMorning).category)
        val s1Plan = engine.processReplacementMessage(
            MessageEntity(id = 1L, groupName = "S4 CSE D", sender = "Dhanya", text = s1Text, timestamp = monMorning, category = MessageCategory.CLASS_REPLACED, dedupHash = "s1", batchId = "D"),
            mappedGroupSubjectCode = null,
            batchId = "D",
            defaultRoom = "S-103"
        )
        assertEquals(listOf(9), s1Plan.replacedPeriods)
        assertEquals("A207B", s1Plan.overrides.first().room)
        assertEquals("ADM", s1Plan.overrides.first().subjectCode)
        assertTrue(s1Plan.sourceCancellations.isEmpty())
        assertEquals("Head to A207B, on the 2nd floor", RoomExtractor.formatGuidanceText("A207B"))

        // 2. Screenshot 2: "Tomorrow's discrete hour will be taken from 11:40-12:30\nClassroom:A201A"
        val s2Text = "Tomorrow's discrete hour will be taken from 11:40-12:30\nClassroom:A201A"
        assertEquals(MessageCategory.CLASS_REPLACED, classifier.classify(s2Text, monMorning).category)
        val s2Plan = engine.processReplacementMessage(
            MessageEntity(id = 2L, groupName = "S4 CSE D", sender = "CR", text = s2Text, timestamp = monMorning, category = MessageCategory.CLASS_REPLACED, dedupHash = "s2", batchId = "D"),
            mappedGroupSubjectCode = null,
            batchId = "D",
            defaultRoom = "S-103"
        )
        assertEquals("2026-12-08", s2Plan.targetDate.toString())
        assertEquals(listOf(4), s2Plan.replacedPeriods)
        assertEquals("A201A", s2Plan.overrides.first().room)
        assertEquals("Head to A201A, on the 2nd floor", RoomExtractor.formatGuidanceText("A201A"))

        // 3. Screenshot 3 on Thu Dec 10 (where P5 is 23CSE401 and P6 is LB in D): "Classrooms:\n5th hour: N101\n6th hour: A207A"
        val s3Text = "Classrooms:\n5th hour: N101\n6th hour: A207A"
        assertEquals(MessageCategory.CLASS_REPLACED, classifier.classify(s3Text, thuMorning).category)
        val s3Plan = engine.processReplacementMessage(
            MessageEntity(id = 3L, groupName = "S4 CSE D", sender = "Siddarth", text = s3Text, timestamp = thuMorning, category = MessageCategory.CLASS_REPLACED, dedupHash = "s3", batchId = "D"),
            mappedGroupSubjectCode = null,
            batchId = "D",
            defaultRoom = "S-103"
        )
        assertEquals(listOf(5), s3Plan.replacedPeriods) // P5 in D on Thu is 23CSE401, P6 is LB (skipped cleanly)
        assertEquals("N101", s3Plan.overrides.first().room)
        assertEquals("Head to N101, on the 1st floor", RoomExtractor.formatGuidanceText("N101"))

        // 4. Live progress defaults blank theory classes to batch defaultRoom ("S-103" for D, "S-102" for B)
        // Mon Dec 7 P6 (1:30 PM) in Batch D is 23CSE211 with blank room -> should default to "S-103" -> 1st floor
        val monAfternoonProgress = TimetableClockHelper.computeLiveProgress(
            todayDate = LocalDate.of(2026, 12, 7),
            nowTime = LocalTime.of(13, 30),
            periods = TimetableHeaderMetadata.defaultPeriods(),
            todaySlots = slotsD.filter { it.dayOfWeek == "MON" },
            selectedElective = null,
            todayDayKey = "MON",
            defaultRoom = "S-103"
        )
        assertEquals("S-103", monAfternoonProgress.currentRoom)
        assertEquals("Head to S-103, on the 1st floor", monAfternoonProgress.roomGuidanceText)

        // Floor test for S304 & A203
        assertEquals("Head to S304, on the 3rd floor", RoomExtractor.formatGuidanceText("S304"))
        assertEquals("Head to A203, on the 2nd floor", RoomExtractor.formatGuidanceText("A203"))
        assertEquals("Head to A402, on the 4th floor", RoomExtractor.formatGuidanceText("A402"))
    }

    @Test
    fun fiveHundredClassroomChangeMessagesFineTunedWithoutPoisoningBaseline() = runTest {
        val slotsByBatch = CseBatch.entries.associateWith { batch -> loadBatchDoc(batch).toEntities(batch.id) }
        val rooms = listOf("A207B", "A201A", "N101", "A207A", "S304A", "S304B", "S302", "N306", "N203", "A201C", "A402", "S309 A", "A307 A&C")
        val timeWindows = listOf(
            1 to "9:00-9:50",
            2 to "9:50-10:40",
            3 to "10:50-11:40",
            4 to "11:40-12:30",
            6 to "1:20-2:10",
            7 to "2:10-3:00",
            8 to "3:10-4:00",
            9 to "4:00-4:50"
        )
        val subjects = listOf(
            "23CSE211" to "DAA",
            "23CSE213" to "COA",
            "23CSE214" to "OS",
            "23MAT216" to "Probability",
            "23CSE401" to "AI"
        )
        val weekdays = listOf(
            "today" to LocalDate.of(2026, 12, 7),
            "tomorrow" to LocalDate.of(2026, 12, 8),
            "Wednesday" to LocalDate.of(2026, 12, 9),
            "Thursday" to LocalDate.of(2026, 12, 10)
        )
        val monMorning = ZonedDateTime.of(2026, 12, 7, 9, 30, 0, 0, zone).toInstant().toEpochMilli()

        var testedRoomCases = 0
        for (i in 0 until 500) {
            val batch = CseBatch.entries[i % CseBatch.entries.size]
            val slots = slotsByBatch.getValue(batch)
            val dao = FakeRoomTimetableDao(slots)
            val ovrDao = FakeRoomOverrideDao()
            val canDao = FakeRoomCancelDao()
            val engine = TimetableReplacementEngine(dao, ovrDao, canDao, zone)

            val room = rooms[i % rooms.size]
            val (period, window) = timeWindows[i % timeWindows.size]
            val (subjCode, subjAlias) = subjects[i % subjects.size]
            val (dayWord, expectedDate) = weekdays[i % weekdays.size]
            val dayKey = expectedDate.dayOfWeek.name.take(3)
            val baseSlotAtPeriod = slots.first { it.dayOfWeek == dayKey && period in it.startPeriod until (it.startPeriod + it.span) }

            val text = when (i % 8) {
                0 -> "$dayWord's $window hour will be handled by faculty in $room"
                1 -> "$dayWord's ${period}th hour will be taken from $window\nClassroom:$room"
                2 -> "$dayWord Classrooms:\n${period}th hour: $room"
                3 -> "$dayWord ${period}th hr $subjAlias in $room"
                4 -> "$dayWord ${period}th hour shifted to $room"
                5 -> "Room change for $dayWord ${period}th period -> $room"
                6 -> "$dayWord $window $subjAlias class in classroom $room"
                else -> "Head to $room for $dayWord's $window hour"
            }

            val cls = classifier.classify(text, monMorning)
            assertEquals("Case $i failed classification: $text", MessageCategory.CLASS_REPLACED, cls.category)

            val msg = MessageEntity(
                id = (i + 1).toLong(),
                groupName = batch.className,
                sender = "CR",
                text = text,
                timestamp = monMorning,
                category = cls.category,
                dedupHash = "case_$i",
                batchId = batch.id
            )
            val plan = engine.processReplacementMessage(
                message = msg,
                mappedGroupSubjectCode = null,
                batchId = batch.id,
                defaultRoom = batch.defaultRoom
            )

            val hasSubjectNamed = (i % 8 == 3 || i % 8 == 6)
            if (!baseSlotAtPeriod.isBreak || hasSubjectNamed) {
                assertTrue("Case $i expected override for [$text]", period in plan.replacedPeriods)
                val resolved = TimetableOverrideResolver.resolveDaySlots(
                    baseSlots = slots.filter { it.dayOfWeek == dayKey },
                    overrides = ovrDao.getForDate(expectedDate.toString()),
                    dayKey = dayKey
                )
                val updatedSlot = resolved.first { period in it.slot.startPeriod until (it.slot.startPeriod + it.slot.span) }
                assertEquals("Case $i wrong room on [$text]", room, updatedSlot.slot.room)
                if (hasSubjectNamed) {
                    assertEquals("Case $i wrong subject on [$text]", subjCode, updatedSlot.slot.subjectCode)
                }
                assertTrue("Room-only shift $i must not cancel other slots: [$text]", plan.sourceCancellations.isEmpty())
                val floor = RoomExtractor.floorNumber(room)
                val guidance = RoomExtractor.formatGuidanceText(room)
                assertTrue(floor != null && guidance!!.contains("floor"))
            }
            testedRoomCases++
        }
        assertEquals(500, testedRoomCases)

        // Baseline integrity / non-poisoning checks
        val junkWithRooms = listOf(
            "Meet me near A207A after college",
            "Webinar on Cloud Computing in S304B today, register now",
            "Found someone's bottle in N101",
            "Left my charger in A201C",
            "Seminar venue: A402 today 2:00-3:00"
        )
        junkWithRooms.forEach { junk ->
            val cat = classifier.classify(junk, monMorning).category
            assertNotEquals("Junk poisoned classifier as CLASS_REPLACED: $junk", MessageCategory.CLASS_REPLACED, cat)
        }

        val baselineChecks = listOf(
            "Submit DAA assignment in N101 by 5pm" to MessageCategory.ASSIGNMENT,
            "OS class in S304A is cancelled today" to MessageCategory.CLASS_CANCELLED,
            "Is tomorrow's class in A207B?" to MessageCategory.QUESTION,
            "No holiday tomorrow" to MessageCategory.NO_HOLIDAY,
            "Tomorrow is declared a holiday" to MessageCategory.HOLIDAY
        )
        baselineChecks.forEach { (msg, expected) ->
            assertEquals("Baseline broken for: $msg", expected, classifier.classify(msg, monMorning).category)
        }
    }

    private class FakeRoomTimetableDao(private val slots: List<TimetableSlotEntity>) : TimetableDao {
        private val flow = MutableStateFlow(slots)
        override fun observeAll(): Flow<List<TimetableSlotEntity>> = flow
        override suspend fun getSlotsForDay(dayOfWeek: String): List<TimetableSlotEntity> =
            slots.filter { it.dayOfWeek == dayOfWeek }
        override suspend fun getAllSnapshot(): List<TimetableSlotEntity> = slots
        override suspend fun count(): Int = slots.size
        override suspend fun countForBatch(batchId: String): Int = slots.count { it.batchId == batchId }
        override suspend fun insertAll(slots: List<TimetableSlotEntity>) {}
        override suspend fun update(slot: TimetableSlotEntity) {}
        override suspend fun clearAll() {}
        override suspend fun clearBatch(batchId: String) {}
    }

    private class FakeRoomOverrideDao : DateSlotOverrideDao {
        private val items = mutableListOf<DateSlotOverrideEntity>()
        private val flow = MutableStateFlow<List<DateSlotOverrideEntity>>(emptyList())
        private var nextId = 1L

        override fun observeAll(): Flow<List<DateSlotOverrideEntity>> = flow
        override suspend fun getForDate(dateIso: String): List<DateSlotOverrideEntity> = items.filter { it.dateIso == dateIso }
        override suspend fun insert(override: DateSlotOverrideEntity): Long {
            val saved = if (override.id == 0L) override.copy(id = nextId++) else override
            items.add(saved)
            flow.value = items.toList()
            return saved.id
        }
        override suspend fun deleteByDateAndPeriod(dateIso: String, periodNumber: Int) {
            items.removeAll { it.dateIso == dateIso && it.periodNumber == periodNumber }
            flow.value = items.toList()
        }
        override suspend fun deleteByBatchDateAndPeriod(batchId: String, dateIso: String, periodNumber: Int) {
            items.removeAll { it.batchId == batchId && it.dateIso == dateIso && it.periodNumber == periodNumber }
            flow.value = items.toList()
        }
        override suspend fun deleteBySourceMessageId(sourceMessageId: Long) {
            items.removeAll { it.sourceMessageId == sourceMessageId }
            flow.value = items.toList()
        }
    }

    private class FakeRoomCancelDao : ClassCancellationDao {
        private val items = mutableListOf<ClassCancellationEntity>()
        private val flow = MutableStateFlow<List<ClassCancellationEntity>>(emptyList())
        private var nextId = 1L

        override fun observeActive(): Flow<List<ClassCancellationEntity>> = flow
        override suspend fun getActiveForDate(dateIso: String): List<ClassCancellationEntity> =
            items.filter { it.dateIso == dateIso && it.isActive }
        override suspend fun insert(cancellation: ClassCancellationEntity): Long {
            val saved = if (cancellation.id == 0L) cancellation.copy(id = nextId++) else cancellation
            items.add(saved)
            flow.value = items.filter { it.isActive }
            return saved.id
        }
        override suspend fun setActive(id: Long, active: Boolean) {}
        override suspend fun deleteMatching(dateIso: String, subjectCode: String, periodNumber: Int?) {}
        override suspend fun deleteMatchingForBatch(batchId: String, dateIso: String, subjectCode: String, periodNumber: Int?) {}
        override suspend fun deleteByDateAndPeriod(dateIso: String, periodNumber: Int) {
            items.removeAll { it.dateIso == dateIso && it.periodNumber == periodNumber }
        }
        override suspend fun deleteByBatchDateAndPeriod(batchId: String, dateIso: String, periodNumber: Int) {
            items.removeAll { it.batchId == batchId && it.dateIso == dateIso && it.periodNumber == periodNumber }
        }
        override suspend fun deleteBySourceMessageId(sourceMessageId: Long) {}
    }
}
