package com.notitia.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.notitia.app.AppContainer
import com.notitia.app.data.local.ClassCancellationDao
import com.notitia.app.data.local.DateSlotOverrideDao
import com.notitia.app.data.local.HolidayOverrideDao
import com.notitia.app.data.local.MessageCategory
import com.notitia.app.data.local.MessageEntity
import com.notitia.app.data.local.WatchedGroupDao
import com.notitia.app.data.local.WatchedGroupEntity
import com.notitia.app.data.preferences.CseBatch
import com.notitia.app.data.preferences.FeedSwipeDefault
import com.notitia.app.data.preferences.UserPreferences
import com.notitia.app.domain.ingestion.MessageIngestionCoordinator
import com.notitia.app.service.ListenerHealthTracker
import com.notitia.app.service.ListenerLiveState
import com.notitia.app.ui.components.InAppNotificationCenter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class FeedCategoryFilter(val label: String) {
    ALL("All"),
    TESTS("Tests"),
    MISSED_TEST("Missed Tests"),
    ASSIGNMENT("Assignments"),
    CLASS_CANCELLED("Cancelled"),
    CLASS_REPLACED("Replaced"),
    TEACHER_ALERT("Teacher Alerts"),
    BRING_ITEM("Bring Items"),
    QUESTION("Questions"),
    OTHER("Other")
}

data class FeedUiState(
    val messages: List<MessageEntity> = emptyList(),
    val allBatchMessages: List<MessageEntity> = emptyList(),
    val enabledGroups: List<WatchedGroupEntity> = emptyList(),
    val activeEffectMessageIds: Set<Long> = emptySet(),
    val listenerLive: ListenerLiveState = ListenerLiveState(),
    val selectedGroup: String? = null,
    val selectedCategoryFilter: FeedCategoryFilter = FeedCategoryFilter.ALL,
    val activeSwipeMode: FeedSwipeDefault = FeedSwipeDefault.CATEGORY,
    val undoGeneration: Int = 0,
    val testsCount: Int = 0,
    val assignmentCount: Int = 0,
    val cancelledCount: Int = 0,
    val questionCount: Int = 0
)

