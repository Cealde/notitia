package com.notitia.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.notitia.app.AppContainer
import com.notitia.app.data.local.ClassCancellationEntity
import com.notitia.app.data.local.DateSlotOverrideDao
import com.notitia.app.data.local.DateSlotOverrideEntity
import com.notitia.app.data.local.HolidayOverrideDao
import com.notitia.app.data.local.MessageEntity
import com.notitia.app.data.local.TimetableSlotEntity
import com.notitia.app.data.preferences.CseBatch
import com.notitia.app.data.preferences.UserPreferences
import com.notitia.app.data.timetable.TimetablePeriodJson
import com.notitia.app.data.timetable.TimetableRepository
import com.notitia.app.domain.timetable.AcademicCalendar
import com.notitia.app.domain.timetable.ElectiveCatalog
import com.notitia.app.domain.timetable.ElectiveOption
import com.notitia.app.domain.timetable.HallEventParser
import com.notitia.app.domain.timetable.HolidayInfo
import com.notitia.app.domain.timetable.LiveScheduleProgress
import com.notitia.app.domain.timetable.ResolvedTimetableSlot
import com.notitia.app.domain.timetable.TimetableCancellationEngine
import com.notitia.app.domain.timetable.TimetableClockHelper
import com.notitia.app.domain.timetable.TimetableOverrideResolver
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

data class TimetableDayRow(
    val dayKey: String,
    val label: String,
    val date: LocalDate,
    val isToday: Boolean,
    val holiday: HolidayInfo?,
    val slots: List<TimetableSlotEntity>,
    val resolvedSlots: List<ResolvedTimetableSlot> = emptyList()
)

data class TimetableUiState(
    val className: String = "S4 CSE B",
    val defaultRoom: String = "S-102",
    val periods: List<TimetablePeriodJson> = emptyList(),
    val days: List<TimetableDayRow> = emptyList(),
    val isWeekend: Boolean = false,
    val selectedElective: ElectiveOption? = null,
    val liveProgress: LiveScheduleProgress = LiveScheduleProgress(),
    val activeCancellations: List<ClassCancellationEntity> = emptyList(),
    val messagesById: Map<Long, MessageEntity> = emptyMap(),
    val selectedSlot: TimetableSlotEntity? = null,
    val selectedResolvedSlot: ResolvedTimetableSlot? = null,
    val selectedDayRow: TimetableDayRow? = null,
    val todayOnly: Boolean = false,
    val wrapTodayPeriods: Boolean = false
)

