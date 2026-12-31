package com.notitia.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.notitia.app.AppContainer
import com.notitia.app.data.local.BringReminderDao
import com.notitia.app.data.local.BringReminderEntity
import com.notitia.app.data.local.HolidayOverrideDao
import com.notitia.app.data.local.MessageCategory
import com.notitia.app.data.local.TodoDao
import com.notitia.app.data.local.TodoItemEntity
import com.notitia.app.data.preferences.CseBatch
import com.notitia.app.data.preferences.UserPreferences
import com.notitia.app.domain.ingestion.MessageIngestionCoordinator
import com.notitia.app.domain.reminder.DeadlineReminderScheduler
import com.notitia.app.domain.timetable.AcademicCalendar
import com.notitia.app.domain.timetable.ElectiveCatalog
import com.notitia.app.domain.timetable.ElectiveOption
import com.notitia.app.domain.timetable.HolidayInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.abs

data class CalendarUiState(
    val currentMonth: YearMonth = YearMonth.now(),
    val selectedDate: LocalDate = LocalDate.now(),
    val selectedDateHoliday: HolidayInfo? = null,
    val overriddenDates: Set<String> = emptySet(),
    val addedHolidays: Map<String, String> = emptyMap(),
    val reminderLeadHours: Float = 12f,
    val selectedElective: ElectiveOption? = null,
    val deadlinesByDate: Map<LocalDate, List<TodoItemEntity>> = emptyMap(),
    val necessitiesByDate: Map<LocalDate, List<BringReminderEntity>> = emptyMap(),
    val selectedDateDeadlines: List<TodoItemEntity> = emptyList(),
    val selectedDateAssignments: List<TodoItemEntity> = emptyList(),
    val selectedDateTests: List<TodoItemEntity> = emptyList(),
    val selectedDateNecessities: List<BringReminderEntity> = emptyList(),
    val upcomingDeadlines: List<TodoItemEntity> = emptyList()
)

