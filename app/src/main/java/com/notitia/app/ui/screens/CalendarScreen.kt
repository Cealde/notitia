package com.notitia.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.notitia.app.data.local.BringReminderEntity
import com.notitia.app.data.local.MessageCategory
import com.notitia.app.data.local.TodoItemEntity
import com.notitia.app.domain.timetable.AcademicCalendar
import com.notitia.app.R
import com.notitia.app.ui.components.LocalPixelArtMode
import com.notitia.app.ui.components.MinimalEmptyState
import com.notitia.app.ui.components.NotitiaCard
import com.notitia.app.ui.components.NotitiaPill
import com.notitia.app.ui.components.PixelCircleBox
import com.notitia.app.ui.components.PixelIcon
import com.notitia.app.ui.components.pixelPillContainerBackground
import com.notitia.app.ui.components.SectionHeader
import com.notitia.app.ui.components.horizontalSwipeNavigation
import com.notitia.app.ui.theme.NotitiaColors
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

@Composable
fun CalendarScreen(
    viewModel: CalendarViewModel,
    modifier: Modifier = Modifier
) {
    val palette = NotitiaColors.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var editingTodo by remember { mutableStateOf<TodoItemEntity?>(null) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .horizontalSwipeNavigation(
                state.currentMonth,
                onSwipeLeft = { viewModel.nextMonth() },
                onSwipeRight = { viewModel.previousMonth() }
            ),
        contentPadding = PaddingValues(bottom = 112.dp)
    ) {
        item {
            SectionHeader(
                title = "Deadline Calendar",
                subtitle = "Assignments, Tests, Holidays & Necessities· Keep track of these"
            )
        }

        item {
            NotitiaCard(
                color = palette.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { viewModel.previousMonth() }) {
                            if (LocalPixelArtMode.current) {
                                PixelIcon(
                                    resId = R.drawable.pixel_arrow_left,
                                    contentDescription = "Previous month",
                                    tint = palette.textPrimary,
                                    modifier = Modifier.size(width = 8.dp, height = 14.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.ChevronLeft,
                                    contentDescription = "Previous month",
                                    tint = palette.textPrimary
                                )
                            }
                        }
                        Text(
                            text = state.currentMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy")),
                            style = MaterialTheme.typography.titleMedium
                        )
                        IconButton(onClick = { viewModel.nextMonth() }) {
                            if (LocalPixelArtMode.current) {
                                PixelIcon(
                                    resId = R.drawable.pixel_arrow_right,
                                    contentDescription = "Next month",
                                    tint = palette.textPrimary,
                                    modifier = Modifier.size(width = 8.dp, height = 14.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.ChevronRight,
                                    contentDescription = "Next month",
                                    tint = palette.textPrimary
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    Row(modifier = Modifier.fillMaxWidth()) {
                        listOf("M", "T", "W", "T", "F", "S", "S").forEach { day ->
                            Text(
                                text = day,
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    AnimatedContent(
                        targetState = state.currentMonth,
                        transitionSpec = {
                            val dir = if (targetState.isAfter(initialState)) 1 else -1
                            slideInHorizontally(animationSpec = tween(220)) { dir * it } togetherWith
                                slideOutHorizontally(animationSpec = tween(200)) { -dir * it }
                        },
                        label = "calendar_month_slide"
                    ) { month ->
                        MonthGrid(
                            month = month,
                            selectedDate = state.selectedDate,
                            overriddenDates = state.overriddenDates,
                            addedHolidays = state.addedHolidays,
                            deadlinesByDate = state.deadlinesByDate,
                            necessitiesByDate = state.necessitiesByDate,
                            onSelectDate = { viewModel.selectDate(it) }
                        )
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Due on ${state.selectedDate.format(DateTimeFormatter.ofPattern("EEE, d MMM"))}",
                    style = MaterialTheme.typography.titleSmall
                )
                state.selectedDateHoliday?.let { holiday ->
                    NotitiaPill(
                        color = palette.dangerSoft,
                        cornerRadius = 6.dp
                    ) {
                        Text(
                            text = holiday.title,
                            style = MaterialTheme.typography.labelSmall.copy(color = palette.danger),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        // 3 split day sections: Assignments, Tests, Necessities
        item {
            CalendarDaySectionHeader(
                title = "Assignments",
                count = state.selectedDateAssignments.size
            )
        }
        if (state.selectedDateAssignments.isEmpty()) {
            item { CalendarSectionEmptyRow("No assignments due on this date.") }
        } else {
            items(state.selectedDateAssignments, key = { "sel_a_${it.id}" }) { todo ->
                Box(
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .animateItem(fadeInSpec = null, fadeOutSpec = null, placementSpec = tween(340))
                ) {
                    TodoItemCard(
                        item = todo,
                        reminderLeadHours = state.reminderLeadHours,
                        selectedElective = state.selectedElective,
                        onToggleDone = { viewModel.toggleDone(todo) },
                        onEditClick = { editingTodo = todo }
                    )
                }
            }
        }

        item {
            Spacer(Modifier.height(10.dp))
            CalendarDaySectionHeader(
                title = "Tests",
                count = state.selectedDateTests.size
            )
        }
        if (state.selectedDateTests.isEmpty()) {
            item { CalendarSectionEmptyRow("No quizzes, vivas, interims, or exams on this date.") }
        } else {
            items(state.selectedDateTests, key = { "sel_t_${it.id}" }) { todo ->
                Box(
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .animateItem(fadeInSpec = null, fadeOutSpec = null, placementSpec = tween(340))
                ) {
                    TodoItemCard(
                        item = todo,
                        reminderLeadHours = state.reminderLeadHours,
                        selectedElective = state.selectedElective,
                        onToggleDone = { viewModel.toggleDone(todo) },
                        onEditClick = { editingTodo = todo }
                    )
                }
            }
        }

        item {
            Spacer(Modifier.height(10.dp))
            CalendarDaySectionHeader(
                title = "Necessities",
                count = state.selectedDateNecessities.size
            )
        }
        if (state.selectedDateNecessities.isEmpty()) {
            item { CalendarSectionEmptyRow("No laptops, manuals, records, or items to bring on this date.") }
        } else {
            items(state.selectedDateNecessities, key = { "sel_n_${it.id}" }) { necessity ->
                CalendarNecessityCard(
                    item = necessity,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
        }

        item {
            Spacer(Modifier.height(18.dp))
            Text(
                text = "All Upcoming Deadlines",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            Spacer(Modifier.height(8.dp))
        }

        if (state.upcomingDeadlines.isEmpty()) {
            item {
                MinimalEmptyState(
                    icon = Icons.Outlined.Event,
                    title = "Your calendar is clear",
                    subtitle = "Any assignment deadlines mentioned in your groups will appear here.",
                    pixelIconRes = R.drawable.pixel_icon_calendar_clear
                )
            }
        } else {
            items(state.upcomingDeadlines, key = { "up_${it.id}" }) { todo ->
                Box(
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .animateItem(fadeInSpec = null, fadeOutSpec = null, placementSpec = tween(340))
                ) {
                    TodoItemCard(
                        item = todo,
                        reminderLeadHours = state.reminderLeadHours,
                        selectedElective = state.selectedElective,
                        onToggleDone = { viewModel.toggleDone(todo) },
                        onEditClick = { editingTodo = todo }
                    )
                }
            }
        }

        item {
            Spacer(Modifier.navigationBarsPadding())
        }
    }

    val editTarget = editingTodo
    if (editTarget != null) {
        EditTodoDialog(
            todo = editTarget,
            defaultLeadHours = state.reminderLeadHours,
            selectedElective = state.selectedElective,
            onDismiss = { editingTodo = null },
            onSave = { title, group, dueMillis, dueText, customHours, notes ->
                viewModel.updateTodoDetails(editTarget, title, group, dueMillis, dueText, customHours, notes)
                editingTodo = null
            },
            onDelete = {
                viewModel.deleteTodo(editTarget)
                editingTodo = null
            }
        )
    }
}

@Composable
private fun CalendarDaySectionHeader(
    title: String,
    count: Int
) {
    val palette = NotitiaColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge.copy(
                color = palette.primaryText,
                fontWeight = FontWeight.Bold
            )
        )
        NotitiaPill(
            color = palette.surfaceSubtle,
            cornerRadius = 8.dp
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall.copy(color = palette.textSecondary),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun CalendarSectionEmptyRow(message: String) {
    val palette = NotitiaColors.current
    NotitiaCard(
        color = palette.surface,
        cornerRadius = 12.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp)
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall.copy(color = palette.textSecondary),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
        )
    }
}

@Composable
private fun CalendarNecessityCard(
    item: BringReminderEntity,
    modifier: Modifier = Modifier
) {
    val palette = NotitiaColors.current
    NotitiaCard(
        color = palette.surface,
        cornerRadius = 12.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (LocalPixelArtMode.current) {
                Box(
                    modifier = Modifier
                        .size(width = 40.dp, height = 32.dp)
                        .pixelPillContainerBackground(
                            fillColor = palette.successSoft,
                            borderless = true,
                            pixelScaleDp = 2.dp
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    PixelIcon(
                        resId = R.drawable.pixel_icon_tasks,
                        contentDescription = "Necessity",
                        tint = palette.success,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Bring ${item.itemText}",
                    style = MaterialTheme.typography.titleSmall.copy(color = palette.textPrimary)
                )
                if (!item.subjectName.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = item.subjectName,
                        style = MaterialTheme.typography.bodySmall.copy(color = palette.textSecondary)
                    )
                }
            }
            NotitiaPill(
                color = palette.primarySoft,
                cornerRadius = 8.dp
            ) {
                Text(
                    text = "Necessity",
                    style = MaterialTheme.typography.labelSmall.copy(color = palette.primaryText),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun MonthGrid(
    month: YearMonth,
    selectedDate: LocalDate,
    overriddenDates: Set<String>,
    addedHolidays: Map<String, String>,
    deadlinesByDate: Map<LocalDate, List<TodoItemEntity>>,
    necessitiesByDate: Map<LocalDate, List<BringReminderEntity>>,
    onSelectDate: (LocalDate) -> Unit
) {
    val palette = NotitiaColors.current
    val firstOfMonth = month.atDay(1)
    val leadingBlanks = firstOfMonth.dayOfWeek.value - 1
    val daysInMonth = month.lengthOfMonth()
    val totalCells = leadingBlanks + daysInMonth
    val rows = (totalCells + 6) / 7
    val today = LocalDate.now()

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (row in 0 until rows) {
            Row(modifier = Modifier.fillMaxWidth()) {
                for (col in 0 until 7) {
                    val cellIndex = row * 7 + col
                    val dayNum = cellIndex - leadingBlanks + 1
                    if (dayNum < 1 || dayNum > daysInMonth) {
                        Spacer(
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1f)
                        )
                    } else {
                        val date = month.atDay(dayNum)
                        val isSelected = date == selectedDate
                        val isToday = date == today
                        val isHoliday = AcademicCalendar.isHoliday(date, overriddenDates, addedHolidays)
                        val items = deadlinesByDate[date].orEmpty()
                        val necessities = necessitiesByDate[date].orEmpty()
                        val hasTestOrInterim = items.any { CalendarViewModel.isTestOrAssessmentTodo(it) }
                        val assignmentItems = items.filterNot { CalendarViewModel.isTestOrAssessmentTodo(it) }
                        val hasPendingAssignment = assignmentItems.any { !it.isDone }
                        val hasAllAssignmentsDone = assignmentItems.isNotEmpty() && !hasPendingAssignment

                        val holidayTint = if (palette.isDark) {
                            Color(0xFF3E0A18)
                        } else {
                            Color(0xFFFDE6EA)
                        }

                        val bg = when {
                            isSelected -> palette.primary
                            isToday -> palette.primarySoft
                            isHoliday -> holidayTint
                            else -> Color.Transparent
                        }
                        val textColor = when {
                            isSelected -> palette.onPrimary
                            isToday -> palette.primaryText
                            isHoliday -> if (palette.isDark) Color(0xFFFFB3BD) else Color(0xFF9F2042)
                            else -> palette.textPrimary
                        }

                        if (LocalPixelArtMode.current) {
                            PixelCircleBox(
                                fillColor = if (bg == Color.Transparent) Color.Transparent else bg,
                                borderColor = if (isToday && !isSelected) palette.primary else bg,
                                bordered = isToday && !isSelected,
                                useLargeCircle = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .padding(2.dp)
                                    .clickable { onSelectDate(date) }
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = dayNum.toString(),
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            color = textColor,
                                            fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Normal
                                        )
                                    )
                                    if (items.isNotEmpty() || necessities.isNotEmpty()) {
                                        Spacer(Modifier.height(2.dp))
                                        val dotColors = buildList {
                                            if (assignmentItems.isNotEmpty()) {
                                                add(
                                                    when {
                                                        hasAllAssignmentsDone -> if (isSelected) Color(0xFFD1D5DB) else Color(0xFF9CA3AF)
                                                        isSelected -> Color(0xFFFDE047)
                                                        else -> Color(0xFFEAB308)
                                                    }
                                                )
                                            }
                                            if (hasTestOrInterim) {
                                                add(if (isSelected) palette.onPrimary else palette.danger)
                                            }
                                            if (necessities.isNotEmpty()) {
                                                add(if (isSelected) Color(0xFF86EFAC) else Color(0xFF22C55E))
                                            }
                                        }.take(3)
                                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                            dotColors.forEach { dotColor ->
                                                Box(
                                                    modifier = Modifier
                                                        .size(5.dp)
                                                        .background(dotColor)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .padding(2.dp)
                                    .clip(CircleShape)
                                    .background(bg)
                                    .clickable { onSelectDate(date) },
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = dayNum.toString(),
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            color = textColor,
                                            fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Normal
                                        )
                                    )
                                    if (items.isNotEmpty() || necessities.isNotEmpty()) {
                                        Spacer(Modifier.height(2.dp))
                                        val dotColors = buildList {
                                            if (assignmentItems.isNotEmpty()) {
                                                add(
                                                    when {
                                                        hasAllAssignmentsDone -> if (isSelected) Color(0xFFD1D5DB) else Color(0xFF9CA3AF)
                                                        isSelected -> Color(0xFFFDE047)
                                                        else -> Color(0xFFEAB308)
                                                    }
                                                )
                                            }
                                            if (hasTestOrInterim) {
                                                add(if (isSelected) palette.onPrimary else palette.danger)
                                            }
                                            if (necessities.isNotEmpty()) {
                                                add(if (isSelected) Color(0xFF86EFAC) else Color(0xFF22C55E))
                                            }
                                        }.take(3)
                                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                            dotColors.forEach { dotColor ->
                                                Box(
                                                    modifier = Modifier
                                                        .size(5.dp)
                                                        .clip(CircleShape)
                                                        .background(dotColor)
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
}
