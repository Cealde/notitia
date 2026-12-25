package com.notitia.app.data.timetable

import android.content.Context
import androidx.room.withTransaction
import com.notitia.app.data.local.ClassCancellationDao
import com.notitia.app.data.local.ClassCancellationEntity
import com.notitia.app.data.local.NotitiaDatabase
import com.notitia.app.data.local.TimetableDao
import com.notitia.app.data.local.TimetableSlotEntity
import com.notitia.app.data.preferences.CseBatch
import com.notitia.app.data.preferences.UserPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class TimetableHeaderMetadata(
    val className: String = "S4 CSE B",
    val defaultRoom: String = "S-102",
    val periods: List<TimetablePeriodJson> = defaultPeriods()
) {
    companion object {
        fun defaultPeriods(): List<TimetablePeriodJson> = listOf(
            TimetablePeriodJson(1, "9.00-9.50"),
            TimetablePeriodJson(2, "9.50-10.40"),
            TimetablePeriodJson(3, "10.50-11.40"),
            TimetablePeriodJson(4, "11.40-12.30"),
            TimetablePeriodJson(5, "12.30-1.20"),
            TimetablePeriodJson(6, "1.20-2.10"),
            TimetablePeriodJson(7, "2.10-3.00"),
            TimetablePeriodJson(8, "3.10-4.00"),
            TimetablePeriodJson(9, "4.00-4.50")
        )
    }
}

