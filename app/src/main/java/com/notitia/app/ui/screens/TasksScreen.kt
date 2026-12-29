package com.notitia.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.notitia.app.ui.components.ScrollToTopButton
import com.notitia.app.ui.components.smoothScrollToTop
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import com.notitia.app.domain.reminder.NotitiaNotificationRouter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.notitia.app.data.local.MessageCategory
import com.notitia.app.data.local.MessageEntity
import com.notitia.app.data.local.TodoItemEntity
import com.notitia.app.domain.reminder.DeadlineReminderScheduler
import com.notitia.app.domain.reminder.SilentModeSoundPlayer
import com.notitia.app.domain.timetable.ElectiveOption
import com.notitia.app.domain.timetable.SubjectMatcher
import kotlin.math.abs
import com.notitia.app.ui.components.MinimalButton
import com.notitia.app.ui.components.NotitiaTextField
import com.notitia.app.R
import com.notitia.app.ui.components.LocalPixelArtMode
import com.notitia.app.ui.components.MinimalEmptyState
import com.notitia.app.ui.components.NotitiaTextField
import com.notitia.app.ui.components.NotitiaCard
import com.notitia.app.ui.components.NotitiaPill
import com.notitia.app.ui.components.PixelCircleBox
import com.notitia.app.ui.components.PixelIcon
import com.notitia.app.ui.components.PixelProgressBar
import com.notitia.app.ui.components.MinimalFilterPill
import com.notitia.app.ui.components.MinimalTextButton
import com.notitia.app.ui.components.MinimalTonalButton
import com.notitia.app.ui.components.SectionHeader
import com.notitia.app.ui.components.horizontalSwipeNavigation
import com.notitia.app.ui.theme.NotitiaColors
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TasksScreen(
    viewModel: TasksViewModel,
    modifier: Modifier = Modifier
) {
    val palette = NotitiaColors.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var inspectedMessage by remember { mutableStateOf<MessageEntity?>(null) }
    var editingDueTodo by remember { mutableStateOf<TodoItemEntity?>(null) }
    var editingFullTodo by remember { mutableStateOf<TodoItemEntity?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }

    val tabs = state.visibleTabs
    val pendingSubTab by NotitiaNotificationRouter.pendingTasksSubTab.collectAsStateWithLifecycle()
    val tabListState = rememberLazyListState()
    val tasksListState = rememberLazyListState()
    var rootHeightPx by remember { mutableIntStateOf(0) }
    var bottomControlsHeightPx by remember { mutableIntStateOf(0) }

    LaunchedEffect(pendingSubTab, tabs) {
        val sub = pendingSubTab
        if (sub != null) {
            viewModel.selectTabByName(sub)
            NotitiaNotificationRouter.consumeTasksSubTab()
        }
    }

    LaunchedEffect(state.selectedTab, tabs) {
        val idx = tabs.indexOf(state.selectedTab)
        if (idx >= 0) tabListState.animateScrollToItem(idx)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .onSizeChanged { rootHeightPx = it.height }
            .horizontalSwipeNavigation(
                state.selectedTab,
                tabs,
                splitAtHalfHeight = true,
                screenHeightPx = rootHeightPx,
                bottomExcludePx = bottomControlsHeightPx,
                splitFraction = 0.52f,
                onSwipeLeft = {
                    val idx = tabs.indexOf(state.selectedTab)
                    if (idx >= 0 && idx < tabs.lastIndex) {
                        viewModel.selectTab(tabs[idx + 1])
                    }
                },
                onSwipeRight = {
                    val idx = tabs.indexOf(state.selectedTab)
                    if (idx > 0) {
                        viewModel.selectTab(tabs[idx - 1])
                    }
                }
            )
    ) {
        val headerSubtitle = when (state.selectedTab) {
            TasksTab.IMPORTANT_TO_YOU -> "Priority roll-number, name, & @tag alerts (9 AM – 5 PM)"
            TasksTab.ASSIGNMENTS -> "${state.assignmentCount} pending · tick Done once completed to clear reminders"
            TasksTab.TESTS -> "${state.testsCount} active · quizzes, vivas, interims, & exams"
            TasksTab.CANCELLED -> "Class cancellation alerts · swipe or tap Dismiss to clear"
            TasksTab.TEACHER_ALERTS -> "Roll-number & teacher visit alerts · auto-clear 1h after scheduled time"
        }
        SectionHeader(
            title = "To-Do & Alerts",
            subtitle = headerSubtitle
        )

        val animatedCompletion by animateFloatAsState(
            targetValue = state.completionFraction,
            animationSpec = tween(320),
            label = "tasks_completion_bar"
        )
        NotitiaCard(
            color = palette.surface,
            cornerRadius = 12.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "${state.completionPercent}%",
                    style = MaterialTheme.typography.labelLarge.copy(
                        color = if (state.completionPercent >= 100 && state.totalAssignmentCount > 0) palette.success else palette.primaryText,
                        fontWeight = FontWeight.Bold
                    )
                )
                val barColor = if (state.completionPercent >= 100 && state.totalAssignmentCount > 0) {
                    palette.success
                } else {
                    palette.primary
                }
                if (LocalPixelArtMode.current) {
                    PixelProgressBar(
                        fraction = animatedCompletion.coerceIn(0f, 1f),
                        trackColor = palette.surfaceSubtle,
                        fillColor = barColor,
                        height = 8.dp,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(palette.surfaceSubtle),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(animatedCompletion.coerceIn(0f, 1f))
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(barColor)
                        )
                    }
                }
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            AnimatedContent(
                targetState = state.selectedTab,
                transitionSpec = {
                    val dir = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                    slideInHorizontally(animationSpec = tween(240)) { dir * it } togetherWith
                        slideOutHorizontally(animationSpec = tween(220)) { -dir * it }
                },
                label = "tasks_tab_slide"
            ) { activeTab ->
                val tabItems = state.items
                if (tabItems.isEmpty()) {
                    val (emptyTitle, emptySubtitle) = when (activeTab) {
                        TasksTab.IMPORTANT_TO_YOU -> "Nothing urgent right now" to "Roll-targeted, name, or @tag alerts during 9 AM – 5 PM will appear here."
                        TasksTab.ASSIGNMENTS -> "No assignments yet" to "Any assignments or submissions shared in your groups will appear here."
                        TasksTab.TESTS -> "No tests or interims" to "Upcoming quizzes, vivas, interims, and exams will appear here."
                        TasksTab.CANCELLED -> "No cancelled classes" to "Any cancelled class alerts from your groups will appear here."
                        TasksTab.TEACHER_ALERTS -> "No teacher alerts" to "Roll-number teacher visit alerts will appear here and auto-clear 1 hour after the scheduled time."
                    }
                    MinimalEmptyState(
                        icon = Icons.Outlined.CheckCircle,
                        title = emptyTitle,
                        subtitle = emptySubtitle
                    )
                } else {
                    LazyColumn(
                        state = tasksListState,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(tabItems, key = { it.id }) { item ->
                            val dismissState = rememberSwipeToDismissBoxState(
                                confirmValueChange = { value ->
                                    if (value != SwipeToDismissBoxValue.Settled) {
                                        viewModel.deleteTodo(item)
                                        true
                                    } else {
                                        false
                                    }
                                }
                            )

                            LaunchedEffect(item.id, state.undoGeneration) {
                                if (dismissState.currentValue != SwipeToDismissBoxValue.Settled) {
                                    dismissState.snapTo(SwipeToDismissBoxValue.Settled)
                                }
                            }

                            val swipeAlpha = if (dismissState.targetValue != SwipeToDismissBoxValue.Settled) {
                                (1f - dismissState.progress).coerceIn(0.05f, 1f)
                            } else {
                                1f
                            }

                            Box(
                                modifier = Modifier
                                    .animateItem(
                                        fadeInSpec = null,
                                        fadeOutSpec = null,
                                        placementSpec = tween(340)
                                    )
                                    .graphicsLayer { alpha = swipeAlpha }
                            ) {
                                SwipeToDismissBox(
                                    state = dismissState,
                                    backgroundContent = {},
                                    content = {
                                        val sourceMsg = item.sourceMessageId?.let { state.messagesById[it] }
                                        val isAssignmentTask = item.category == MessageCategory.ASSIGNMENT ||
                                            item.category == MessageCategory.TEST_EXAM
                                        TodoItemCard(
                                            item = item,
                                            reminderLeadHours = state.reminderLeadHours,
                                            selectedElective = state.selectedElective,
                                            onToggleDone = if (isAssignmentTask) {
                                                {
                                                    if (!SilentModeSoundPlayer.vibrateButtonTap(context)) {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    }
                                                    viewModel.toggleDone(item)
                                                }
                                            } else {
                                                null
                                            },
                                            onDismissClick = if (!isAssignmentTask) {
                                                { viewModel.deleteTodo(item) }
                                            } else {
                                                null
                                            },
                                            onEditClick = if (isAssignmentTask) {
                                                { editingFullTodo = item }
                                            } else {
                                                null
                                            },
                                            onSetDueClick = if (isAssignmentTask) {
                                                { editingDueTodo = item }
                                            } else {
                                                null
                                            },
                                            onViewMessageClick = sourceMsg?.let { msg -> { inspectedMessage = msg } }
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }

            val showTasksScrollTop by remember {
                derivedStateOf { tasksListState.firstVisibleItemIndex >= 4 }
            }
            val tasksScrollScope = rememberCoroutineScope()
            ScrollToTopButton(
                visible = showTasksScrollTop && state.items.isNotEmpty(),
                onClick = {
                    tasksScrollScope.launch { tasksListState.smoothScrollToTop() }
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp)
            )
        }

        // Bottom control bar above the floating bottom nav:
        // sub-page pills on left + '+' button on bottom right
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 92.dp)
                .onGloballyPositioned { coords ->
                    if (rootHeightPx > 0) {
                        val topY = coords.positionInParent().y.toInt()
                        bottomControlsHeightPx = (rootHeightPx - topY).coerceAtLeast(0)
                    }
                }
                .onSizeChanged {
                    if (bottomControlsHeightPx == 0) bottomControlsHeightPx = it.height
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LazyRow(
                state = tabListState,
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(tabs) { tab ->
                    val label = when {
                        tab == TasksTab.IMPORTANT_TO_YOU && state.importantCount > 0 ->
                            "${tab.label} (${state.importantCount})"
                        tab == TasksTab.ASSIGNMENTS && state.assignmentCount > 0 ->
                            "${tab.label} (${state.assignmentCount})"
                        tab == TasksTab.TESTS && state.testsCount > 0 ->
                            "${tab.label} (${state.testsCount})"
                        else -> tab.label
                    }
                    MinimalFilterPill(
                        label = label,
                        selected = state.selectedTab == tab,
                        onClick = { viewModel.selectTab(tab) }
                    )
                }
            }

            if (LocalPixelArtMode.current) {
                PixelCircleBox(
                    fillColor = palette.primary,
                    bordered = false,
                    modifier = Modifier
                        .size(40.dp)
                        .clickable { showAddDialog = true }
                ) {
                    PixelIcon(
                        resId = R.drawable.pixel_icon_plus,
                        contentDescription = "New Assignment",
                        tint = palette.onPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else {
                Surface(
                    color = palette.primary,
                    shape = CircleShape,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable { showAddDialog = true }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "New Assignment",
                            tint = palette.onPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }

    val msgToShow = inspectedMessage
    if (msgToShow != null) {
        ModalBottomSheet(
            onDismissRequest = { inspectedMessage = null },
            containerColor = palette.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "${msgToShow.groupName} · ${msgToShow.sender}",
                    style = MaterialTheme.typography.titleSmall.copy(color = palette.primaryText)
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = DateTimeFormatter.ofPattern("EEE, d MMM · h:mm a")
                        .withZone(ZoneId.systemDefault())
                        .format(Instant.ofEpochMilli(msgToShow.timestamp)),
                    style = MaterialTheme.typography.labelSmall
                )
                Spacer(Modifier.height(10.dp))
                Text(text = msgToShow.text, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(22.dp))
            }
        }
    }

    val dueTarget = editingDueTodo
    if (dueTarget != null) {
        DeadlinePickerFlow(
            initialMillis = dueTarget.dueAtMillis,
            onDismiss = { editingDueTodo = null },
            onConfirm = { millis, label ->
                viewModel.updateDueAt(dueTarget.id, millis, label)
                editingDueTodo = null
            }
        )
    }

    val editTarget = editingFullTodo
    if (editTarget != null) {
        EditTodoDialog(
            todo = editTarget,
            defaultLeadHours = state.reminderLeadHours,
            selectedElective = state.selectedElective,
            onDismiss = { editingFullTodo = null },
            onSave = { title, group, dueMillis, dueText, customHours, notes ->
                viewModel.updateTodoDetails(
                    todo = editTarget,
                    title = title,
                    groupName = group,
                    dueAtMillis = dueMillis,
                    dueDateText = dueText,
                    customLeadHours = customHours,
                    notes = notes
                )
                editingFullTodo = null
            },
            onDelete = {
                viewModel.deleteTodo(editTarget)
                editingFullTodo = null
            }
        )
    }

    if (showAddDialog) {
        AddManualAssignmentDialog(
            leadHours = state.reminderLeadHours,
            selectedElective = state.selectedElective,
            onDismiss = { showAddDialog = false },
            onAdd = { title, group, dueMillis, dueLabel, customHours ->
                viewModel.addManualAssignment(title, group, dueMillis, dueLabel, customHours)
                showAddDialog = false
            }
        )
    }
}

@Composable
fun TodoItemCard(
    item: TodoItemEntity,
    reminderLeadHours: Float = 12f,
    selectedElective: ElectiveOption? = null,
    onToggleDone: (() -> Unit)? = null,
    onDismissClick: (() -> Unit)? = null,
    onEditClick: (() -> Unit)? = null,
    onSetDueClick: (() -> Unit)? = null,
    onViewMessageClick: (() -> Unit)? = null
) {
    val palette = NotitiaColors.current
    val effectiveLeadHours = item.effectiveLeadHours(reminderLeadHours)
    val isAssignmentTask = item.category == MessageCategory.ASSIGNMENT
    val showAsDone = isAssignmentTask && item.isDone

    val doneBg = if (palette.isDark) Color(0xFF132219) else palette.successSoft.copy(alpha = 0.65f)
    val cardColor by animateColorAsState(
        targetValue = if (showAsDone) doneBg else palette.surface,
        animationSpec = tween(250),
        label = "todo_done_bg"
    )

    val formattedGroup = remember(item.groupName, selectedElective) {
        formatSubjectNameFirst(item.groupName, selectedElective)
            .replace(Regex("\\s+"), " ")
            .trim()
    }
    val formattedTitle = remember(item.title, selectedElective) {
        normalizePreservingNewlines(formatSubjectNameFirst(item.title, selectedElective))
    }
    val formattedNotes = remember(item.notes) {
        item.notes?.let { normalizePreservingNewlines(it) }
    }

    var isExpanded by remember(item.id) { mutableStateOf(false) }
    var hasTextOverflow by remember(item.id) { mutableStateOf(false) }

    NotitiaCard(
        color = cardColor,
        cornerRadius = 14.dp,
        borderless = false,
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = tween(250, easing = FastOutSlowInEasing))
            .clickable { isExpanded = !isExpanded }
    ) {
        Row(
            modifier = Modifier.padding(
                start = if (onEditClick != null) 4.dp else 14.dp,
                end = 14.dp,
                top = 12.dp,
                bottom = 12.dp
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onEditClick != null) {
                IconButton(
                    onClick = onEditClick,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "Edit task",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.width(4.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = formattedTitle,
                    maxLines = if (isExpanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { layout ->
                        if (!isExpanded && layout.hasVisualOverflow) {
                            hasTextOverflow = true
                        }
                    },
                    style = MaterialTheme.typography.titleSmall.copy(
                        color = if (showAsDone) palette.textSecondary else palette.textPrimary,
                        textDecoration = if (showAsDone) TextDecoration.LineThrough else TextDecoration.None
                    )
                )

                if (!formattedNotes.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    NotitiaPill(
                        color = palette.primarySoft,
                        cornerRadius = 8.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = formattedNotes,
                            maxLines = if (isExpanded) Int.MAX_VALUE else 2,
                            overflow = TextOverflow.Ellipsis,
                            onTextLayout = { layout ->
                                if (!isExpanded && layout.hasVisualOverflow) {
                                    hasTextOverflow = true
                                }
                            },
                            style = MaterialTheme.typography.bodySmall.copy(color = palette.primaryText),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 6.dp)
                        )
                    }
                }
                if (hasTextOverflow || isExpanded) {
                    Text(
                        text = if (isExpanded) "Show less" else "Tap to read more",
                        style = MaterialTheme.typography.labelSmall.copy(color = palette.primaryText),
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                Spacer(Modifier.height(8.dp))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    NotitiaPill(
                        color = palette.surfaceSubtle,
                        cornerRadius = 6.dp
                    ) {
                        Text(
                            text = formattedGroup,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall.copy(color = palette.textPrimary),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                        )
                    }

                    if (item.category == MessageCategory.ASSIGNMENT || item.category == MessageCategory.TEST_EXAM) {
                        val dueLabel = item.dueAtMillis?.let {
                            DateTimeFormatter.ofPattern("d MMM, h:mm a")
                                .withZone(ZoneId.systemDefault())
                                .format(Instant.ofEpochMilli(it))
                        } ?: item.dueDateText ?: "Set deadline"

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            NotitiaPill(
                                color = if (item.category == MessageCategory.TEST_EXAM) {
                                    palette.dangerSoft
                                } else if (item.dueAtMillis != null && !item.isDone) {
                                    palette.accentSoft
                                } else {
                                    palette.surfaceSubtle
                                },
                                cornerRadius = 6.dp,
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .then(if (onSetDueClick != null) Modifier.clickable(onClick = onSetDueClick) else Modifier)
                            ) {
                                Text(
                                    text = if (item.category == MessageCategory.TEST_EXAM) "Date: $dueLabel" else "Due: $dueLabel",
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = if (item.category == MessageCategory.TEST_EXAM) {
                                            palette.danger
                                        } else if (item.dueAtMillis != null && !item.isDone) {
                                            palette.accentText
                                        } else {
                                            palette.textSecondary
                                        },
                                        fontWeight = FontWeight.Medium
                                    ),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }

                            if (item.dueAtMillis != null && !item.isDone && item.category == MessageCategory.ASSIGNMENT) {
                                NotitiaPill(
                                    color = palette.primarySoft,
                                    cornerRadius = 6.dp
                                ) {
                                    Text(
                                        text = DeadlineReminderScheduler.formatHoursCompact(effectiveLeadHours),
                                        maxLines = 1,
                                        softWrap = false,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            color = palette.primaryText,
                                            fontWeight = FontWeight.Medium
                                        ),
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!isAssignmentTask) {
                        NotitiaPill(
                            color = if (item.category == MessageCategory.CLASS_CANCELLED || item.category == MessageCategory.TEST_EXAM) palette.dangerSoft else palette.accentSoft,
                            cornerRadius = 6.dp
                        ) {
                            Text(
                                text = when {
                                    item.category == MessageCategory.TEACHER_ALERT && !item.dueDateText.isNullOrBlank() ->
                                        "Visit · ${item.dueDateText}"
                                    item.category == MessageCategory.TEACHER_ALERT -> "Teacher Alert"
                                    item.category == MessageCategory.TEST_EXAM -> "Test / Interim"
                                    else -> "Alert"
                                },
                                maxLines = 1,
                                softWrap = false,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = if (item.category == MessageCategory.CLASS_CANCELLED || item.category == MessageCategory.TEST_EXAM) palette.danger else palette.accentText,
                                    fontWeight = FontWeight.Medium
                                ),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }
                    }

                    if (onViewMessageClick != null) {
                        MinimalTextButton(
                            text = "Source",
                            onClick = onViewMessageClick,
                            contentColor = palette.primaryText
                        )
                    }

                    if (isAssignmentTask && onToggleDone != null) {
                        NotitiaPill(
                            color = if (item.isDone) palette.successSoft else palette.primarySoft,
                            cornerRadius = 8.dp,
                            modifier = Modifier.clickable(onClick = onToggleDone)
                        ) {
                            Text(
                                text = if (item.isDone) "Completed" else "Done",
                                maxLines = 1,
                                softWrap = false,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    color = if (item.isDone) palette.success else palette.primaryText,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    } else if (onDismissClick != null) {
                        Surface(
                            color = palette.surfaceSubtle,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onDismissClick)
                        ) {
                            Text(
                                text = "Dismiss",
                                maxLines = 1,
                                softWrap = false,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    color = palette.textPrimary,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun normalizePreservingNewlines(text: String): String {
    return text
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .lines()
        .joinToString("\n") { line -> line.replace(Regex("[ \\t]+"), " ").trim() }
        .replace(Regex("\\n{3,}"), "\n\n")
        .trim()
}

private fun formatSubjectNameFirst(raw: String, selectedElective: ElectiveOption?): String {
    var result = raw
    SubjectMatcher.subjectDisplayNames.forEach { (code, name) ->
        val resolvedName = if (code == "FREE_ELECTIVE" && selectedElective != null) {
            selectedElective.shortTitle
        } else {
            name
        }
        val resolvedCode = if (code == "FREE_ELECTIVE" && selectedElective != null) {
            selectedElective.code
        } else {
            code
        }
        // Rewrite "CODE · Name" -> "Name · CODE"
        val codeDotName = "$code · $resolvedName"
        val nameDotCode = "$resolvedName · $resolvedCode"
        if (result.equals(code, ignoreCase = true)) {
            result = nameDotCode
        } else if (result.contains(codeDotName, ignoreCase = true)) {
            result = result.replace(codeDotName, nameDotCode, ignoreCase = true)
        } else if (result.startsWith("$code · ", ignoreCase = true)) {
            result = "$resolvedName ($resolvedCode) · " + result.substring(code.length + 3)
        }
    }
    return result
}

@Composable
fun EditTodoDialog(
    todo: TodoItemEntity,
    defaultLeadHours: Float,
    selectedElective: ElectiveOption?,
    onDismiss: () -> Unit,
    onSave: (
        title: String,
        groupName: String,
        dueAtMillis: Long?,
        dueDateText: String?,
        customLeadHours: Float?,
        notes: String?
    ) -> Unit,
    onDelete: () -> Unit
) {
    val palette = NotitiaColors.current
    val subjectChoices = remember(selectedElective, todo.groupName) {
        buildList {
            if (todo.groupName.isNotBlank()) add(formatSubjectNameFirst(todo.groupName, selectedElective))
            SubjectMatcher.subjectDisplayNames.forEach { (code, name) ->
                val label = if (code == "FREE_ELECTIVE" && selectedElective != null) {
                    "${selectedElective.shortTitle} · ${selectedElective.code}"
                } else {
                    "$name · $code"
                }
                if (label !in this) add(label)
            }
            if ("Personal / Other" !in this) add("Personal / Other")
        }
    }

    var title by remember(todo.id) { mutableStateOf(todo.title) }
    var group by remember(todo.id) { mutableStateOf(formatSubjectNameFirst(todo.groupName, selectedElective)) }
    var groupExpanded by remember { mutableStateOf(false) }
    var dueAtMillis by remember(todo.id) { mutableStateOf(todo.dueAtMillis) }
    var dueDateText by remember(todo.id) { mutableStateOf(todo.dueDateText) }
    var customLeadHours by remember(todo.id) { mutableStateOf(todo.customLeadHoursOrNull()) }
    var notes by remember(todo.id) { mutableStateOf(todo.notes ?: "") }
    var showDeadlinePicker by remember { mutableStateOf(false) }
    var showCustomHoursDialog by remember { mutableStateOf(false) }

    val presets = listOf(0.5f, 3f, 6f, 12f, 24f, 48f)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text("Edit Task", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                NotitiaTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    textStyle = MaterialTheme.typography.titleSmall.copy(color = palette.textPrimary),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth()
                )

                Box {
                    MinimalTonalButton(
                        text = "Subject: $group",
                        onClick = { groupExpanded = true },
                        modifier = Modifier.fillMaxWidth()
                    )
                    DropdownMenu(
                        expanded = groupExpanded,
                        onDismissRequest = { groupExpanded = false }
                    ) {
                        subjectChoices.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(option) },
                                onClick = {
                                    group = option
                                    groupExpanded = false
                                }
                            )
                        }
                    }
                }

                if (todo.category == MessageCategory.ASSIGNMENT) {
                    val currentDueDisplay = dueAtMillis?.let {
                        DateTimeFormatter.ofPattern("d MMM, h:mm a")
                            .withZone(ZoneId.systemDefault())
                            .format(Instant.ofEpochMilli(it))
                    } ?: dueDateText ?: "No deadline set"

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MinimalTonalButton(
                            text = "Due: $currentDueDisplay",
                            onClick = { showDeadlinePicker = true },
                            containerColor = palette.primarySoft,
                            contentColor = palette.primaryText,
                            modifier = Modifier.weight(1f)
                        )
                        if (dueAtMillis != null || dueDateText != null) {
                            MinimalTextButton(
                                text = "Clear",
                                onClick = {
                                    dueAtMillis = null
                                    dueDateText = null
                                },
                                contentColor = palette.danger
                            )
                        }
                    }

                    Text(
                        text = "Notification Lead Time (${DeadlineReminderScheduler.formatHoursCompact(customLeadHours ?: defaultLeadHours)})",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MinimalFilterPill(
                            label = "Default (${DeadlineReminderScheduler.formatHoursCompact(defaultLeadHours)})",
                            selected = customLeadHours == null,
                            onClick = { customLeadHours = null }
                        )
                        presets.forEach { h ->
                            MinimalFilterPill(
                                label = DeadlineReminderScheduler.formatHoursCompact(h),
                                selected = customLeadHours?.let { abs(it - h) < 0.005f } == true,
                                onClick = { customLeadHours = h }
                            )
                        }
                        val isCustom = customLeadHours != null && presets.none { abs(it - customLeadHours!!) < 0.005f }
                        MinimalFilterPill(
                            label = if (isCustom) {
                                "Custom (${DeadlineReminderScheduler.formatHoursCompact(customLeadHours!!)})"
                            } else {
                                "Custom"
                            },
                            selected = isCustom,
                            onClick = { showCustomHoursDialog = true }
                        )
                    }
                }

                NotitiaTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )

                MinimalTextButton(
                    text = "Delete Task",
                    onClick = onDelete,
                    contentColor = palette.danger
                )
            }
        },
        confirmButton = {
            MinimalButton(
                text = "Save",
                enabled = title.isNotBlank(),
                onClick = {
                    onSave(title, group, dueAtMillis, dueDateText, customLeadHours, notes)
                }
            )
        },
        dismissButton = {
            MinimalTextButton(
                text = "Cancel",
                onClick = onDismiss,
                contentColor = palette.textSecondary
            )
        }
    )

    if (showDeadlinePicker) {
        DeadlinePickerFlow(
            initialMillis = dueAtMillis,
            onDismiss = { showDeadlinePicker = false },
            onConfirm = { millis, label ->
                dueAtMillis = millis
                dueDateText = label
                showDeadlinePicker = false
            }
        )
    }

    if (showCustomHoursDialog) {
        CustomHoursPickerDialog(
            initialHours = customLeadHours ?: defaultLeadHours,
            onDismiss = { showCustomHoursDialog = false },
            onConfirm = { h ->
                customLeadHours = h
                showCustomHoursDialog = false
            }
        )
    }
}

@Composable
private fun CustomHoursPickerDialog(
    initialHours: Float,
    onDismiss: () -> Unit,
    onConfirm: (Float) -> Unit
) {
    val palette = NotitiaColors.current
    var text by remember { mutableStateOf(DeadlineReminderScheduler.formatHoursNumber(initialHours)) }
    val parsed = text.toFloatOrNull()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text("Custom Reminder Lead Time", style = MaterialTheme.typography.titleMedium) },
        text = {
            NotitiaTextField(
                value = text,
                onValueChange = { input -> text = filterDecimalHoursInput(input) },
                label = { Text("Hours before deadline (e.g. 0.5 = 30m, max 168)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            MinimalButton(
                text = "Set",
                enabled = parsed != null && parsed >= 0.02f && parsed <= 168f,
                onClick = { parsed?.let(onConfirm) }
            )
        },
        dismissButton = {
            MinimalTextButton(
                text = "Cancel",
                onClick = onDismiss,
                contentColor = palette.textSecondary
            )
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeadlinePickerFlow(
    initialMillis: Long?,
    onDismiss: () -> Unit,
    onConfirm: (Long, String) -> Unit
) {
    val palette = NotitiaColors.current
    var pickedDate by remember { mutableStateOf<LocalDate?>(null) }

    if (pickedDate == null) {
        val dateState = rememberDatePickerState(
            initialSelectedDateMillis = initialMillis ?: System.currentTimeMillis()
        )
        DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = {
                MinimalTextButton(
                    text = "Next",
                    onClick = {
                        val utcMillis = dateState.selectedDateMillis ?: System.currentTimeMillis()
                        pickedDate = Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC).toLocalDate()
                    }
                )
            },
            dismissButton = {
                MinimalTextButton(
                    text = "Cancel",
                    onClick = onDismiss,
                    contentColor = palette.textSecondary
                )
            }
        ) {
            DatePicker(state = dateState)
        }
    } else {
        val existingTime = initialMillis?.let {
            Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalTime()
        } ?: LocalTime.of(23, 59)
        val timeState = rememberTimePickerState(
            initialHour = existingTime.hour,
            initialMinute = existingTime.minute
        )
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = palette.surface,
            title = { Text("Deadline Time", style = MaterialTheme.typography.titleMedium) },
            text = { TimePicker(state = timeState) },
            confirmButton = {
                MinimalButton(
                    text = "Save",
                    onClick = {
                        val date = pickedDate ?: LocalDate.now()
                        val time = LocalTime.of(timeState.hour, timeState.minute)
                        val zdt = ZonedDateTime.of(date, time, ZoneId.systemDefault())
                        val formatted = zdt.format(DateTimeFormatter.ofPattern("d MMM, h:mm a"))
                        onConfirm(zdt.toInstant().toEpochMilli(), formatted)
                    }
                )
            },
            dismissButton = {
                MinimalTextButton(
                    text = "Cancel",
                    onClick = onDismiss,
                    contentColor = palette.textSecondary
                )
            }
        )
    }
}

@Composable
private fun AddManualAssignmentDialog(
    leadHours: Float,
    selectedElective: ElectiveOption?,
    onDismiss: () -> Unit,
    onAdd: (title: String, group: String, dueMillis: Long?, dueLabel: String?, customLeadHours: Float?) -> Unit
) {
    val palette = NotitiaColors.current
    val subjectChoices = remember(selectedElective) {
        buildList {
            SubjectMatcher.subjectDisplayNames.forEach { (code, name) ->
                if (code == "FREE_ELECTIVE" && selectedElective != null) {
                    add("${selectedElective.shortTitle} · ${selectedElective.code}")
                } else {
                    add("$name · $code")
                }
            }
            add("Personal / Other")
        }
    }
    var title by remember { mutableStateOf("") }
    var selectedCourse by remember { mutableStateOf(subjectChoices.first()) }
    var dropdownExpanded by remember { mutableStateOf(false) }
    var pickedMillis by remember { mutableStateOf<Long?>(null) }
    var pickedLabel by remember { mutableStateOf<String?>(null) }
    var customLeadHours by remember { mutableStateOf<Float?>(null) }
    var showPicker by remember { mutableStateOf(false) }
    var showCustomHoursDialog by remember { mutableStateOf(false) }
    val presets = listOf(0.5f, 3f, 6f, 12f, 24f, 48f)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text("New Assignment", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NotitiaTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Assignment Title") },
                    textStyle = MaterialTheme.typography.titleSmall.copy(color = palette.textPrimary),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth()
                )
                Box {
                    MinimalTonalButton(
                        text = "Subject: $selectedCourse",
                        onClick = { dropdownExpanded = true },
                        modifier = Modifier.fillMaxWidth()
                    )
                    DropdownMenu(
                        expanded = dropdownExpanded,
                        onDismissRequest = { dropdownExpanded = false }
                    ) {
                        subjectChoices.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(option) },
                                onClick = {
                                    selectedCourse = option
                                    dropdownExpanded = false
                                }
                            )
                        }
                    }
                }
                MinimalTonalButton(
                    text = pickedLabel?.let { "Due: $it" }
                        ?: "Pick Deadline (${DeadlineReminderScheduler.formatHoursCompact(customLeadHours ?: leadHours)} reminder)",
                    onClick = { showPicker = true },
                    containerColor = palette.primarySoft,
                    contentColor = palette.primaryText,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Reminder Lead Time (${DeadlineReminderScheduler.formatHoursCompact(customLeadHours ?: leadHours)})",
                    style = MaterialTheme.typography.labelMedium
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MinimalFilterPill(
                        label = "Default (${DeadlineReminderScheduler.formatHoursCompact(leadHours)})",
                        selected = customLeadHours == null,
                        onClick = { customLeadHours = null }
                    )
                    presets.forEach { h ->
                        MinimalFilterPill(
                            label = DeadlineReminderScheduler.formatHoursCompact(h),
                            selected = customLeadHours?.let { abs(it - h) < 0.005f } == true,
                            onClick = { customLeadHours = h }
                        )
                    }
                    val isCustom = customLeadHours != null && presets.none { abs(it - customLeadHours!!) < 0.005f }
                    MinimalFilterPill(
                        label = if (isCustom) {
                            "Custom (${DeadlineReminderScheduler.formatHoursCompact(customLeadHours!!)})"
                        } else {
                            "Custom"
                        },
                        selected = isCustom,
                        onClick = { showCustomHoursDialog = true }
                    )
                }
            }
        },
        confirmButton = {
            MinimalButton(
                text = "Add",
                enabled = title.isNotBlank(),
                onClick = { onAdd(title, selectedCourse, pickedMillis, pickedLabel, customLeadHours) }
            )
        },
        dismissButton = {
            MinimalTextButton(
                text = "Cancel",
                onClick = onDismiss,
                contentColor = palette.textSecondary
            )
        }
    )

    if (showPicker) {
        DeadlinePickerFlow(
            initialMillis = pickedMillis,
            onDismiss = { showPicker = false },
            onConfirm = { millis, label ->
                pickedMillis = millis
                pickedLabel = label
                showPicker = false
            }
        )
    }

    if (showCustomHoursDialog) {
        CustomHoursPickerDialog(
            initialHours = customLeadHours ?: leadHours,
            onDismiss = { showCustomHoursDialog = false },
            onConfirm = { h ->
                customLeadHours = h
                showCustomHoursDialog = false
            }
        )
    }
}

private fun filterDecimalHoursInput(input: String): String {
    val sb = StringBuilder()
    var seenDot = false
    for (ch in input) {
        if (ch.isDigit()) {
            sb.append(ch)
        } else if (ch == '.' && !seenDot) {
            seenDot = true
            sb.append(ch)
        }
        if (sb.length >= 6) break
    }
    return sb.toString()
}
