package com.notitia.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.notitia.app.AppContainer
import com.notitia.app.data.local.MessageCategory
import com.notitia.app.data.local.MessageDao
import com.notitia.app.data.local.MessageEntity
import com.notitia.app.data.local.TodoDao
import com.notitia.app.data.local.TodoItemEntity
import com.notitia.app.data.preferences.CseBatch
import com.notitia.app.data.preferences.UserPreferences
import com.notitia.app.domain.ingestion.MessageIngestionCoordinator
import com.notitia.app.domain.reminder.DeadlineReminderScheduler
import com.notitia.app.domain.timetable.ElectiveCatalog
import com.notitia.app.domain.timetable.ElectiveOption
import com.notitia.app.ui.components.InAppNotificationCenter
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

import kotlin.math.abs

enum class TasksTab(val label: String) {
    IMPORTANT_TO_YOU("Important to You"),
    ASSIGNMENTS("Assignments"),
    TESTS("Tests"),
    DONE("Done"),
    CANCELLED("Cancelled"),
    TEACHER_ALERTS("Teacher Alerts")
}

data class TasksUiState(
    val selectedTab: TasksTab = TasksTab.ASSIGNMENTS,
    val visibleTabs: List<TasksTab> = listOf(
        TasksTab.ASSIGNMENTS,
        TasksTab.TESTS,
        TasksTab.DONE,
        TasksTab.CANCELLED,
        TasksTab.TEACHER_ALERTS
    ),
    val items: List<TodoItemEntity> = emptyList(),
    val itemsByTab: Map<TasksTab, List<TodoItemEntity>> = emptyMap(),
    val assignmentCount: Int = 0,
    val testsCount: Int = 0,
    val doneCount: Int = 0,
    val importantCount: Int = 0,
    val totalAssignmentCount: Int = 0,
    val completedAssignmentCount: Int = 0,
    val cancelledCount: Int = 0,
    val reminderLeadHours: Float = 12f,
    val emergencyAlertEnabled: Boolean = false,
    val selectedElective: ElectiveOption? = null,
    val undoGeneration: Int = 0,
    val slidingOutIds: Set<Long> = emptySet(),
    val messagesById: Map<Long, MessageEntity> = emptyMap()
) {
    val completionFraction: Float
        get() = if (totalAssignmentCount <= 0) 0f else {
            (completedAssignmentCount.toFloat() / totalAssignmentCount.toFloat()).coerceIn(0f, 1f)
        }

    val completionPercent: Int
        get() = kotlin.math.round(completionFraction * 100f).toInt()
}