class TimetableViewModel(
    private val timetableRepository: TimetableRepository,
    private val userPreferences: UserPreferences,
    holidayOverrideDao: HolidayOverrideDao,
    private val dateSlotOverrideDao: DateSlotOverrideDao,
    messageDao: com.notitia.app.data.local.MessageDao
) : ViewModel() {

    private val selectedSelection = MutableStateFlow<Pair<TimetableDayRow, ResolvedTimetableSlot>?>(null)

    private val clockTicker = flow {
        while (true) {
            emit(LocalDate.now() to LocalTime.now())
            delay(1_000L)
        }
    }

    private val viewOptionsFlow = combine(
        userPreferences.timetableTodayOnly,
        userPreferences.timetableWrapPeriods,
        userPreferences.userRollNumber
    ) { todayOnly, wrapPeriods, userRollNumber ->
        Triple(todayOnly, wrapPeriods, userRollNumber)
    }

    private val overridesComboFlow = combine(
        userPreferences.selectedBatch,
        holidayOverrideDao.observeAll(),
        dateSlotOverrideDao.observeAll()
    ) { batch, holidayOverrides, slotOverrides ->
        Triple(
            batch,
            holidayOverrides.filter { it.batchId == batch.id },
            slotOverrides.filter { it.batchId == batch.id }
        )
    }

    private val baseDataFlow = combine(
        timetableRepository.headerMetadataFlow,
        timetableRepository.slotsFlow,
        timetableRepository.activeCancellationsFlow,
        userPreferences.selectedElectiveId,
        overridesComboFlow
    ) { metadata, slots, cancellations, electiveId, (batch, holidayOverrides, slotOverrides) ->
        val workingOverrides = holidayOverrides.filter { !it.isHoliday }
        TimetableBaseData(
            batch = batch,
            metadata = metadata,
            slots = slots,
            cancellations = cancellations,
            selectedElective = ElectiveCatalog.findById(electiveId),
            overriddenDates = workingOverrides.map { it.dateIso }.toSet(),
            addedHolidays = holidayOverrides.filter { it.isHoliday }.associate { it.dateIso to (it.title ?: "Holiday") },
            templateOverrides = workingOverrides.associate { it.dateIso to it.timetableTemplateDayKey },
            dateSlotOverrides = slotOverrides
        )
    }

    val uiState: StateFlow<TimetableUiState> = combine(
        baseDataFlow,
        messageDao.observeAll(),
        selectedSelection,
        clockTicker,
        viewOptionsFlow
    ) { base, messages, selection, (today, nowTime), (todayOnly, wrapPeriods, userRollNumber) ->
        val isWeekend = today.dayOfWeek == DayOfWeek.SATURDAY || today.dayOfWeek == DayOfWeek.SUNDAY
        val isTodayWorkingWeekend = isWeekend && today.toString() in base.overriddenDates
        val mondayDate = if (isWeekend && !isTodayWorkingWeekend) {
            today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
        } else {
            today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        }

        val daySpecs = listOf(
            "MON" to "MON",
            "TUE" to "TUE",
            "WED" to "WED",
            "THU" to "THU",
            "FRI" to "FRI"
        )

        val slotOverridesByDate = base.dateSlotOverrides.groupBy { it.dateIso }

        val weekdayRows = daySpecs.mapIndexed { index, (key, label) ->
            val date = mondayDate.plusDays(index.toLong())
            val dateIso = date.toString()
            val effectiveDayKey = if (dateIso in base.overriddenDates) {
                base.templateOverrides[dateIso] ?: key
            } else {
                key
            }
            val displayLabel = if (effectiveDayKey != key) "$label ($effectiveDayKey)" else label
            val dayBaseSlots = base.slots.filter { it.dayOfWeek == effectiveDayKey }.sortedBy { it.startPeriod }
            val resolved = TimetableOverrideResolver.resolveDaySlots(
                baseSlots = dayBaseSlots,
                overrides = slotOverridesByDate[dateIso].orEmpty(),
                dayKey = effectiveDayKey
            )
            TimetableDayRow(
                dayKey = effectiveDayKey,
                label = displayLabel,
                date = date,
                isToday = date == today,
                holiday = AcademicCalendar.getHoliday(date, base.overriddenDates, base.addedHolidays),
                slots = resolved.map { it.slot },
                resolvedSlots = resolved
            )
        }

        val weekendRows = listOf(5L to "SAT", 6L to "SUN").mapNotNull { (offset, dayLabel) ->
            val date = mondayDate.plusDays(offset)
            val dateIso = date.toString()
            if (dateIso !in base.overriddenDates) return@mapNotNull null
            val templateKey = base.templateOverrides[dateIso] ?: "FRI"
            val dayBaseSlots = base.slots.filter { it.dayOfWeek == templateKey }.sortedBy { it.startPeriod }
            val resolved = TimetableOverrideResolver.resolveDaySlots(
                baseSlots = dayBaseSlots,
                overrides = slotOverridesByDate[dateIso].orEmpty(),
                dayKey = templateKey
            )
            TimetableDayRow(
                dayKey = templateKey,
                label = "$dayLabel ($templateKey)",
                date = date,
                isToday = date == today,
                holiday = null,
                slots = resolved.map { it.slot },
                resolvedSlots = resolved
            )
        }

        val rows = weekdayRows + weekendRows

        val todayIso = today.toString()
        val effectiveTodayKey = if (todayIso in base.overriddenDates) {
            base.templateOverrides[todayIso]
                ?: TimetableCancellationEngine.dayOfWeekKey(today.dayOfWeek)
                ?: "FRI"
        } else {
            TimetableCancellationEngine.dayOfWeekKey(today.dayOfWeek)
        }
        val todayRow = rows.firstOrNull { it.date == today }
        val todaySlots = when {
            todayRow != null -> todayRow.slots
            effectiveTodayKey != null -> {
                TimetableOverrideResolver.resolveDaySlots(
                    baseSlots = base.slots.filter { it.dayOfWeek == effectiveTodayKey },
                    overrides = slotOverridesByDate[todayIso].orEmpty(),
                    dayKey = effectiveTodayKey
                ).map { it.slot }
            }
            else -> emptyList()
        }
        val batchMessagesById = messages.filter { it.batchId == base.batch.id }.associateBy { it.id }
        val todayCancellations = base.cancellations.filter { it.dateIso == todayIso && it.isActive }
        val todayCancelledPeriods = todayCancellations
            .mapNotNull { it.periodNumber }
            .toSet()
        val hallSourceIds = (todayCancellations.mapNotNull { it.sourceMessageId } +
            slotOverridesByDate[todayIso].orEmpty().mapNotNull { it.sourceMessageId })
            .distinct()
        val activeHallEventsToday = hallSourceIds
            .mapNotNull { batchMessagesById[it] }
            .sortedByDescending { it.timestamp }
            .mapNotNull { msg ->
                val msgTime = java.time.Instant.ofEpochMilli(msg.timestamp).atZone(java.time.ZoneId.systemDefault()).toLocalTime()
                HallEventParser.parseHallSession(
                    text = msg.text,
                    selectedElective = base.selectedElective,
                    activeBatchId = base.batch.id,
                    periodDefinitions = base.metadata.periods,
                    userRollNumber = userRollNumber,
                    referenceTime = msgTime
                )?.takeIf { !it.isVenueChange }
            }
        val liveProgress = TimetableClockHelper.computeLiveProgress(
            todayDate = today,
            nowTime = nowTime,
            periods = base.metadata.periods,
            todaySlots = todaySlots,
            selectedElective = base.selectedElective,
            todayDayKey = effectiveTodayKey,
            overriddenDates = base.overriddenDates,
            addedHolidays = base.addedHolidays,
            defaultRoom = base.metadata.defaultRoom,
            activeCancelledPeriods = todayCancelledPeriods,
            activeHallEventsToday = activeHallEventsToday
        )

        val refreshedSelection = selection?.let { (oldDay, oldResolved) ->
            val newDay = rows.firstOrNull { it.date == oldDay.date } ?: oldDay
            val newResolved = newDay.resolvedSlots.firstOrNull {
                it.slot.startPeriod == oldResolved.slot.startPeriod && it.slot.subjectCode == oldResolved.slot.subjectCode
            } ?: oldResolved
            newDay to newResolved
        }

        TimetableUiState(
            className = base.metadata.className,
            defaultRoom = base.metadata.defaultRoom,
            periods = base.metadata.periods,
            days = rows,
            isWeekend = isWeekend && !isTodayWorkingWeekend,
            selectedElective = base.selectedElective,
            liveProgress = liveProgress,
            activeCancellations = base.cancellations,
            messagesById = batchMessagesById,
            selectedSlot = refreshedSelection?.second?.slot,
            selectedResolvedSlot = refreshedSelection?.second,
            selectedDayRow = refreshedSelection?.first,
            todayOnly = todayOnly,
            wrapTodayPeriods = wrapPeriods
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TimetableUiState())

    fun toggleTodayOnly() {
        val next = !uiState.value.todayOnly
        viewModelScope.launch {
            userPreferences.setTimetableTodayOnly(next)
        }
    }

    fun toggleWrapTodayPeriods() {
        val next = !uiState.value.wrapTodayPeriods
        viewModelScope.launch {
            userPreferences.setTimetableWrapPeriods(next)
        }
    }

    fun selectCell(dayRow: TimetableDayRow, resolved: ResolvedTimetableSlot) {
        selectedSelection.value = dayRow to resolved
    }

    fun dismissSheet() {
        selectedSelection.value = null
    }

    fun toggleCancellation(dayRow: TimetableDayRow, slot: TimetableSlotEntity) {
        viewModelScope.launch {
            timetableRepository.toggleManualCancellation(
                dateIso = dayRow.date.toString(),
                dayOfWeek = dayRow.dayKey,
                slot = slot
            )
        }
    }

    fun revertReplacement(dayRow: TimetableDayRow, resolved: ResolvedTimetableSlot) {
        val msgId = resolved.replacementMessageId
        val dateIso = dayRow.date.toString()
        val batchId = uiState.value.let { _ -> null } // resolved via slot or repository
        viewModelScope.launch {
            if (msgId != null) {
                dateSlotOverrideDao.deleteBySourceMessageId(msgId)
            } else {
                for (p in resolved.slot.startPeriod until (resolved.slot.startPeriod + resolved.slot.span)) {
                    dateSlotOverrideDao.deleteByBatchDateAndPeriod(resolved.slot.batchId, dateIso, p)
                }
            }
        }
    }

    private data class TimetableBaseData(
        val batch: CseBatch,
        val metadata: com.notitia.app.data.timetable.TimetableHeaderMetadata,
        val slots: List<TimetableSlotEntity>,
        val cancellations: List<ClassCancellationEntity>,
        val selectedElective: ElectiveOption?,
        val overriddenDates: Set<String>,
        val addedHolidays: Map<String, String>,
        val templateOverrides: Map<String, String?>,
        val dateSlotOverrides: List<DateSlotOverrideEntity>
    )

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return TimetableViewModel(
                        timetableRepository = container.timetableRepository,
                        userPreferences = container.userPreferences,
                        holidayOverrideDao = container.database.holidayOverrideDao(),
                        dateSlotOverrideDao = container.database.dateSlotOverrideDao(),
                        messageDao = container.database.messageDao()
                    ) as T
                }
            }
    }
}
