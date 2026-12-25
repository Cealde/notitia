package com.notitia.app

import com.notitia.app.data.preferences.CseBatch
import com.notitia.app.data.timetable.TimetableDocumentJson
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class TimetableJsonSchemaTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun loadAsset(fileName: String): TimetableDocumentJson {
        val candidates = listOf(
            File("src/main/assets/$fileName"),
            File("app/src/main/assets/$fileName")
        )
        val file = candidates.first { it.exists() }
        return json.decodeFromString(file.readText())
    }

    @Test
    fun allFourBatchTimetablesParseAndCoverAllNinePeriodsPerDay() {
        val days = listOf("MON", "TUE", "WED", "THU", "FRI")
        for (batch in CseBatch.entries) {
            val doc = loadAsset(batch.assetFileName)
            assertEquals(batch.className, doc.className)
            assertEquals(batch.defaultRoom, doc.defaultRoom)
            assertEquals(9, doc.periods.size)

            days.forEach { day ->
                val slots = doc.schedule[day].orEmpty()
                val coveredPeriods = slots.flatMap { slot ->
                    (slot.startPeriod until (slot.startPeriod + slot.span)).toList()
                }
                assertEquals("Expected periods 1..9 on $day for ${batch.className}", (1..9).toList(), coveredPeriods)
            }

            val entities = doc.toEntities(batchId = batch.id)
            assertEquals(batch.id, entities.first().batchId)
        }
    }

    @Test
    fun batchSchedulesDifferAccuratelyFromProvidedImages() {
        val a = loadAsset(CseBatch.A.assetFileName)
        val b = loadAsset(CseBatch.B.assetFileName)
        val c = loadAsset(CseBatch.C.assetFileName)
        val d = loadAsset(CseBatch.D.assetFileName)

        // Batch A: Mon P1 = SELF_LEARNING, Mon P8-9 = OS Lab (span 2), Fri P6-8 = DSA (span 3)
        assertEquals("SELF_LEARNING", a.schedule["MON"]!!.first().subjectCode)
        assertEquals(2, a.schedule["MON"]!!.last().span)
        assertEquals("23CSE214", a.schedule["MON"]!!.last().subjectCode)
        assertEquals(3, a.schedule["FRI"]!!.first { it.startPeriod == 6 }.span)

        // Batch B: Thu P1-3 = DSA (span 3)
        assertEquals(3, b.schedule["THU"]!!.first { it.startPeriod == 1 }.span)

        // Batch C: Mon P6-7 = 23MAT216 (span 2), Tue P8-9 = OS Lab (span 2), Fri P6-8 = DSA (span 3)
        assertEquals(2, c.schedule["MON"]!!.first { it.startPeriod == 6 }.span)
        assertEquals("23CSE214", c.schedule["TUE"]!!.first { it.startPeriod == 8 }.subjectCode)
        assertEquals(3, c.schedule["FRI"]!!.first { it.startPeriod == 6 }.span)

        // Batch D: Mon P3-4 = OS Lab (span 2), Tue P3 = 23CSE211 (A201C), Tue P9 = TUTORIAL, Thu P1-3 = DSA (span 3), Fri P1-2 = 23MAT216 (span 2)
        assertEquals(2, d.schedule["MON"]!!.first { it.startPeriod == 3 }.span)
        val dTueP3 = d.schedule["TUE"]!!.first { it.startPeriod == 3 }
        assertEquals("23CSE211", dTueP3.subjectCode)
        assertEquals("A201C", dTueP3.room)
        assertEquals("TUTORIAL", d.schedule["TUE"]!!.first { it.startPeriod == 9 }.subjectCode)
        assertEquals(3, d.schedule["THU"]!!.first { it.startPeriod == 1 }.span)
        assertEquals("23MAT216", d.schedule["FRI"]!!.first { it.startPeriod == 1 }.subjectCode)
    }
}