class CalendarViewModel(
    private val coordinator: MessageIngestionCoordinator,
    private val todoDao: TodoDao,
    private val reminderScheduler: DeadlineReminderScheduler,
    holidayOverrideDao: HolidayOverrideDao,
    bringReminderDao: BringReminderDao,
    userPreferences: UserPreferences
) : ViewModel() {

    private val currentMonth = MutableStateFlow(YearMonth.now())
    private val selectedDate = MutableStateFlow(LocalDate.now())
    private val optimisticDoneMap = MutableStateFlow<Map<Long, Boolean>>(emptyMap())
    private val pendingDoneJobs = mutableMapOf<Long, Job>()

    private val controlFlow = combine(
        currentMonth,
        selectedDate,
        optimisticDoneMap,
        userPreferences.reminderLeadHours,
        userPreferences.selectedElectiveId
    ) { month, date, doneMap, leadHours, electiveId ->
        CalendarBaseControlState(month, date, doneMap, leadHours, ElectiveCatalog.findById(electiveId))
    }.combine(userPreferences.selectedBatch) { base, batch ->
        CalendarControlState(base.month, base.date, base.doneMap, base.leadHours, base.elective, batch)
    }

    val uiState: StateFlow<CalendarUiState> = combine(
        todoDao.observeAll(),
        holidayOverrideDao.observeAll(),
        bringReminderDao.observeAll(),
        controlFlow
    ) { todosRaw, overridesRaw, bringsRaw, ctrl ->
        val decayCutoff = System.currentTimeMillis() - TasksViewModel.DONE_DECAY_MILLIS
        val todos = todosRaw.filter {
            it.batchId == ctrl.batch.id &&
                (!it.isDone || it.completedAtMillis == null || it.completedAtMillis > decayCutoff)
        }
        val overrides = overridesRaw.filter { it.batchId == ctrl.batch.id }
        val zone = ZoneId.systemDefault()
        val overriddenDates = overrides.filter { !it.isHoliday }.map { it.dateIso }.toSet()
        val addedHolidays = overrides.filter { it.isHoliday }.associate { it.dateIso to (it.title ?: "Holiday") }
        val withOptimistic = todos.map { item ->
            val overrideDone = ctrl.doneMap[item.id]
            if (overrideDone != null) item.copy(isDone = overrideDone) else item
        }

        val assignmentsWithDeadlines = withOptimistic.filter {
            (it.category == MessageCategory.ASSIGNMENT || it.category == MessageCategory.TEST_EXAM) &&
                it.dueAtMillis != null
        }

        val grouped = assignmentsWithDeadlines.groupBy { todo ->
            Instant.ofEpochMilli(todo.dueAtMillis!!).atZone(zone).toLocalDate()
        }

        val necessitiesByDate = bringsRaw
            .filter { it.batchId == ctrl.batch.id }
            .mapNotNull { entry ->
                val date = runCatching { LocalDate.parse(entry.dateIso) }.getOrNull() ?: return@mapNotNull null
                date to entry
            }
            .groupBy({ it.first }, { it.second })

        val selectedAll = grouped[ctrl.date].orEmpty().sortedWith(
            compareBy<TodoItemEntity> { it.isDone }.thenBy { it.dueAtMillis }
        )
        val selectedTests = selectedAll.filter { isTestOrAssessmentTodo(it) }
        val selectedAssignments = selectedAll.filterNot { isTestOrAssessmentTodo(it) }
        val selectedNecessities = necessitiesByDate[ctrl.date].orEmpty()

        val now = System.currentTimeMillis()
        val upcoming = assignmentsWithDeadlines
            .filter { !it.isDone && (it.dueAtMillis ?: 0L) >= now - 86_400_000L }
            .sortedBy { it.dueAtMillis }

        CalendarUiState(
            currentMonth = ctrl.month,
            selectedDate = ctrl.date,
            selectedDateHoliday = AcademicCalendar.getHoliday(ctrl.date, overriddenDates, addedHolidays),
            overriddenDates = overriddenDates,
            addedHolidays = addedHolidays,
            reminderLeadHours = ctrl.leadHours,
            selectedElective = ctrl.elective,
            deadlinesByDate = grouped,
            necessitiesByDate = necessitiesByDate,
            selectedDateDeadlines = selectedAll,
            selectedDateAssignments = selectedAssignments,
            selectedDateTests = selectedTests,
            selectedDateNecessities = selectedNecessities,
            upcomingDeadlines = upcoming
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CalendarUiState())

    private data class CalendarBaseControlState(
        val month: YearMonth,
        val date: LocalDate,
        val doneMap: Map<Long, Boolean>,
        val leadHours: Float,
        val elective: ElectiveOption?
    )

    private data class CalendarControlState(
        val month: YearMonth,
        val date: LocalDate,
        val doneMap: Map<Long, Boolean>,
        val leadHours: Float,
        val elective: ElectiveOption?,
        val batch: CseBatch
    )

    fun previousMonth() {
        currentMonth.value = currentMonth.value.minusMonths(1)
    }

    fun nextMonth() {
        currentMonth.value = currentMonth.value.plusMonths(1)
    }

    fun selectDate(date: LocalDate) {
        selectedDate.value = date
        currentMonth.value = YearMonth.from(date)
    }

    fun toggleDone(todo: TodoItemEntity) {
        val targetDone = !todo.isDone
        optimisticDoneMap.update { it + (todo.id to targetDone) }
        pendingDoneJobs[todo.id]?.cancel()
        pendingDoneJobs[todo.id] = viewModelScope.launch {
            delay(2_000L)
            coordinator.setTodoDone(todo.id, targetDone)
            optimisticDoneMap.update { it - todo.id }
            pendingDoneJobs.remove(todo.id)
        }
    }

    fun updateTodoDetails(
        todo: TodoItemEntity,
        title: String,
        groupName: String,
        dueAtMillis: Long?,
        dueDateText: String?,
        customLeadHours: Float?,
        notes: String?
    ) {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return
        viewModelScope.launch {
            val prevLead = todo.customLeadHoursOrNull()
            val deadlineOrLeadChanged = dueAtMillis != todo.dueAtMillis || prevLead != customLeadHours
            val exactInt = customLeadHours?.takeIf { abs(it - it.toInt()) < 0.005f }?.toInt()
            val updated = todo.copy(
                title = cleanTitle,
                groupName = groupName.trim().ifEmpty { todo.groupName },
                dueAtMillis = dueAtMillis,
                dueDateText = dueDateText,
                customLeadHours = exactInt,
                customLeadHoursExact = customLeadHours,
                notes = notes?.trim()?.takeIf { it.isNotEmpty() },
                reminderNotified = if (deadlineOrLeadChanged) false else todo.reminderNotified,
                emergencyNotified = if (dueAtMillis != todo.dueAtMillis) false else todo.emergencyNotified
            )
            todoDao.update(updated)
            reminderScheduler.scheduleForTodo(updated)
        }
    }

    fun deleteTodo(todo: TodoItemEntity) {
        viewModelScope.launch {
            reminderScheduler.cancelReminder(todo.id)
            todoDao.deleteById(todo.id)
        }
    }

    companion object {
        private val assessmentKeywordRegex = Regex(
            """\b(?:quiz(?:zes)?|viva(?:\s+voce)?|interim|mid-?(?:term|sem)|end-?\s*sem|test|exam(?:ination)?)\b""",
            RegexOption.IGNORE_CASE
        )

        fun isTestOrAssessmentTodo(todo: TodoItemEntity): Boolean {
            if (todo.category == MessageCategory.TEST_EXAM) return true
            if (todo.category == MessageCategory.ASSIGNMENT && assessmentKeywordRegex.containsMatchIn(todo.title)) {
                return true
            }
            return false
        }

        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return CalendarViewModel(
                        coordinator = container.ingestionCoordinator,
                        todoDao = container.database.todoDao(),
                        reminderScheduler = container.reminderScheduler,
                        holidayOverrideDao = container.database.holidayOverrideDao(),
                        bringReminderDao = container.database.bringReminderDao(),
                        userPreferences = container.userPreferences
                    ) as T
                }
            }
    }
}