class TasksViewModel(
    private val coordinator: MessageIngestionCoordinator,
    private val todoDao: TodoDao,
    private val reminderScheduler: DeadlineReminderScheduler,
    private val userPreferences: UserPreferences,
    messageDao: MessageDao
) : ViewModel() {

    private val selectedTab = MutableStateFlow(TasksTab.ASSIGNMENTS)
    private val undoGeneration = MutableStateFlow(0)
    private val optimisticDoneMap = MutableStateFlow<Map<Long, Boolean>>(emptyMap())
    private val slidingOutIds = MutableStateFlow<Set<Long>>(emptySet())
    private val pendingDoneJobs = mutableMapOf<Long, Job>()
    private var lastDeletedTodo: TodoItemEntity? = null

    init {
        viewModelScope.launch {
            runCatching {
                todoDao.deleteOldDoneTodos(System.currentTimeMillis() - DONE_DECAY_MILLIS)
            }
        }
    }

    private val expiryTicker = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(30_000L)
        }
    }

    private val prefsFlow = combine(
        userPreferences.reminderLeadHours,
        userPreferences.emergencyAlertEnabled,
        userPreferences.selectedElectiveId,
        userPreferences.selectedBatch,
        undoGeneration
    ) { leadHours, emergencyEnabled, electiveId, batch, gen ->
        TasksBasePrefs(leadHours, emergencyEnabled, ElectiveCatalog.findById(electiveId), batch, gen)
    }.combine(optimisticDoneMap) { base, doneMap ->
        TasksControlState(base.leadHours, base.emergencyEnabled, base.elective, base.batch, base.undoGen, doneMap)
    }.combine(slidingOutIds) { ctrl, sliding ->
        ctrl.copy(slidingOut = sliding)
    }

    val uiState: StateFlow<TasksUiState> = combine(
        todoDao.observeAll(),
        messageDao.observeAll(),
        selectedTab,
        prefsFlow,
        expiryTicker
    ) { todosRaw, messagesRaw, tab, ctrl, tickNowMillis ->
        val nowMillis = maxOf(System.currentTimeMillis(), tickNowMillis)
        val decayCutoff = nowMillis - DONE_DECAY_MILLIS
        val todos = todosRaw.filter {
            it.batchId == ctrl.batch.id &&
                (it.expiresAtMillis == null || it.expiresAtMillis > nowMillis) &&
                (!it.isDone || it.completedAtMillis == null || it.completedAtMillis > decayCutoff)
        }
        val messages = messagesRaw.filter { it.batchId == ctrl.batch.id }
        val committedDoneById = todos.associate { it.id to it.isDone }

        // Keep item in place during the brief green check + slide-right animation before moving to Done tab
        val withOptimistic = todos.map { item ->
            val overrideDone = ctrl.optimisticDone[item.id]
            if (overrideDone != null) item.copy(isDone = overrideDone) else item
        }
        val importantItems = withOptimistic
            .filter { it.isImportantToUser && !it.isDone }
            .sortedWith(
                compareBy<TodoItemEntity> { it.dueAtMillis ?: Long.MAX_VALUE }
                    .thenByDescending { it.createdAt }
            )
        val showImportantTab = isWithinImportantWindow(nowMillis) && importantItems.isNotEmpty()
        val visibleTabs = buildVisibleTabs(showImportantTab)
        val activeTab = if (tab in visibleTabs) tab else TasksTab.ASSIGNMENTS

        val allTests = withOptimistic.filter { isTestTodo(it) }
        val allAssignments = withOptimistic.filter {
            it.category == MessageCategory.ASSIGNMENT && !isTestTodo(it)
        }
        val activeAssignments = allAssignments.filter { item ->
            val committedDone = committedDoneById[item.id] ?: item.isDone
            !committedDone || item.id in ctrl.optimisticDone
        }
        val activeTests = allTests.filter { item ->
            val committedDone = committedDoneById[item.id] ?: item.isDone
            !committedDone || item.id in ctrl.optimisticDone
        }
        val doneItems = withOptimistic
            .filter {
                (it.category == MessageCategory.ASSIGNMENT || it.category == MessageCategory.TEST_EXAM) &&
                    (committedDoneById[it.id] ?: it.isDone) &&
                    it.id !in ctrl.optimisticDone
            }
            .sortedByDescending { it.completedAtMillis ?: it.createdAt }

        val cancelledItems = withOptimistic
            .filter { it.category == MessageCategory.CLASS_CANCELLED }
            .sortedByDescending { it.createdAt }
        val teacherAlertItems = withOptimistic
            .filter { it.category == MessageCategory.TEACHER_ALERT }
            .sortedByDescending { it.createdAt }
        val itemsByTab = mapOf(
            TasksTab.IMPORTANT_TO_YOU to importantItems,
            TasksTab.ASSIGNMENTS to sortAssignmentsForDisplay(activeAssignments, committedDoneById, nowMillis),
            TasksTab.TESTS to sortAssignmentsForDisplay(activeTests, committedDoneById, nowMillis),
            TasksTab.DONE to doneItems,
            TasksTab.CANCELLED to cancelledItems,
            TasksTab.TEACHER_ALERTS to teacherAlertItems
        )
        val filtered = itemsByTab[activeTab].orEmpty()

        val completedAssignments = allAssignments.count { it.isDone }
        val pendingAssignments = allAssignments.size - completedAssignments
        TasksUiState(
            selectedTab = activeTab,
            visibleTabs = visibleTabs,
            items = filtered,
            itemsByTab = itemsByTab,
            assignmentCount = pendingAssignments,
            testsCount = allTests.count { !it.isDone },
            doneCount = doneItems.size,
            importantCount = importantItems.size,
            totalAssignmentCount = allAssignments.size,
            completedAssignmentCount = completedAssignments,
            cancelledCount = withOptimistic.count { it.category == MessageCategory.CLASS_CANCELLED },
            reminderLeadHours = ctrl.leadHours,
            emergencyAlertEnabled = ctrl.emergencyEnabled,
            selectedElective = ctrl.elective,
            undoGeneration = ctrl.undoGen,
            slidingOutIds = ctrl.slidingOut,
            messagesById = messages.associateBy { it.id }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TasksUiState())

    private data class TasksBasePrefs(
        val leadHours: Float,
        val emergencyEnabled: Boolean,
        val elective: ElectiveOption?,
        val batch: CseBatch,
        val undoGen: Int
    )

    private data class TasksControlState(
        val leadHours: Float,
        val emergencyEnabled: Boolean,
        val elective: ElectiveOption?,
        val batch: CseBatch,
        val undoGen: Int,
        val optimisticDone: Map<Long, Boolean>,
        val slidingOut: Set<Long> = emptySet()
    )

    fun selectTab(tab: TasksTab) {
        selectedTab.value = tab
    }

    fun selectTabByName(rawTab: String?) {
        val target = when (rawTab?.uppercase()) {
            "ASSIGNMENTS" -> TasksTab.ASSIGNMENTS
            "TESTS" -> TasksTab.TESTS
            "DONE" -> TasksTab.DONE
            "CANCELLED" -> TasksTab.CANCELLED
            "TEACHER_ALERTS" -> TasksTab.TEACHER_ALERTS
            "IMPORTANT_TO_YOU" -> if (TasksTab.IMPORTANT_TO_YOU in uiState.value.visibleTabs) {
                TasksTab.IMPORTANT_TO_YOU
            } else {
                TasksTab.ASSIGNMENTS
            }
            else -> TasksTab.ASSIGNMENTS
        }
        selectedTab.value = target
    }

    fun toggleDone(todo: TodoItemEntity) {
        if (todo.category != MessageCategory.ASSIGNMENT && todo.category != MessageCategory.TEST_EXAM) return
        val currentlyDone = optimisticDoneMap.value[todo.id] ?: todo.isDone
        val targetDone = !currentlyDone
        pendingDoneJobs[todo.id]?.cancel()
        if (targetDone) {
            // Show green completion animation briefly, then slide right into the Done tab
            optimisticDoneMap.update { it + (todo.id to true) }
            pendingDoneJobs[todo.id] = viewModelScope.launch {
                delay(650L)
                slidingOutIds.update { it + todo.id }
                delay(300L)
                coordinator.setTodoDone(todo.id, true)
                optimisticDoneMap.update { it - todo.id }
                slidingOutIds.update { it - todo.id }
                pendingDoneJobs.remove(todo.id)
            }
        } else {
            // Restore immediately from Done back to Assignments/Tests
            slidingOutIds.update { it - todo.id }
            optimisticDoneMap.update { it - todo.id }
            viewModelScope.launch {
                coordinator.setTodoDone(todo.id, false)
                pendingDoneJobs.remove(todo.id)
            }
        }
    }

    fun updateDueAt(todoId: Long, dueAtMillis: Long?, dueDateText: String?) {
        viewModelScope.launch {
            coordinator.updateTodoDueMillis(todoId, dueAtMillis, dueDateText)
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
        pendingDoneJobs.remove(todo.id)?.cancel()
        optimisticDoneMap.update { it - todo.id }
        lastDeletedTodo = todo
        viewModelScope.launch {
            reminderScheduler.cancelReminder(todo.id)
            todoDao.deleteById(todo.id)
            InAppNotificationCenter.show(
                message = "Removed \"${todo.title.trim().take(28)}\"",
                actionLabel = "UNDO",
                secondaryLabel = "Dismiss",
                durationMs = 5_500L,
                onAction = { undoDeleteTodo() }
            )
        }
    }

    private fun undoDeleteTodo() {
        val toRestore = lastDeletedTodo ?: return
        lastDeletedTodo = null
        viewModelScope.launch {
            val insertedId = todoDao.insert(toRestore)
            reminderScheduler.scheduleForTodo(toRestore.copy(id = insertedId))
            undoGeneration.value += 1
        }
    }

    fun addManualAssignment(
        title: String,
        groupName: String,
        dueAtMillis: Long?,
        dueDateText: String?,
        customLeadHours: Float? = null
    ) {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return
        viewModelScope.launch {
            val activeBatchId = userPreferences.selectedBatch.first().id
            val exactInt = customLeadHours?.takeIf { abs(it - it.toInt()) < 0.005f }?.toInt()
            val todo = TodoItemEntity(
                sourceMessageId = null,
                groupName = groupName.trim().ifEmpty { "Personal" },
                category = MessageCategory.ASSIGNMENT,
                title = cleanTitle,
                dueDateText = dueDateText,
                dueAtMillis = dueAtMillis,
                customLeadHours = exactInt,
                customLeadHoursExact = customLeadHours,
                reminderNotified = false,
                isDone = false,
                createdAt = System.currentTimeMillis(),
                batchId = activeBatchId
            )
            val id = todoDao.insert(todo)
            reminderScheduler.scheduleForTodo(todo.copy(id = id))
        }
    }

    companion object {
        const val DONE_DECAY_DAYS = 15L
        const val DONE_DECAY_MILLIS = DONE_DECAY_DAYS * 24L * 60L * 60L * 1000L

        private val testAssessmentRegex = Regex(
            """\b(?:quiz(?:zes)?|viva(?:\s+voce)?|interim|mid-?(?:term|sem)|end-?\s*sem|test|exam(?:ination)?)\b""",
            RegexOption.IGNORE_CASE
        )

        fun isTestTodo(todo: TodoItemEntity): Boolean {
            if (todo.category == MessageCategory.TEST_EXAM) return true
            return todo.category == MessageCategory.ASSIGNMENT && testAssessmentRegex.containsMatchIn(todo.title)
        }

        fun isWithinImportantWindow(
            nowMillis: Long,
            zoneId: java.time.ZoneId = java.time.ZoneId.systemDefault()
        ): Boolean {
            val localTime = java.time.Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalTime()
            return !localTime.isBefore(java.time.LocalTime.of(9, 0)) &&
                !localTime.isAfter(java.time.LocalTime.of(17, 0))
        }

        fun buildVisibleTabs(includeImportant: Boolean): List<TasksTab> {
            val base = listOf(
                TasksTab.ASSIGNMENTS,
                TasksTab.TESTS,
                TasksTab.DONE,
                TasksTab.CANCELLED,
                TasksTab.TEACHER_ALERTS
            )
            return if (includeImportant) listOf(TasksTab.IMPORTANT_TO_YOU) + base else base
        }

        fun sortAssignmentsForDisplay(
            assignments: List<TodoItemEntity>,
            committedDoneById: Map<Long, Boolean> = emptyMap(),
            nowMillis: Long = System.currentTimeMillis()
        ): List<TodoItemEntity> {
            return assignments.sortedWith(
                compareBy<TodoItemEntity>(
                    { committedDoneById[it.id] ?: it.isDone },
                    { item ->
                        val due = item.dueAtMillis
                        val isCommittedDone = committedDoneById[item.id] ?: item.isDone
                        when {
                            isCommittedDone -> 0
                            due != null && due >= nowMillis -> 0 // Non-expired due dates at the very top
                            due == null -> 1                      // Undated pending tasks next
                            else -> 2                             // Expired pending tasks below
                        }
                    },
                    { item ->
                        val due = item.dueAtMillis
                        val isCommittedDone = committedDoneById[item.id] ?: item.isDone
                        when {
                            isCommittedDone -> -(due ?: item.createdAt)
                            due != null && due >= nowMillis -> due // Earlier due dates first
                            due == null -> -item.createdAt
                            else -> -due
                        }
                    },
                    { -it.createdAt }
                )
            )
        }

        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return TasksViewModel(
                        coordinator = container.ingestionCoordinator,
                        todoDao = container.database.todoDao(),
                        reminderScheduler = container.reminderScheduler,
                        userPreferences = container.userPreferences,
                        messageDao = container.database.messageDao()
                    ) as T
                }
            }
    }
}