class FeedViewModel(
    private val coordinator: MessageIngestionCoordinator,
    private val groupDao: WatchedGroupDao,
    private val messageDao: com.notitia.app.data.local.MessageDao,
    cancellationDao: ClassCancellationDao,
    holidayOverrideDao: HolidayOverrideDao,
    dateSlotOverrideDao: DateSlotOverrideDao,
    private val userPreferences: UserPreferences
) : ViewModel() {

    private val selectedGroup = MutableStateFlow<String?>(null)
    private val selectedCategory = MutableStateFlow(FeedCategoryFilter.ALL)
    private val manualSwipeModeOverride = MutableStateFlow<FeedSwipeDefault?>(null)
    private val undoGeneration = MutableStateFlow(0)
    private var lastDeletedMessage: MessageEntity? = null
    private var lastClearedMessages: List<MessageEntity> = emptyList()
    private var lastPromptedDisabledGroup: String? = null

    init {
        viewModelScope.launch {
            coordinator.pruneExpiredFeedMessages()
        }
        viewModelScope.launch {
            userPreferences.feedSwipeDefault.collect {
                // Reset manual override whenever the user changes the default preference in Settings
                manualSwipeModeOverride.value = null
            }
        }
    }

    private val filterAndLiveFlow = combine(
        ListenerHealthTracker.state,
        selectedGroup,
        selectedCategory,
        undoGeneration
    ) { live, group, cat, gen ->
        FeedControlState(live, group, cat, gen)
    }

    private val activeEffectsFlow = combine(
        userPreferences.selectedBatch,
        cancellationDao.observeActive(),
        holidayOverrideDao.observeAll(),
        dateSlotOverrideDao.observeAll()
    ) { batch, cancels, holidays, replacements ->
        batch to buildSet {
            cancels.filter { it.batchId == batch.id }.forEach { it.sourceMessageId?.let(::add) }
            holidays.filter { it.batchId == batch.id }.forEach { it.sourceMessageId?.let(::add) }
            replacements.filter { it.batchId == batch.id }.forEach { it.sourceMessageId?.let(::add) }
        }
    }

    private val swipeModeAndEffectsFlow = combine(
        userPreferences.feedSwipeDefault,
        manualSwipeModeOverride,
        activeEffectsFlow
    ) { defaultMode, overrideMode, (batch, activeIds) ->
        Triple(overrideMode ?: defaultMode, activeIds, batch)
    }

    val uiState: StateFlow<FeedUiState> = combine(
        messageDao.observeAll(),
        groupDao.observeAll(),
        filterAndLiveFlow,
        swipeModeAndEffectsFlow
    ) { allMessagesRaw, allGroups, ctrl, (swipeMode, activeEffectIds, activeBatch) ->
        val allMessages = allMessagesRaw.filter { it.batchId == activeBatch.id }
        val filtered = allMessages.filter { msg ->
            val groupOk = ctrl.groupFilter == null || msg.groupName == ctrl.groupFilter
            val catOk = when (ctrl.catFilter) {
                FeedCategoryFilter.ALL -> true
                FeedCategoryFilter.TESTS -> msg.category == MessageCategory.TEST_EXAM
                FeedCategoryFilter.MISSED_TEST -> msg.category == MessageCategory.MISSED_TEST
                FeedCategoryFilter.ASSIGNMENT -> msg.category == MessageCategory.ASSIGNMENT
                FeedCategoryFilter.CLASS_CANCELLED -> msg.category == MessageCategory.CLASS_CANCELLED
                FeedCategoryFilter.CLASS_REPLACED -> msg.category == MessageCategory.CLASS_REPLACED
                FeedCategoryFilter.TEACHER_ALERT -> msg.category == MessageCategory.TEACHER_ALERT
                FeedCategoryFilter.BRING_ITEM -> msg.category == MessageCategory.BRING_ITEM
                FeedCategoryFilter.QUESTION -> msg.category == MessageCategory.QUESTION
                FeedCategoryFilter.OTHER -> msg.category == MessageCategory.OTHER
            }
            groupOk && catOk
        }.sortedWith(
            compareByDescending<MessageEntity> { it.category == MessageCategory.MISSED_TEST }
                .thenByDescending { it.timestamp }
        )

        val disabledPrompt = ctrl.liveState.latestDisabledGroupPrompt?.takeIf { promptName ->
            allGroups.any { it.groupName == promptName && !it.isEnabled }
        }
        if (disabledPrompt != null && disabledPrompt != lastPromptedDisabledGroup) {
            lastPromptedDisabledGroup = disabledPrompt
            InAppNotificationCenter.show(
                message = "New group detected: \"$disabledPrompt\"",
                actionLabel = "Watch",
                secondaryLabel = "Ignore",
                isAccent = true,
                durationMs = 8_000L,
                onAction = { enableDiscoveredGroup(disabledPrompt) },
                onSecondary = { dismissDiscoveredPrompt() }
            )
        }

        FeedUiState(
            messages = filtered,
            allBatchMessages = allMessages,
            enabledGroups = allGroups.filter { it.isEnabled },
            activeEffectMessageIds = activeEffectIds,
            listenerLive = ctrl.liveState,
            selectedGroup = ctrl.groupFilter,
            selectedCategoryFilter = ctrl.catFilter,
            activeSwipeMode = swipeMode,
            undoGeneration = ctrl.undoGen,
            testsCount = allMessages.count { it.category == MessageCategory.TEST_EXAM },
            assignmentCount = allMessages.count { it.category == MessageCategory.ASSIGNMENT },
            cancelledCount = allMessages.count { it.category == MessageCategory.CLASS_CANCELLED },
            questionCount = allMessages.count { it.category == MessageCategory.QUESTION }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FeedUiState())

    private data class FeedControlState(
        val liveState: ListenerLiveState,
        val groupFilter: String?,
        val catFilter: FeedCategoryFilter,
        val undoGen: Int
    )

    fun selectGroup(groupName: String?) {
        selectedGroup.value = groupName
    }

    fun selectCategoryFilter(filter: FeedCategoryFilter) {
        selectedCategory.value = filter
    }

    fun toggleSwipeMode() {
        val current = uiState.value.activeSwipeMode
        val next = if (current == FeedSwipeDefault.CATEGORY) {
            FeedSwipeDefault.GROUPS
        } else {
            FeedSwipeDefault.CATEGORY
        }
        manualSwipeModeOverride.value = next
    }

    fun reclassify(messageId: Long, newCategory: MessageCategory) {
        viewModelScope.launch {
            coordinator.reclassifyMessage(messageId, newCategory)
        }
    }

    fun revertMessageEffect(message: MessageEntity) {
        viewModelScope.launch {
            coordinator.revertMessageSideEffects(message.id)
            InAppNotificationCenter.show(
                message = "Reverted timetable/calendar change",
                isAccent = true,
                durationMs = 3_500L
            )
        }
    }

    fun acceptMissedTest(message: MessageEntity) {
        viewModelScope.launch {
            coordinator.acceptMissedTest(message.id)
            InAppNotificationCenter.show(
                message = "Added missed test to Calendar & Tests",
                isAccent = true,
                durationMs = 3_500L
            )
        }
    }

    fun dismissMissedTest(message: MessageEntity) {
        lastDeletedMessage = message
        viewModelScope.launch {
            coordinator.dismissMissedTest(message.id)
            InAppNotificationCenter.show(
                message = "Dismissed missed test",
                actionLabel = "UNDO",
                secondaryLabel = "Close",
                durationMs = 5_000L,
                onAction = { undoDeleteMessage() }
            )
        }
    }

    fun enableDiscoveredGroup(groupName: String) {
        viewModelScope.launch {
            groupDao.setEnabled(groupName, true)
            ListenerHealthTracker.clearDisabledGroupPrompt(groupName)
            ListenerHealthTracker.syncActiveNotificationsNow()
        }
    }

    fun dismissDiscoveredPrompt() {
        ListenerHealthTracker.clearDisabledGroupPrompt(null)
    }

    fun syncNow() {
        ListenerHealthTracker.syncActiveNotificationsNow { summary ->
            InAppNotificationCenter.show(
                message = summary,
                isAccent = true,
                durationMs = 4_500L
            )
        }
    }

    fun deleteMessage(message: MessageEntity) {
        lastDeletedMessage = message
        viewModelScope.launch {
            messageDao.deleteById(message.id)
            InAppNotificationCenter.show(
                message = "Removed message from ${message.groupName}",
                actionLabel = "UNDO",
                secondaryLabel = "Dismiss",
                durationMs = 5_500L,
                onAction = { undoDeleteMessage() }
            )
        }
    }

    private fun undoDeleteMessage() {
        val toRestore = lastDeletedMessage ?: return
        lastDeletedMessage = null
        viewModelScope.launch {
            messageDao.insertIgnore(toRestore)
            undoGeneration.value += 1
        }
    }

    fun clearAllMessages() {
        viewModelScope.launch {
            val activeBatchId = userPreferences.selectedBatch.first().id
            val snapshot = messageDao.getAllSnapshot().filter { it.batchId == activeBatchId }
            if (snapshot.isEmpty()) return@launch
            lastClearedMessages = snapshot
            messageDao.deleteAllForBatch(activeBatchId)
            InAppNotificationCenter.show(
                message = "Cleared ${snapshot.size} feed message(s)",
                actionLabel = "UNDO",
                secondaryLabel = "Dismiss",
                durationMs = 5_500L,
                onAction = { undoClearAllMessages() }
            )
        }
    }

    private fun undoClearAllMessages() {
        val toRestore = lastClearedMessages
        if (toRestore.isEmpty()) return
        lastClearedMessages = emptyList()
        viewModelScope.launch {
            messageDao.insertAllIgnore(toRestore)
            undoGeneration.value += 1
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return FeedViewModel(
                        coordinator = container.ingestionCoordinator,
                        groupDao = container.database.watchedGroupDao(),
                        messageDao = container.database.messageDao(),
                        cancellationDao = container.database.classCancellationDao(),
                        holidayOverrideDao = container.database.holidayOverrideDao(),
                        dateSlotOverrideDao = container.database.dateSlotOverrideDao(),
                        userPreferences = container.userPreferences
                    ) as T
                }
            }
    }
}
