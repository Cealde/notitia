package com.notitia.app.ui.screens

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.Dp
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.notitia.app.ui.components.ScrollToTopButton
import com.notitia.app.ui.components.smoothScrollToTop
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.notitia.app.data.local.MessageCategory
import com.notitia.app.data.local.MessageEntity
import com.notitia.app.data.preferences.FeedSwipeDefault
import com.notitia.app.ui.components.CategoryBadge
import com.notitia.app.ui.components.MinimalEmptyState
import com.notitia.app.ui.components.MinimalFilterPill
import com.notitia.app.ui.components.MinimalTextButton
import com.notitia.app.ui.components.MinimalTonalButton
import com.notitia.app.ui.components.NotitiaCard
import com.notitia.app.ui.components.NotitiaPill
import com.notitia.app.domain.classifier.DueDateParser
import com.notitia.app.domain.timetable.RoomExtractor
import com.notitia.app.domain.timetable.SubjectMatcher
import com.notitia.app.ui.components.SectionHeader
import com.notitia.app.ui.components.horizontalSwipeNavigation
import com.notitia.app.ui.theme.LocalUse24HourTime
import com.notitia.app.ui.theme.NotitiaColors
import com.notitia.app.ui.theme.TimeFormatHelper
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    viewModel: FeedViewModel,
    modifier: Modifier = Modifier
) {
    val palette = NotitiaColors.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var messageToReclassify by remember { mutableStateOf<MessageEntity?>(null) }
    val filters = FeedCategoryFilter.entries
    val categoryListState = rememberLazyListState()
    val groupListState = rememberLazyListState()
    val feedListStates = remember { mutableStateMapOf<Pair<FeedCategoryFilter, String?>, LazyListState>() }
    val activeFeedKey = Pair(state.selectedCategoryFilter, state.selectedGroup)
    val activeFeedListState = feedListStates.getOrPut(activeFeedKey) { LazyListState() }
    var rootHeightPx by remember { mutableIntStateOf(0) }
    var bottomControlsHeightPx by remember { mutableIntStateOf(0) }

    val doubleTapSlopPx = with(LocalDensity.current) { 20.dp.toPx() }

    LaunchedEffect(activeFeedKey) {
        activeFeedListState.scrollToItem(0)
    }

    LaunchedEffect(state.selectedCategoryFilter) {
        val idx = filters.indexOf(state.selectedCategoryFilter)
        if (idx >= 0) categoryListState.animateScrollToItem(idx)
    }

    LaunchedEffect(state.selectedGroup, state.enabledGroups) {
        val idx = if (state.selectedGroup == null) {
            0
        } else {
            val found = state.enabledGroups.indexOfFirst { it.groupName == state.selectedGroup }
            if (found >= 0) found + 1 else 0
        }
        groupListState.animateScrollToItem(idx)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .onSizeChanged { rootHeightPx = it.height }
            .pointerInput(Unit) {
                var lastUpTime = 0L
                var lastUpX = 0f
                var lastUpY = 0f
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downTime = System.currentTimeMillis()
                    val downPos = down.position
                    var movedTooMuch = false
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Final)
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if ((ch.position - downPos).getDistance() > doubleTapSlopPx) {
                            movedTooMuch = true
                        }
                        if (!ch.pressed) {
                            val upTime = System.currentTimeMillis()
                            if (!movedTooMuch && upTime - downTime < 260L) {
                                val distFromLast = kotlin.math.hypot(
                                    (ch.position.x - lastUpX).toDouble(),
                                    (ch.position.y - lastUpY).toDouble()
                                )
                                if (upTime - lastUpTime in 40L..340L && distFromLast < doubleTapSlopPx * 2.5) {
                                    viewModel.toggleSwipeMode()
                                    performSubtleDoubleTapVibrate(context, haptic)
                                    lastUpTime = 0L
                                } else {
                                    lastUpTime = upTime
                                    lastUpX = ch.position.x
                                    lastUpY = ch.position.y
                                }
                            }
                            break
                        }
                    }
                }
            }
            .horizontalSwipeNavigation(
                state.activeSwipeMode,
                state.selectedCategoryFilter,
                state.selectedGroup,
                state.enabledGroups,
                splitAtHalfHeight = true,
                screenHeightPx = rootHeightPx,
                bottomExcludePx = bottomControlsHeightPx,
                splitFraction = 0.52f,
                onSwipeLeft = {
                    if (state.activeSwipeMode == FeedSwipeDefault.CATEGORY) {
                        val idx = filters.indexOf(state.selectedCategoryFilter)
                        if (idx < filters.lastIndex) {
                            viewModel.selectCategoryFilter(filters[idx + 1])
                        }
                    } else {
                        val groupKeys: List<String?> = listOf(null) + state.enabledGroups.map { it.groupName }
                        val idx = groupKeys.indexOf(state.selectedGroup)
                        if (idx >= 0 && idx < groupKeys.lastIndex) {
                            viewModel.selectGroup(groupKeys[idx + 1])
                        }
                    }
                },
                onSwipeRight = {
                    if (state.activeSwipeMode == FeedSwipeDefault.CATEGORY) {
                        val idx = filters.indexOf(state.selectedCategoryFilter)
                        if (idx > 0) {
                            viewModel.selectCategoryFilter(filters[idx - 1])
                        }
                    } else {
                        val groupKeys: List<String?> = listOf(null) + state.enabledGroups.map { it.groupName }
                        val idx = groupKeys.indexOf(state.selectedGroup)
                        if (idx > 0) {
                            viewModel.selectGroup(groupKeys[idx - 1])
                        }
                    }
                }
            )
    ) {
        SectionHeader(
            title = "Gathered Info & Feed",
            subtitle = "${state.testsCount} tests · ${state.assignmentCount} assignments · ${state.cancelledCount} cancelled · ${state.questionCount} questions",
            trailing = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (state.messages.isNotEmpty()) {
                        MinimalTextButton(
                            text = "Clear All",
                            onClick = { viewModel.clearAllMessages() },
                            contentColor = palette.danger
                        )
                    }
                    MinimalTonalButton(
                        text = if (state.listenerLive.isConnected) "Rescan" else "Listener Off",
                        onClick = { viewModel.syncNow() },
                        containerColor = if (state.listenerLive.isConnected) palette.primarySoft else palette.surfaceSubtle,
                        contentColor = if (state.listenerLive.isConnected) palette.primaryText else palette.textSecondary
                    )
                }
            }
        )

        Box(modifier = Modifier.weight(1f)) {
            AnimatedContent(
                targetState = activeFeedKey,
                transitionSpec = {
                    val catDir = targetState.first.ordinal.compareTo(initialState.first.ordinal)
                    val dir = if (catDir != 0) catDir else 1
                    slideInHorizontally(animationSpec = tween(220)) { dir * it } togetherWith
                        slideOutHorizontally(animationSpec = tween(200)) { -dir * it }
                },
                modifier = Modifier.fillMaxSize(),
                label = "feed_subpage_slide"
            ) { (catFilter, grpFilter) ->
                val pageMessages = remember(state.allBatchMessages, catFilter, grpFilter) {
                    state.allBatchMessages.filter { msg ->
                        val groupOk = grpFilter == null || msg.groupName == grpFilter
                        val catOk = when (catFilter) {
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
                }
                val pageListState = remember(catFilter, grpFilter) {
                    feedListStates.getOrPut(Pair(catFilter, grpFilter)) { LazyListState() }
                }
                if (pageMessages.isEmpty()) {
                    MinimalEmptyState(
                        icon = Icons.Outlined.Inbox,
                        title = "Nothing here yet",
                        subtitle = "Any updates from your enabled WhatsApp groups will appear here automatically.",
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    LazyColumn(
                        state = pageListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(pageMessages, key = { "${catFilter.name}_${grpFilter.orEmpty()}_${it.id}" }) { msg ->
                            val dismissState = rememberSwipeToDismissBoxState(
                                confirmValueChange = { value ->
                                    if (value != SwipeToDismissBoxValue.Settled) {
                                        viewModel.deleteMessage(msg)
                                        true
                                    } else {
                                        false
                                    }
                                }
                            )

                            LaunchedEffect(msg.id, state.undoGeneration) {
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
                                        placementSpec = tween(320)
                                    )
                                    .graphicsLayer { alpha = swipeAlpha }
                            ) {
                                SwipeToDismissBox(
                                    state = dismissState,
                                    backgroundContent = {},
                                    content = {
                                        FeedMessageCard(
                                            message = msg,
                                            canRevert = msg.id in state.activeEffectMessageIds,
                                            onCategoryClick = { messageToReclassify = msg },
                                            onRevertClick = { viewModel.revertMessageEffect(msg) },
                                            onAddMissedTestClick = { viewModel.acceptMissedTest(msg) },
                                            onDismissClick = {
                                                if (msg.category == MessageCategory.MISSED_TEST) {
                                                    viewModel.dismissMissedTest(msg)
                                                } else {
                                                    viewModel.deleteMessage(msg)
                                                }
                                            }
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }

            val showScrollToTop by remember(activeFeedListState) {
                derivedStateOf { activeFeedListState.firstVisibleItemIndex >= 4 }
            }
            val feedScrollScope = rememberCoroutineScope()
            ScrollToTopButton(
                visible = showScrollToTop && state.messages.isNotEmpty(),
                onClick = {
                    feedScrollScope.launch { activeFeedListState.smoothScrollToTop() }
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp)
            )
        }

        // Sub-page rows at the bottom above the navigation bar, auto-scrolling when selected.
        // Double-tapping anywhere on Feed switches which row is controlled by left/right swipe,
        // highlighted with a theme-based color indicator.
        val groupsRowActive = state.activeSwipeMode == FeedSwipeDefault.GROUPS
        val categoryRowActive = state.activeSwipeMode == FeedSwipeDefault.CATEGORY
        val activeRowBg by animateColorAsState(
            targetValue = palette.primary,
            animationSpec = tween(220),
            label = "feed_active_row_bg"
        )
        val inactiveRowBg by animateColorAsState(
            targetValue = palette.primarySoft,
            animationSpec = tween(220),
            label = "feed_inactive_row_bg"
        )
        val groupsSelectedBg by animateColorAsState(
            targetValue = if (groupsRowActive) activeRowBg else inactiveRowBg,
            animationSpec = tween(220),
            label = "feed_groups_sel_bg"
        )
        val groupsSelectedFg by animateColorAsState(
            targetValue = if (groupsRowActive) palette.onPrimary else palette.primaryText,
            animationSpec = tween(220),
            label = "feed_groups_sel_fg"
        )
        val categorySelectedBg by animateColorAsState(
            targetValue = if (categoryRowActive) activeRowBg else inactiveRowBg,
            animationSpec = tween(220),
            label = "feed_cat_sel_bg"
        )
        val categorySelectedFg by animateColorAsState(
            targetValue = if (categoryRowActive) palette.onPrimary else palette.primaryText,
            animationSpec = tween(220),
            label = "feed_cat_sel_fg"
        )
        val groupsStripBg by animateColorAsState(
            targetValue = if (groupsRowActive) palette.primary.copy(alpha = 0.14f) else Color.Transparent,
            animationSpec = tween(220),
            label = "feed_groups_strip_bg"
        )
        val categoryStripBg by animateColorAsState(
            targetValue = if (categoryRowActive) palette.primary.copy(alpha = 0.14f) else Color.Transparent,
            animationSpec = tween(220),
            label = "feed_cat_strip_bg"
        )
        val groupsDotColor by animateColorAsState(
            targetValue = if (groupsRowActive) palette.primary else palette.divider.copy(alpha = 0.5f),
            animationSpec = tween(220),
            label = "feed_groups_dot"
        )
        val categoryDotColor by animateColorAsState(
            targetValue = if (categoryRowActive) palette.primary else palette.divider.copy(alpha = 0.5f),
            animationSpec = tween(220),
            label = "feed_cat_dot"
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(top = 6.dp, bottom = 92.dp)
                .onGloballyPositioned { coords ->
                    if (rootHeightPx > 0) {
                        val topY = coords.positionInParent().y.toInt()
                        bottomControlsHeightPx = (rootHeightPx - topY).coerceAtLeast(0)
                    }
                }
                .onSizeChanged {
                    if (bottomControlsHeightPx == 0) bottomControlsHeightPx = it.height
                },
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (state.enabledGroups.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                        .background(groupsStripBg, RoundedCornerShape(16.dp))
                        .padding(start = 8.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = if (groupsRowActive) 6.dp else 4.dp, height = if (groupsRowActive) 22.dp else 10.dp)
                            .background(groupsDotColor, CircleShape)
                    )
                    LazyRow(
                        state = groupListState,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(start = 8.dp, end = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item {
                            MinimalFilterPill(
                                label = "All Groups",
                                selected = state.selectedGroup == null,
                                selectedContainerColor = groupsSelectedBg,
                                selectedContentColor = groupsSelectedFg,
                                onClick = { viewModel.selectGroup(null) }
                            )
                        }
                        items(state.enabledGroups, key = { it.groupName }) { group ->
                            MinimalFilterPill(
                                label = group.groupName,
                                selected = state.selectedGroup == group.groupName,
                                selectedContainerColor = groupsSelectedBg,
                                selectedContentColor = groupsSelectedFg,
                                onClick = { viewModel.selectGroup(group.groupName) }
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .background(categoryStripBg, RoundedCornerShape(16.dp))
                    .padding(start = 8.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(width = if (categoryRowActive) 6.dp else 4.dp, height = if (categoryRowActive) 22.dp else 10.dp)
                        .background(categoryDotColor, CircleShape)
                )
                LazyRow(
                    state = categoryListState,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 8.dp, end = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filters) { filter ->
                        MinimalFilterPill(
                            label = filter.label,
                            selected = state.selectedCategoryFilter == filter,
                            selectedContainerColor = categorySelectedBg,
                            selectedContentColor = categorySelectedFg,
                            onClick = { viewModel.selectCategoryFilter(filter) }
                        )
                    }
                }
            }
        }
    }

    val target = messageToReclassify
    if (target != null) {
        ModalBottomSheet(
            onDismissRequest = { messageToReclassify = null },
            containerColor = palette.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
            ) {
                Text(text = "Reclassify Message", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = target.text,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 3
                )
                Spacer(Modifier.height(14.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MessageCategory.entries.forEach { cat ->
                        val isCurrent = target.category == cat
                        MinimalTonalButton(
                            text = when (cat) {
                                MessageCategory.ASSIGNMENT -> "Assignment (adds to To-Do & Calendar)"
                                MessageCategory.TEST_EXAM -> "Test / Interim (adds to Tests & Calendar)"
                                MessageCategory.MISSED_TEST -> "Missed Test / Retest (action prompt in Feed)"
                                MessageCategory.CLASS_CANCELLED -> "Class Cancelled (updates Timetable)"
                                MessageCategory.CLASS_REPLACED -> "Class Replaced / Moved (updates Timetable)"
                                MessageCategory.HOLIDAY -> "Holiday (marks day as holiday)"
                                MessageCategory.NO_HOLIDAY -> "Working Day / No Holiday (removes holiday)"
                                MessageCategory.QUESTION -> "Question (adds to Questions list)"
                                MessageCategory.TEACHER_ALERT -> "Teacher Alert (expiring visit alert)"
                                MessageCategory.BRING_ITEM -> "Bring Copy / Laptop (6 AM silent reminder)"
                                MessageCategory.OTHER -> "Other (feed only)"
                            },
                            onClick = {
                                viewModel.reclassify(target.id, cat)
                                messageToReclassify = null
                            },
                            containerColor = if (isCurrent) palette.primarySoft else palette.surfaceSubtle,
                            contentColor = if (isCurrent) palette.primaryText else palette.textPrimary,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun FeedMessageCard(
    message: MessageEntity,
    canRevert: Boolean,
    onCategoryClick: () -> Unit,
    onRevertClick: () -> Unit,
    onAddMissedTestClick: () -> Unit,
    onDismissClick: () -> Unit
) {
    val palette = NotitiaColors.current
    val isMissedTest = message.category == MessageCategory.MISSED_TEST
    val isRelocated = remember(message.category, message.text) {
        isRelocatedFeedMessage(message)
    }
    var isExpanded by remember(message.id) { mutableStateOf(false) }
    var hasOverflow by remember(message.id) { mutableStateOf(false) }
    val use24Hour = LocalUse24HourTime.current
    val timeFormatted = remember(message.timestamp, use24Hour) {
        TimeFormatHelper.formatSentShort(message.timestamp, use24Hour)
    }

    NotitiaCard(
        color = if (isMissedTest) palette.accentSoft else palette.surface,
        cornerRadius = 14.dp,
        borderColor = if (isMissedTest) palette.primary else com.notitia.app.ui.components.pixelOutlineColor(),
        borderless = false,
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = tween(250, easing = FastOutSlowInEasing))
            .clickable { isExpanded = !isExpanded }
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    NotitiaPill(
                        color = palette.surfaceSubtle,
                        cornerRadius = 6.dp
                    ) {
                        Text(
                            text = message.groupName,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Text(
                        text = message.sender,
                        style = MaterialTheme.typography.labelMedium.copy(color = palette.textPrimary),
                        maxLines = 1
                    )
                }
                Text(
                    text = timeFormatted,
                    style = MaterialTheme.typography.labelSmall
                )
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = message.text,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = if (isExpanded) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { layout ->
                    if (!isExpanded) {
                        hasOverflow = layout.hasVisualOverflow
                    }
                }
            )
            if (hasOverflow || isExpanded) {
                Text(
                    text = if (isExpanded) "Show less" else "Tap to read more",
                    style = MaterialTheme.typography.labelSmall.copy(color = palette.primaryText),
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            Spacer(Modifier.height(8.dp))
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CategoryBadge(category = message.category, onClick = onCategoryClick, isRelocated = isRelocated)

                    if (!message.detectedSubjectCode.isNullOrBlank()) {
                        val subjectLabel = SubjectMatcher.shortSubjectNames[message.detectedSubjectCode]
                            ?: message.detectedSubjectCode
                        NotitiaPill(
                            color = palette.surfaceSubtle,
                            cornerRadius = 6.dp
                        ) {
                            Text(
                                text = subjectLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall.copy(color = palette.secondary),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val dueLabel = remember(message.extractedDueDateText, message.timestamp, use24Hour) {
                        val parsedDueMillis = message.extractedDueDateText
                            ?.takeIf { it.isNotBlank() }
                            ?.let { DueDateParser.parse(it, message.timestamp)?.dueAtMillis }
                        TimeFormatHelper.formatDueDisplay(
                            rawDueDateText = message.extractedDueDateText,
                            dueAtMillis = parsedDueMillis,
                            use24Hour = use24Hour
                        )
                    }
                    if (!dueLabel.isNullOrBlank()) {
                        val isTest = message.category == MessageCategory.TEST_EXAM
                        NotitiaPill(
                            color = if (isTest) palette.dangerSoft else palette.accentSoft,
                            cornerRadius = 6.dp,
                            modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp)
                        ) {
                            Text(
                                text = if (isTest) "Date: $dueLabel" else "Due: $dueLabel",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = if (isTest) palette.danger else palette.accentText,
                                    fontWeight = FontWeight.Medium
                                ),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }

                    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isMissedTest) {
                                MinimalTonalButton(
                                    text = "Add",
                                    onClick = onAddMissedTestClick,
                                    containerColor = palette.primary,
                                    contentColor = palette.onPrimary
                                )
                            }
                            if (canRevert) {
                                MinimalTextButton(
                                    text = "Revert",
                                    onClick = onRevertClick,
                                    contentColor = palette.primaryText
                                )
                            }
                            MinimalTextButton(
                                text = "Dismiss",
                                onClick = onDismissClick,
                                contentColor = palette.textSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun isRelocatedFeedMessage(message: MessageEntity): Boolean {
    if (message.category != MessageCategory.CLASS_REPLACED) return false
    if (RoomExtractor.extractRooms(message.text).isEmpty()) return false
    val lower = message.text.lowercase()
    val hasSubjectSwap = Regex(
        """\b(?:replaced|substituted)\s+(?:with|by)\b|\binstead\s+of\b|\bin\s+place\s+of\b|\btaken\s+by\b|\bhandled\s+by\b|\bpre-?poned\b|\bpost-?poned\b"""
    ).containsMatchIn(lower)
    return !hasSubjectSwap
}

private fun performSubtleDoubleTapVibrate(context: Context, haptic: HapticFeedback) {
    val vibrated = runCatching {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vibrator != null && vibrator.hasVibrator()) {
            val effect = if (vibrator.hasAmplitudeControl()) {
                VibrationEffect.createOneShot(22L, 85)
            } else {
                // Simple ERM vibration motor phones need DEFAULT_AMPLITUDE and ~38ms to spin up cleanly
                VibrationEffect.createOneShot(38L, VibrationEffect.DEFAULT_AMPLITUDE)
            }
            vibrator.vibrate(effect)
            true
        } else {
            false
        }
    }.getOrDefault(false)

    if (!vibrated) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
}
