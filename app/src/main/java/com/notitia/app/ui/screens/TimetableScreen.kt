package com.notitia.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.notitia.app.data.local.MessageEntity
import com.notitia.app.data.local.TimetableSlotEntity
import com.notitia.app.domain.timetable.ElectiveOption
import com.notitia.app.domain.timetable.LiveScheduleProgress
import com.notitia.app.domain.timetable.ResolvedTimetableSlot
import com.notitia.app.domain.timetable.RoomExtractor
import com.notitia.app.domain.timetable.SubjectMatcher
import com.notitia.app.R
import com.notitia.app.ui.components.LocalPixelArtMode
import com.notitia.app.ui.components.MinimalTonalButton
import com.notitia.app.ui.components.NotitiaCard
import com.notitia.app.ui.components.PixelIcon
import com.notitia.app.ui.components.PixelProgressBar
import com.notitia.app.ui.components.SectionHeader
import com.notitia.app.ui.components.pixelPillContainerBackground
import com.notitia.app.ui.theme.NotitiaColors
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private val DayLabelWidth = 70.dp
private val PeriodUnitWidth = 96.dp
private val RowHeight = 82.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimetableScreen(
    viewModel: TimetableViewModel,
    modifier: Modifier = Modifier
) {
    val palette = NotitiaColors.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val horizontalScroll = rememberScrollState()
    val verticalScroll = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .verticalScroll(verticalScroll)
    ) {
        val subtitle = buildString {
            append(if (state.isWeekend) "Weekend — Next: Monday" else "Live schedule")
            state.selectedElective?.let { append(" · Elective: ${it.code}") }
        }
        SectionHeader(
            title = "${state.className} · ${state.defaultRoom}",
            subtitle = subtitle
        )

        if (state.isWeekend) {
            Surface(
                color = palette.primarySoft,
                shape = RoundedCornerShape(4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "Weekend — Next: Monday (${state.days.firstOrNull()?.date?.format(DateTimeFormatter.ofPattern("d MMM")) ?: ""})",
                    color = palette.primaryText,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        val hasTodayRow = state.days.any { it.isToday }
        val activeSingleDay = state.days.firstOrNull { it.isToday } ?: state.days.firstOrNull()
        val isWrappedMode = state.todayOnly && state.wrapTodayPeriods && activeSingleDay != null

        AnimatedContent(
            targetState = isWrappedMode,
            transitionSpec = {
                (expandVertically(animationSpec = tween(280)) + fadeIn(animationSpec = tween(240))) togetherWith
                    (shrinkVertically(animationSpec = tween(220)) + fadeOut(animationSpec = tween(180)))
            },
            label = "row_wrap_transition"
        ) { wrapped ->
            if (wrapped && activeSingleDay != null) {
                WrappedSingleDayTimetable(
                    dayRow = activeSingleDay,
                    periods = state.periods,
                    defaultRoom = state.defaultRoom,
                    selectedElective = state.selectedElective,
                    activeCancellations = state.activeCancellations,
                    activePeriodNumbers = state.liveProgress.activePeriodNumbers,
                    activeSlotId = state.liveProgress.activeSlotId,
                    onToggleTodayOnly = { viewModel.toggleTodayOnly() },
                    onToggleWrapPeriods = { viewModel.toggleWrapTodayPeriods() },
                    onSelectCell = { dayRow, resolved -> viewModel.selectCell(dayRow, resolved) }
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize(animationSpec = tween(durationMillis = 260))
                        .horizontalScroll(horizontalScroll)
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                // Rigid Period Header Row
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .border(1.dp, palette.gridBorder, RoundedCornerShape(2.dp))
                        .background(palette.surfaceSubtle)
                        .padding(vertical = 6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(DayLabelWidth)
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (state.todayOnly) palette.primarySoft else Color.Transparent)
                            .clickable { viewModel.toggleTodayOnly() }
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = "DAY",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = if (state.todayOnly) palette.primaryText else palette.textPrimary
                                )
                            )
                            Spacer(Modifier.width(2.dp))
                            if (LocalPixelArtMode.current) {
                                PixelIcon(
                                    resId = if (state.todayOnly) R.drawable.pixel_arrow_down else R.drawable.pixel_arrow_up,
                                    contentDescription = if (state.todayOnly) "Show all days" else "Show today only",
                                    tint = if (state.todayOnly) palette.primaryText else palette.textSecondary,
                                    modifier = Modifier.size(width = 12.dp, height = 6.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = if (state.todayOnly) {
                                        Icons.Rounded.KeyboardArrowDown
                                    } else {
                                        Icons.Rounded.KeyboardArrowUp
                                    },
                                    contentDescription = if (state.todayOnly) "Show all days" else "Show today only",
                                    tint = if (state.todayOnly) palette.primaryText else palette.textSecondary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                    state.periods.forEach { period ->
                        val isCurrentPeriod = period.period in state.liveProgress.activePeriodNumbers
                        val isP1Button = state.todayOnly && period.period == 1
                        val headerBg = when {
                            isP1Button -> palette.primarySoft
                            isCurrentPeriod -> palette.primarySoft
                            else -> Color.Transparent
                        }
                        val headerModifier = Modifier
                            .width(PeriodUnitWidth)
                            .clip(RoundedCornerShape(4.dp))
                            .background(headerBg)
                            .then(
                                if (isP1Button) {
                                    Modifier.clickable { viewModel.toggleWrapTodayPeriods() }
                                } else {
                                    Modifier
                                }
                            )
                            .padding(horizontal = 2.dp, vertical = 2.dp)
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = headerModifier
                        ) {
                            val titleText = when {
                                isP1Button && isCurrentPeriod -> if (LocalPixelArtMode.current) "P1 · NOW" else "P1 ↴ · NOW"
                                isP1Button -> if (LocalPixelArtMode.current) "P1 Wrap" else "P1 ↴ Wrap"
                                isCurrentPeriod -> "P${period.period} · NOW"
                                else -> "P${period.period}"
                            }
                            if (isP1Button && LocalPixelArtMode.current) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = titleText,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = palette.primaryText
                                        )
                                    )
                                    PixelIcon(
                                        resId = R.drawable.pixel_icon_wrap_down,
                                        contentDescription = "Wrap periods",
                                        tint = palette.primaryText,
                                        modifier = Modifier.size(10.dp)
                                    )
                                }
                            } else {
                                Text(
                                    text = titleText,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (isP1Button || isCurrentPeriod) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isP1Button || isCurrentPeriod) palette.primaryText else palette.textPrimary
                                    )
                                )
                            }
                            Text(
                                text = period.time,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))

                // Mon..Fri Rigid Rows with borders around each day + Red Holiday Overlay + Collapse to Today toggle
                state.days.forEachIndexed { index, dayRow ->
                    key(dayRow.date) {
                        val isRowVisible = !state.todayOnly || dayRow.isToday || (!hasTodayRow && index == 0)
                        AnimatedVisibility(
                            visible = isRowVisible,
                            enter = expandVertically(
                                animationSpec = tween(durationMillis = 260),
                                expandFrom = Alignment.Top
                            ) + fadeIn(animationSpec = tween(220)),
                            exit = shrinkVertically(
                                animationSpec = tween(durationMillis = 240),
                                shrinkTowards = Alignment.Top
                            ) + fadeOut(animationSpec = tween(180))
                        ) {
                            val dateIso = dayRow.date.toString()
                            val dayCancellations = state.activeCancellations.filter { it.dateIso == dateIso }
                            val rowBorder = when {
                                dayRow.holiday != null -> BorderStroke(2.dp, palette.holidayOverlay)
                                dayRow.isToday -> BorderStroke(2.dp, palette.primary)
                                else -> BorderStroke(1.5.dp, palette.gridBorder)
                            }

                            Surface(
                                shape = RoundedCornerShape(2.dp),
                                color = palette.surface,
                                shadowElevation = if (dayRow.isToday) 2.dp else 0.dp,
                                border = rowBorder,
                                modifier = Modifier.padding(vertical = 3.dp)
                            ) {
                                Box {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.height(RowHeight)
                                    ) {
                                        // Rigid Day Column
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.Center,
                                            modifier = Modifier
                                                .width(DayLabelWidth)
                                                .fillMaxHeight()
                                                .background(if (dayRow.isToday) palette.primarySoft else palette.surfaceSubtle)
                                                .padding(horizontal = 4.dp)
                                        ) {
                                            Text(
                                                text = dayRow.label,
                                                style = MaterialTheme.typography.titleSmall.copy(
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (dayRow.isToday) palette.primaryText else palette.textPrimary
                                                )
                                            )
                                            Text(
                                                text = dayRow.date.format(DateTimeFormatter.ofPattern("d MMM")),
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp)
                                            )
                                            if (dayRow.isToday) {
                                                Spacer(Modifier.height(4.dp))
                                                if (LocalPixelArtMode.current) {
                                                    Box(
                                                        modifier = Modifier.pixelPillContainerBackground(
                                                            fillColor = palette.primary,
                                                            borderless = true,
                                                            pixelScaleDp = 2.dp
                                                        )
                                                    ) {
                                                        Text(
                                                            text = "TODAY",
                                                            color = palette.onPrimary,
                                                            style = MaterialTheme.typography.labelSmall.copy(
                                                                color = palette.onPrimary,
                                                                fontSize = 7.sp
                                                            ),
                                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                } else {
                                                    Surface(
                                                        color = palette.primary,
                                                        shape = RoundedCornerShape(2.dp)
                                                    ) {
                                                        Text(
                                                            text = "TODAY",
                                                            color = palette.onPrimary,
                                                            style = MaterialTheme.typography.labelSmall.copy(
                                                                color = palette.onPrimary,
                                                                fontSize = 9.sp
                                                            ),
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        Box(
                                            modifier = Modifier
                                                .width(1.dp)
                                                .fillMaxHeight()
                                                .background(palette.gridBorder)
                                        )

                                        val resolvedList = dayRow.resolvedSlots.ifEmpty {
                                            dayRow.slots.map {
                                                ResolvedTimetableSlot(
                                                    slot = it,
                                                    isLab = SubjectMatcher.isSlotLab(it),
                                                    isTheory = SubjectMatcher.isRegularTheorySubject(it)
                                                )
                                            }
                                        }
                                        val slotByStart = resolvedList.associateBy { it.slot.startPeriod }
                                        var periodCursor = 1
                                        while (periodCursor <= 9) {
                                            val resolved = slotByStart[periodCursor]
                                            val slot = resolved?.slot
                                            if (resolved != null && slot != null) {
                                                val isElectiveSlot = slot.subjectCode == "FREE_ELECTIVE"
                                                val isSelfLearning = slot.subjectCode == "SELF_LEARNING"
                                                val isAdvisoryFree = slot.subjectCode == "ADVISORY" && !resolved.isReplaced
                                                val isTutorialFree = slot.subjectCode == "TUTORIAL" && !resolved.isReplaced
                                                val elective = state.selectedElective
                                                val isElectiveInactive = isElectiveSlot &&
                                                    !resolved.isReplaced &&
                                                    elective != null &&
                                                    !elective.hasSlot(dayRow.dayKey, slot.startPeriod)
                                                val isFadedFree = isElectiveInactive || isSelfLearning || isAdvisoryFree || isTutorialFree

                                                val matchingCancellations = if (slot.isBreak || isFadedFree || dayRow.holiday != null) {
                                                    emptyList()
                                                } else {
                                                    dayCancellations.filter { c ->
                                                        c.subjectCode == slot.subjectCode &&
                                                            (c.periodNumber == null || (c.periodNumber >= slot.startPeriod && c.periodNumber < slot.startPeriod + slot.span))
                                                    }
                                                }
                                                val isCancelled = matchingCancellations.isNotEmpty()
                                                val isCurrentHour = dayRow.isToday &&
                                                    dayRow.holiday == null &&
                                                    state.liveProgress.activeSlotId == slot.id

                                                TimetableCell(
                                                    slot = slot,
                                                    defaultRoom = state.defaultRoom,
                                                    isLab = resolved.isLab,
                                                    isTheory = resolved.isTheory,
                                                    isReplaced = resolved.isReplaced,
                                                    isMovedOverride = resolved.isMovedOverride,
                                                    isRelocated = resolved.isRelocated,
                                                    replacedNonFreeSlot = resolved.replacedNonFreeSlot,
                                                    selectedElective = if (isElectiveSlot) elective else null,
                                                    isFadedFree = isFadedFree,
                                                    isSelfLearning = isSelfLearning,
                                                    isAdvisoryFree = isAdvisoryFree,
                                                    isTutorialFree = isTutorialFree,
                                                    isCancelled = isCancelled,
                                                    isCurrentHour = isCurrentHour,
                                                    onClick = { viewModel.selectCell(dayRow, resolved) }
                                                )
                                                periodCursor += slot.span.coerceAtLeast(1)
                                            } else {
                                                Box(
                                                    modifier = Modifier
                                                        .width(PeriodUnitWidth)
                                                        .fillMaxHeight()
                                                        .border(0.5.dp, palette.gridBorder)
                                                )
                                                periodCursor += 1
                                            }
                                        }
                                    }

                                    // Full-row Red Holiday Overlay
                                    val holiday = dayRow.holiday
                                    if (holiday != null) {
                                        Box(
                                            modifier = Modifier
                                                .matchParentSize()
                                                .background(palette.holidayOverlay.copy(alpha = 0.78f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Surface(
                                                color = Color(0xFF000507).copy(alpha = 0.72f),
                                                shape = RoundedCornerShape(4.dp)
                                            ) {
                                                Text(
                                                    text = "HOLIDAY · ${holiday.title.uppercase()}",
                                                    style = MaterialTheme.typography.titleSmall.copy(
                                                        color = Color.White,
                                                        fontWeight = FontWeight.Bold
                                                    ),
                                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            }
        }

        // Live Hour Progress Card below Timetable
        LiveHourProgressCard(
            progress = state.liveProgress,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
        )

        Spacer(Modifier.navigationBarsPadding().height(112.dp))
    }

    val selectedSlot = state.selectedSlot
    val selectedResolved = state.selectedResolvedSlot
    val selectedDay = state.selectedDayRow
    if (selectedSlot != null && selectedDay != null) {
        val dateIso = selectedDay.date.toString()
        val matchingCancellations = state.activeCancellations.filter { c ->
            c.dateIso == dateIso &&
                c.subjectCode == selectedSlot.subjectCode &&
                (c.periodNumber == null || (c.periodNumber >= selectedSlot.startPeriod && c.periodNumber < selectedSlot.startPeriod + selectedSlot.span))
        }
        val cancelMessages = matchingCancellations
            .mapNotNull { it.sourceMessageId }
            .distinct()
            .mapNotNull { state.messagesById[it] }
        val replacementMsg = selectedResolved?.replacementMessageId?.let { state.messagesById[it] }

        TimetableCellDetailSheet(
            dayRow = selectedDay,
            slot = selectedSlot,
            resolvedSlot = selectedResolved,
            defaultRoom = state.defaultRoom,
            selectedElective = if (selectedSlot.subjectCode == "FREE_ELECTIVE") state.selectedElective else null,
            periodTimes = state.periods.associate { it.period to it.time },
            isCancelled = matchingCancellations.isNotEmpty(),
            linkedMessages = cancelMessages,
            replacementMessage = replacementMsg,
            onDismiss = { viewModel.dismissSheet() },
            onToggleCancel = { viewModel.toggleCancellation(selectedDay, selectedSlot) },
            onRevertReplacement = selectedResolved?.takeIf { it.isReplaced }?.let { r ->
                { viewModel.revertReplacement(selectedDay, r) }
            }
        )
    }
}

@Composable
private fun WrappedSingleDayTimetable(
    dayRow: TimetableDayRow,
    periods: List<com.notitia.app.data.timetable.TimetablePeriodJson>,
    defaultRoom: String,
    selectedElective: ElectiveOption?,
    activeCancellations: List<com.notitia.app.data.local.ClassCancellationEntity>,
    activePeriodNumbers: Set<Int>,
    activeSlotId: Long?,
    onToggleTodayOnly: () -> Unit,
    onToggleWrapPeriods: () -> Unit,
    onSelectCell: (TimetableDayRow, ResolvedTimetableSlot) -> Unit
) {
    val palette = NotitiaColors.current
    val dayColWidth = 60.dp
    val dateIso = dayRow.date.toString()
    val dayCancellations = activeCancellations.filter { it.dateIso == dateIso }
    val resolvedList = dayRow.resolvedSlots.ifEmpty {
        dayRow.slots.map {
            ResolvedTimetableSlot(
                slot = it,
                isLab = SubjectMatcher.isSlotLab(it),
                isTheory = SubjectMatcher.isRegularTheorySubject(it)
            )
        }
    }
    val periodByNum = periods.associateBy { it.period }
    val chunks = listOf(1..3, 4..6, 7..9)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        val unitWidth = ((maxWidth - dayColWidth - 2.dp) / 3f).coerceAtLeast(72.dp)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            chunks.forEachIndexed { chunkIdx, range ->
                val chunkPeriods = range.toList()
                val chunkEnd = chunkPeriods.last()
                Column {
                    // Header row for this wrapped slice
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, palette.gridBorder, RoundedCornerShape(2.dp))
                            .background(palette.surfaceSubtle)
                            .padding(vertical = 5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(dayColWidth)
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (chunkIdx == 0) palette.primarySoft else Color.Transparent)
                                .then(if (chunkIdx == 0) Modifier.clickable { onToggleTodayOnly() } else Modifier)
                                .padding(horizontal = 4.dp, vertical = 3.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (chunkIdx == 0) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = "DAY",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = palette.primaryText
                                        )
                                    )
                                    if (LocalPixelArtMode.current) {
                                        PixelIcon(
                                            resId = R.drawable.pixel_arrow_down,
                                            contentDescription = "Show all days",
                                            tint = palette.primaryText,
                                            modifier = Modifier.size(width = 12.dp, height = 6.dp)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.KeyboardArrowDown,
                                            contentDescription = "Show all days",
                                            tint = palette.primaryText,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    text = "P${range.first}–P${range.last}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textSecondary
                                    )
                                )
                            }
                        }

                        chunkPeriods.forEach { pNum ->
                            val periodInfo = periodByNum[pNum]
                            val isCurrentPeriod = pNum in activePeriodNumbers
                            val isP1Button = pNum == 1
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .width(unitWidth)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (isP1Button || isCurrentPeriod) palette.primarySoft else Color.Transparent)
                                    .then(if (isP1Button) Modifier.clickable { onToggleWrapPeriods() } else Modifier)
                                    .padding(horizontal = 2.dp, vertical = 2.dp)
                            ) {
                                val wrappedTitle = when {
                                    isP1Button && isCurrentPeriod -> if (LocalPixelArtMode.current) "P1 · NOW" else "P1 ↥ · NOW"
                                    isP1Button -> if (LocalPixelArtMode.current) "P1 Row" else "P1 ↥ Row"
                                    isCurrentPeriod -> "P$pNum · NOW"
                                    else -> "P$pNum"
                                }
                                if (isP1Button && LocalPixelArtMode.current) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = wrappedTitle,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = FontWeight.Bold,
                                                color = palette.primaryText
                                            )
                                        )
                                        PixelIcon(
                                            resId = R.drawable.pixel_icon_wrap_up,
                                            contentDescription = "Unwrap periods",
                                            tint = palette.primaryText,
                                            modifier = Modifier.size(10.dp)
                                        )
                                    }
                                } else {
                                    Text(
                                        text = wrappedTitle,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = if (isP1Button || isCurrentPeriod) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isP1Button || isCurrentPeriod) palette.primaryText else palette.textPrimary
                                        )
                                    )
                                }
                                if (periodInfo != null) {
                                    Text(
                                        text = periodInfo.time,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp)
                                    )
                                }
                            }
                        }
                    }

                    // Body row for this wrapped slice
                    val rowBorder = when {
                        dayRow.holiday != null -> BorderStroke(2.dp, palette.holidayOverlay)
                        dayRow.isToday -> BorderStroke(2.dp, palette.primary)
                        else -> BorderStroke(1.5.dp, palette.gridBorder)
                    }
                    Surface(
                        shape = RoundedCornerShape(2.dp),
                        color = palette.surface,
                        border = rowBorder,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp)
                    ) {
                        Box {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.height(RowHeight)
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                    modifier = Modifier
                                        .width(dayColWidth)
                                        .fillMaxHeight()
                                        .background(if (dayRow.isToday) palette.primarySoft else palette.surfaceSubtle)
                                        .padding(horizontal = 2.dp)
                                ) {
                                    Text(
                                        text = dayRow.label,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = if (dayRow.isToday) palette.primaryText else palette.textPrimary
                                        ),
                                        textAlign = TextAlign.Center
                                    )
                                    if (chunkIdx == 0) {
                                        Text(
                                            text = dayRow.date.format(DateTimeFormatter.ofPattern("d MMM")),
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp)
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .width(1.dp)
                                        .fillMaxHeight()
                                        .background(palette.gridBorder)
                                )

                                var cursor = range.first
                                while (cursor <= chunkEnd) {
                                    val resolved = resolvedList.firstOrNull { r ->
                                        val s = r.slot
                                        cursor >= s.startPeriod && cursor < (s.startPeriod + s.span)
                                    }
                                    val slot = resolved?.slot
                                    if (resolved != null && slot != null) {
                                        val slotEnd = (slot.startPeriod + slot.span - 1).coerceAtMost(9)
                                        val visibleSpan = (minOf(slotEnd, chunkEnd) - cursor + 1).coerceAtLeast(1)
                                        val isElectiveSlot = slot.subjectCode == "FREE_ELECTIVE"
                                        val isSelfLearning = slot.subjectCode == "SELF_LEARNING"
                                        val isAdvisoryFree = slot.subjectCode == "ADVISORY" && !resolved.isReplaced
                                        val isTutorialFree = slot.subjectCode == "TUTORIAL" && !resolved.isReplaced
                                        val isElectiveInactive = isElectiveSlot &&
                                            !resolved.isReplaced &&
                                            selectedElective != null &&
                                            !selectedElective.hasSlot(dayRow.dayKey, slot.startPeriod)
                                        val isFadedFree = isElectiveInactive || isSelfLearning || isAdvisoryFree || isTutorialFree

                                        val matchingCancellations = if (slot.isBreak || isFadedFree || dayRow.holiday != null) {
                                            emptyList()
                                        } else {
                                            dayCancellations.filter { c ->
                                                c.subjectCode == slot.subjectCode &&
                                                    (c.periodNumber == null || (c.periodNumber >= slot.startPeriod && c.periodNumber < slot.startPeriod + slot.span))
                                            }
                                        }
                                        val isCancelled = matchingCancellations.isNotEmpty()
                                        val isCurrentHour = dayRow.isToday &&
                                            dayRow.holiday == null &&
                                            activeSlotId == slot.id

                                        TimetableCell(
                                            slot = slot,
                                            defaultRoom = defaultRoom,
                                            isLab = resolved.isLab,
                                            isTheory = resolved.isTheory,
                                            isReplaced = resolved.isReplaced,
                                            isMovedOverride = resolved.isMovedOverride,
                                            isRelocated = resolved.isRelocated,
                                            replacedNonFreeSlot = resolved.replacedNonFreeSlot,
                                            selectedElective = if (isElectiveSlot) selectedElective else null,
                                            isFadedFree = isFadedFree,
                                            isSelfLearning = isSelfLearning,
                                            isAdvisoryFree = isAdvisoryFree,
                                            isTutorialFree = isTutorialFree,
                                            isCancelled = isCancelled,
                                            isCurrentHour = isCurrentHour,
                                            unitWidth = unitWidth,
                                            overrideSpan = visibleSpan,
                                            onClick = { onSelectCell(dayRow, resolved) }
                                        )
                                        cursor += visibleSpan
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .width(unitWidth)
                                                .fillMaxHeight()
                                                .border(0.5.dp, palette.gridBorder)
                                        )
                                        cursor += 1
                                    }
                                }
                            }

                            val holiday = dayRow.holiday
                            if (holiday != null) {
                                Box(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .background(palette.holidayOverlay.copy(alpha = 0.78f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Surface(
                                        color = Color(0xFF000507).copy(alpha = 0.72f),
                                        shape = RoundedCornerShape(4.dp)
                                    ) {
                                        Text(
                                            text = "HOLIDAY · ${holiday.title.uppercase()}",
                                            style = MaterialTheme.typography.titleSmall.copy(
                                                color = Color.White,
                                                fontWeight = FontWeight.Bold
                                            ),
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveHourProgressCard(
    progress: LiveScheduleProgress,
    modifier: Modifier = Modifier
) {
    val palette = NotitiaColors.current
    val animatedFraction by animateFloatAsState(
        targetValue = progress.progressFraction.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 500),
        label = "liveScheduleProgress"
    )
    NotitiaCard(
        color = palette.surface,
        cornerRadius = 14.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = progress.headline.ifEmpty { "Live Schedule" },
                    style = MaterialTheme.typography.titleSmall.copy(
                        color = when {
                            progress.isHoliday -> palette.danger
                            progress.isHallEvent -> palette.primaryText
                            else -> palette.textPrimary
                        }
                    ),
                    modifier = Modifier.weight(1f)
                )
                if (progress.minutesRemaining > 0 && !progress.isHoliday) {
                    Text(
                        text = "${progress.minutesRemaining}m left · ${(animatedFraction * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall.copy(color = palette.primaryText)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            val barColor = when {
                progress.isHoliday -> palette.danger
                progress.isShortBreak -> palette.textSecondary
                else -> palette.primary
            }
            if (LocalPixelArtMode.current) {
                PixelProgressBar(
                    fraction = animatedFraction,
                    trackColor = palette.surfaceSubtle,
                    fillColor = barColor,
                    height = 8.dp
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(palette.surfaceSubtle),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(animatedFraction)
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(barColor)
                    )
                }
            }

            if (progress.nextHourLabel.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = progress.nextHourLabel,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            if (!progress.roomGuidanceText.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                val guidanceContainerMod = if (LocalPixelArtMode.current) {
                    Modifier
                        .fillMaxWidth()
                        .pixelPillContainerBackground(
                            fillColor = palette.primarySoft,
                            borderless = true,
                            pixelScaleDp = 2.dp
                        )
                } else {
                    Modifier.fillMaxWidth()
                }
                Surface(
                    color = if (LocalPixelArtMode.current) Color.Transparent else palette.primarySoft,
                    shape = RoundedCornerShape(if (LocalPixelArtMode.current) 0.dp else 10.dp),
                    modifier = guidanceContainerMod
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        if (LocalPixelArtMode.current) {
                            PixelIcon(
                                resId = R.drawable.pixel_icon_location,
                                contentDescription = "Classroom",
                                tint = palette.primaryText,
                                modifier = Modifier.size(20.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Place,
                                contentDescription = "Classroom",
                                tint = palette.primaryText,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = progress.roomGuidanceText,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    color = palette.primaryText,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                            if (!progress.roomGuidanceLabel.isNullOrBlank()) {
                                Text(
                                    text = progress.roomGuidanceLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = palette.textSecondary
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimetableCell(
    slot: TimetableSlotEntity,
    defaultRoom: String,
    isLab: Boolean,
    isTheory: Boolean,
    isReplaced: Boolean,
    isMovedOverride: Boolean,
    isRelocated: Boolean = false,
    replacedNonFreeSlot: Boolean = false,
    selectedElective: ElectiveOption?,
    isFadedFree: Boolean,
    isSelfLearning: Boolean,
    isAdvisoryFree: Boolean,
    isTutorialFree: Boolean = false,
    isCancelled: Boolean,
    isCurrentHour: Boolean,
    unitWidth: Dp = PeriodUnitWidth,
    overrideSpan: Int? = null,
    onClick: () -> Unit
) {
    val palette = NotitiaColors.current
    val cellWidth = unitWidth * (overrideSpan ?: slot.span).coerceAtLeast(1)

    val codeOnly = slot.title.trim().equals(slot.subjectCode.trim(), ignoreCase = true)
    val resolvedName = SubjectMatcher.shortSubjectNames[slot.subjectCode]

    val displayTitle = when {
        isSelfLearning || isAdvisoryFree || isTutorialFree -> "Free"
        slot.subjectCode == "FREE_ELECTIVE" && selectedElective != null && !isFadedFree ->
            selectedElective.shortTitle
        slot.subjectCode == "FREE_ELECTIVE" && selectedElective != null && isFadedFree ->
            "No ${selectedElective.code}"
        codeOnly && resolvedName != null -> resolvedName
        else -> slot.title
    }
    val effectiveRoom = when {
        slot.room.isNotBlank() -> slot.room
        isTheory && !isFadedFree && !slot.isBreak -> defaultRoom
        else -> ""
    }
    val displayRoom = when {
        isSelfLearning -> "Self Learning"
        isAdvisoryFree -> "Advisory"
        isTutorialFree -> "Tutorial"
        slot.subjectCode == "FREE_ELECTIVE" && selectedElective != null && !isFadedFree ->
            "${selectedElective.code} · ${slot.room.ifBlank { selectedElective.room }}"
        slot.subjectCode == "FREE_ELECTIVE" && selectedElective != null && isFadedFree ->
            "Free"
        codeOnly && resolvedName != null ->
            if (effectiveRoom.isNotBlank()) "${slot.subjectCode} · $effectiveRoom" else slot.subjectCode
        else -> effectiveRoom.ifBlank { slot.subjectCode }
    }

    val baseColor = when {
        isFadedFree -> palette.surfaceSubtle
        isCancelled -> palette.cancelledCellBg
        slot.isBreak -> palette.surfaceSubtle
        else -> parseHexColor(slot.colorHex, palette.surfaceSubtle)
    }
    val textColor = when {
        isFadedFree -> palette.textSecondary
        isCancelled -> palette.cancelledCellText
        slot.isBreak -> palette.textSecondary
        baseColor.luminance() < 0.45f -> Color.White
        else -> Color(0xFF16161D)
    }

    val borderStroke = if (isCurrentHour) {
        BorderStroke(2.5.dp, palette.primary)
    } else {
        BorderStroke(0.5.dp, palette.gridBorder)
    }

    Box(
        modifier = Modifier
            .width(cellWidth)
            .fillMaxHeight()
            .border(borderStroke)
            .background(baseColor)
            .alpha(if (isFadedFree) 0.30f else 1f)
            .clickable(enabled = !slot.isBreak && !isFadedFree, onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 7.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = if (slot.isBreak) Alignment.CenterHorizontally else Alignment.Start
        ) {
            if (slot.isBreak) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = slot.title,
                        style = MaterialTheme.typography.labelSmall.copy(color = textColor),
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text = displayTitle,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = textColor,
                            textDecoration = if (isCancelled) TextDecoration.LineThrough else TextDecoration.None
                        ),
                        modifier = Modifier.weight(1f)
                    )

                    if (isCancelled) {
                        Spacer(Modifier.width(3.dp))
                        Surface(
                            color = palette.danger,
                            shape = RoundedCornerShape(2.dp)
                        ) {
                            Text(
                                text = "CANCELLED",
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = Color.White,
                                    fontSize = 7.sp
                                ),
                                modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp)
                            )
                        }
                    } else if (isCurrentHour) {
                        Spacer(Modifier.width(3.dp))
                        Surface(
                            color = palette.primary,
                            shape = RoundedCornerShape(2.dp)
                        ) {
                            Text(
                                text = "NOW",
                                color = palette.onPrimary,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = palette.onPrimary,
                                    fontSize = 7.sp
                                ),
                                modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp)
                            )
                        }
                    } else if (isReplaced) {
                        val badgeLabel = when {
                            isMovedOverride -> "MOVED"
                            isRelocated -> "RELOCATED"
                            replacedNonFreeSlot -> "REPLACED"
                            else -> "ADDED"
                        }
                        val badgeColor = when {
                            isMovedOverride -> palette.primary
                            isRelocated -> Color(0xFF0F766E)
                            replacedNonFreeSlot -> Color(0xFF0E7490)
                            else -> palette.success
                        }
                        Spacer(Modifier.width(3.dp))
                        Surface(
                            color = badgeColor.copy(alpha = 0.90f),
                            shape = RoundedCornerShape(2.dp)
                        ) {
                            Text(
                                text = badgeLabel,
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = Color.White,
                                    fontSize = 7.sp
                                ),
                                modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = displayRoom,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = textColor.copy(alpha = 0.8f),
                            fontSize = 10.sp
                        ),
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (!isFadedFree && (isLab || isTheory)) {
                        Spacer(Modifier.width(4.dp))
                        Surface(
                            color = textColor.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(2.dp)
                        ) {
                            Text(
                                text = if (isLab) "LAB" else "THEORY",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = textColor.copy(alpha = 0.9f),
                                    fontSize = 7.5.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimetableCellDetailSheet(
    dayRow: TimetableDayRow,
    slot: TimetableSlotEntity,
    resolvedSlot: ResolvedTimetableSlot?,
    defaultRoom: String,
    selectedElective: ElectiveOption?,
    periodTimes: Map<Int, String>,
    isCancelled: Boolean,
    linkedMessages: List<MessageEntity>,
    replacementMessage: MessageEntity?,
    onDismiss: () -> Unit,
    onToggleCancel: () -> Unit,
    onRevertReplacement: (() -> Unit)? = null
) {
    val palette = NotitiaColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            val startStr = periodTimes[slot.startPeriod] ?: "P${slot.startPeriod}"
            val endPeriod = slot.startPeriod + slot.span - 1
            val periodLabel = if (slot.span > 1) {
                "Periods ${slot.startPeriod}–$endPeriod"
            } else {
                "Period ${slot.startPeriod} ($startStr)"
            }

            Text(
                text = "${dayRow.label} · ${dayRow.date.format(DateTimeFormatter.ofPattern("EEE, d MMM"))} · $periodLabel",
                style = MaterialTheme.typography.labelMedium
            )
            Spacer(Modifier.height(6.dp))

            val resolvedTitle = selectedElective?.title
                ?: if (slot.title.trim().equals(slot.subjectCode.trim(), ignoreCase = true)) {
                    SubjectMatcher.subjectDisplayNames[slot.subjectCode] ?: slot.title
                } else {
                    slot.title
                }
            val resolvedCode = selectedElective?.code ?: slot.subjectCode
            val resolvedRoom = when {
                slot.room.isNotBlank() -> slot.room
                selectedElective != null -> selectedElective.room
                resolvedSlot?.isTheory == true -> defaultRoom
                else -> ""
            }
            val floorGuidance = RoomExtractor.formatGuidanceText(resolvedRoom)

            Text(
                text = resolvedTitle,
                style = MaterialTheme.typography.headlineSmall.copy(
                    textDecoration = if (isCancelled) TextDecoration.LineThrough else TextDecoration.None
                )
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = buildString {
                    append("Code: $resolvedCode")
                    if (resolvedRoom.isNotBlank()) append(" · Room: $resolvedRoom")
                    selectedElective?.let { append(" · ${it.faculty}") }
                },
                style = MaterialTheme.typography.bodyMedium.copy(color = palette.textSecondary)
            )
            if (floorGuidance != null && !isCancelled) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = floorGuidance,
                    style = MaterialTheme.typography.labelMedium.copy(color = palette.primaryText)
                )
            }

            if (replacementMessage != null) {
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "Live Replacement Notice",
                    style = MaterialTheme.typography.labelMedium.copy(color = palette.primaryText)
                )
                Spacer(Modifier.height(6.dp))
                Surface(
                    color = palette.primarySoft,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "${replacementMessage.groupName} · ${replacementMessage.sender}",
                            style = MaterialTheme.typography.labelSmall.copy(color = palette.primaryText)
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = replacementMessage.text,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            if (linkedMessages.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "Linked Cancellation Notice",
                    style = MaterialTheme.typography.labelMedium.copy(color = palette.danger)
                )
                Spacer(Modifier.height(6.dp))
                linkedMessages.forEach { msg ->
                    Surface(
                        color = palette.dangerSoft,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = "${msg.groupName} · ${msg.sender}",
                                style = MaterialTheme.typography.labelSmall.copy(color = palette.danger)
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = msg.text,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }

            if (onRevertReplacement != null) {
                Spacer(Modifier.height(14.dp))
                MinimalTonalButton(
                    text = "Revert Class Replacement",
                    onClick = onRevertReplacement,
                    containerColor = palette.primarySoft,
                    contentColor = palette.primaryText,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.height(10.dp))
            MinimalTonalButton(
                text = if (isCancelled) "Restore Class" else "Mark Cancelled",
                onClick = onToggleCancel,
                containerColor = if (isCancelled) palette.primarySoft else palette.dangerSoft,
                contentColor = if (isCancelled) palette.primaryText else palette.danger,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "To modify timetable hours or switch electives, open Settings.",
                style = MaterialTheme.typography.labelSmall
            )
            Spacer(Modifier.height(22.dp))
        }
    }
}

fun parseHexColor(hex: String, fallback: Color): Color {
    return runCatching {
        Color(android.graphics.Color.parseColor(hex))
    }.getOrDefault(fallback)
}