class TimetableRepository(
    private val context: Context,
    private val database: NotitiaDatabase,
    private val timetableDao: TimetableDao,
    private val cancellationDao: ClassCancellationDao,
    private val userPreferences: UserPreferences
) {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val slotsFlow: Flow<List<TimetableSlotEntity>> = userPreferences.selectedBatch.flatMapLatest { batch ->
        timetableDao.observeAll().map { all -> all.filter { it.batchId == batch.id } }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val activeCancellationsFlow: Flow<List<ClassCancellationEntity>> = userPreferences.selectedBatch.flatMapLatest { batch ->
        cancellationDao.observeActive().map { all -> all.filter { it.batchId == batch.id } }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val headerMetadataFlow: Flow<TimetableHeaderMetadata> = userPreferences.selectedBatch.flatMapLatest { batch ->
        userPreferences.timetableMetadataJsonForBatch(batch.id).map { raw ->
            val fallback = TimetableHeaderMetadata(
                className = batch.className,
                defaultRoom = batch.defaultRoom
            )
            if (raw.isNullOrBlank()) {
                fallback
            } else {
                runCatching { json.decodeFromString<TimetableHeaderMetadata>(raw) }
                    .getOrDefault(fallback)
            }
        }
    }

    private val initMutex = Mutex()

    suspend fun ensureInitialized() {
        initMutex.withLock {
            for (batch in CseBatch.entries) {
                if (timetableDao.countForBatch(batch.id) == 0) {
                    val raw = withContext(Dispatchers.IO) {
                        context.assets.open(batch.assetFileName).bufferedReader().use { it.readText() }
                    }
                    importTimetableJson(raw, targetBatch = batch).getOrThrow()
                }
            }
            // One-time sync if Batch D was previously seeded with old TUE P3/P9 slots
            val batchDSlots = timetableDao.getSlotsForDay("TUE").filter { it.batchId == CseBatch.D.id }
            val hasOldTueP3 = batchDSlots.any { it.startPeriod == 3 && it.subjectCode == "TUTORIAL" }
            val hasOldTueP9 = batchDSlots.any { it.startPeriod == 9 && it.subjectCode == "23CSE211" }
            if (hasOldTueP3 && hasOldTueP9) {
                val raw = withContext(Dispatchers.IO) {
                    context.assets.open(CseBatch.D.assetFileName).bufferedReader().use { it.readText() }
                }
                importTimetableJson(raw, targetBatch = CseBatch.D).getOrThrow()
            }
        }
    }

    suspend fun ensureBatchInitialized(batch: CseBatch) {
        initMutex.withLock {
            if (timetableDao.countForBatch(batch.id) == 0) {
                val raw = withContext(Dispatchers.IO) {
                    context.assets.open(batch.assetFileName).bufferedReader().use { it.readText() }
                }
                importTimetableJson(raw, targetBatch = batch).getOrThrow()
            }
        }
    }

    suspend fun resetToDefault() {
        val activeBatch = userPreferences.selectedBatch.first()
        val raw = withContext(Dispatchers.IO) {
            context.assets.open(activeBatch.assetFileName).bufferedReader().use { it.readText() }
        }
        importTimetableJson(raw, targetBatch = activeBatch).getOrThrow()
    }

    suspend fun updateSlot(slot: TimetableSlotEntity) {
        timetableDao.update(slot)
    }

    suspend fun replaceDayHour(
        dayOfWeek: String,
        targetPeriod: Int,
        span: Int,
        subjectCode: String,
        title: String,
        room: String,
        colorHex: String,
        isBreak: Boolean
    ) {
        val safeSpan = span.coerceIn(1, 10 - targetPeriod)
        val coveredEnd = targetPeriod + safeSpan
        val activeBatchId = userPreferences.selectedBatch.first().id
        database.withTransaction {
            val allSlots = timetableDao.observeAll().first().filter { it.batchId == activeBatchId }
            val otherDays = allSlots.filter { it.dayOfWeek != dayOfWeek }
            val daySlots = allSlots.filter { it.dayOfWeek == dayOfWeek }

            val rebuiltDay = mutableListOf<TimetableSlotEntity>()
            for (existing in daySlots) {
                val existingEnd = existing.startPeriod + existing.span
                val overlaps = existing.startPeriod < coveredEnd && existingEnd > targetPeriod
                if (!overlaps) {
                    rebuiltDay.add(existing)
                } else {
                    // Preserve any non-overlapping individual periods around the modified range
                    for (p in existing.startPeriod until existingEnd) {
                        if (p < targetPeriod || p >= coveredEnd) {
                            rebuiltDay.add(
                                existing.copy(
                                    id = 0L,
                                    startPeriod = p,
                                    span = 1,
                                    batchId = activeBatchId
                                )
                            )
                        }
                    }
                }
            }
            rebuiltDay.add(
                TimetableSlotEntity(
                    dayOfWeek = dayOfWeek,
                    startPeriod = targetPeriod,
                    span = safeSpan,
                    subjectCode = subjectCode.trim().ifEmpty { "FREE" },
                    title = title.trim().ifEmpty { subjectCode.trim() },
                    room = room.trim(),
                    colorHex = colorHex.trim().ifEmpty { "#FFFFFF" },
                    isBreak = isBreak,
                    batchId = activeBatchId
                )
            )

            timetableDao.clearBatch(activeBatchId)
            timetableDao.insertAll(
                (otherDays + rebuiltDay.sortedBy { it.startPeriod }).map { it.copy(id = 0L, batchId = activeBatchId) }
            )
        }
    }

    suspend fun toggleManualCancellation(
        dateIso: String,
        dayOfWeek: String,
        slot: TimetableSlotEntity
    ) {
        if (slot.isBreak) return
        val activeBatchId = userPreferences.selectedBatch.first().id
        val existingForDate = cancellationDao.getActiveForDate(dateIso).filter { it.batchId == activeBatchId }
        val matching = existingForDate.filter { c ->
            c.subjectCode == slot.subjectCode &&
                (c.periodNumber == null || (c.periodNumber >= slot.startPeriod && c.periodNumber < slot.startPeriod + slot.span))
        }
        if (matching.isNotEmpty()) {
            matching.forEach { cancellationDao.setActive(it.id, false) }
        } else {
            for (p in slot.startPeriod until (slot.startPeriod + slot.span)) {
                cancellationDao.insert(
                    ClassCancellationEntity(
                        dateIso = dateIso,
                        dayOfWeek = dayOfWeek,
                        subjectCode = slot.subjectCode,
                        periodNumber = p,
                        sourceMessageId = null,
                        isActive = true,
                        batchId = activeBatchId
                    )
                )
            }
        }
    }

    suspend fun clearCancellation(cancellationId: Long) {
        cancellationDao.setActive(cancellationId, false)
    }

    suspend fun exportTimetableJson(): String {
        val metadata = headerMetadataFlow.first()
        val entities = slotsFlow.first()
        val doc = TimetableDocumentJson.fromEntities(
            className = metadata.className,
            defaultRoom = metadata.defaultRoom,
            periods = metadata.periods,
            entities = entities
        )
        return json.encodeToString(doc)
    }

    suspend fun importTimetableJson(rawJson: String, targetBatch: CseBatch? = null): Result<Unit> = runCatching {
        val resolvedBatch = targetBatch ?: userPreferences.selectedBatch.first()
        val doc = json.decodeFromString<TimetableDocumentJson>(rawJson)
        val entities = doc.toEntities(batchId = resolvedBatch.id)
        require(entities.isNotEmpty()) { "Timetable JSON contains no schedule slots." }

        val metadata = TimetableHeaderMetadata(
            className = doc.className,
            defaultRoom = doc.defaultRoom,
            periods = doc.periods.ifEmpty { TimetableHeaderMetadata.defaultPeriods() }
        )
        database.withTransaction {
            timetableDao.clearBatch(resolvedBatch.id)
            timetableDao.insertAll(entities)
        }
        userPreferences.setTimetableMetadataForBatch(resolvedBatch.id, json.encodeToString(metadata))
    }
}
