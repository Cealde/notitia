package com.notitia.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.notitia.app.R
import com.notitia.app.data.local.MessageCategory
import com.notitia.app.ui.theme.NotitiaColors
import kotlin.math.abs

/**
 * Detects unconsumed horizontal swipes anywhere on a page/sub-page,
 * consumes the gesture so buttons beneath are not clicked, and triggers
 * left (advance) / right (back) actions.
 */
fun Modifier.horizontalSwipeNavigation(
    vararg keys: Any?,
    splitAtHalfHeight: Boolean = false,
    screenHeightPx: Int = 0,
    bottomExcludePx: Int = 0,
    splitFraction: Float = 0.5f,
    itemCount: Int = 0,
    currentIndex: Int = 0,
    onDragSelectIndex: ((Int) -> Unit)? = null,
    onSwipeLeft: () -> Unit,
    onSwipeRight: () -> Unit
): Modifier = composed {
    val touchSlopPx = with(LocalDensity.current) { 16.dp.toPx() }
    val swipeThresholdPx = with(LocalDensity.current) { 48.dp.toPx() }
    val flickConfirmPx = with(LocalDensity.current) { 18.dp.toPx() }
    val barInnerPadPx = with(LocalDensity.current) { 24.dp.toPx() }
    val minSubpageBandPx = with(LocalDensity.current) { 104.dp.toPx() }
    val subpageBarCushionPx = with(LocalDensity.current) { 14.dp.toPx() }

    pointerInput(*keys, splitAtHalfHeight, screenHeightPx, bottomExcludePx, splitFraction, itemCount, currentIndex) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (splitAtHalfHeight && screenHeightPx > 0) {
                val baseHalfY = screenHeightPx * 0.5f
                val bottomLimitY = (screenHeightPx - bottomExcludePx - subpageBarCushionPx).coerceAtLeast(baseHalfY)
                val splitY = (screenHeightPx * splitFraction).coerceIn(
                    screenHeightPx * 0.35f,
                    (bottomLimitY - minSubpageBandPx).coerceAtLeast(screenHeightPx * 0.35f)
                )
                if (down.position.y < splitY || down.position.y >= bottomLimitY) {
                    // Above splitY: let SwipeToDismissBox remove tasks/messages.
                    // At/below bottomLimitY (sub-pages pill LazyRow): let LazyRow scroll horizontally.
                    return@awaitEachGesture
                }
            }

            val pointerId = down.id
            val downTime = down.uptimeMillis
            val dragStartIndex = currentIndex
            var horizAnchorX = down.position.x
            var horizStartTime = downTime
            var totalDx = 0f
            var totalDy = 0f
            var claimingHorizontal = false
            var triggered = false
            var freeDragActive = false
            var lastDispatchedIndex = dragStartIndex
            val useInitialPass = splitAtHalfHeight && screenHeightPx > 0
            val supportsLongDrag = onDragSelectIndex != null && itemCount > 1

            val usableWidthPx = (size.width.toFloat() - barInnerPadPx)
                .coerceAtLeast(size.width.toFloat() * 0.6f)
            val tabWidthPx = (usableWidthPx / itemCount.coerceAtLeast(1)).coerceAtLeast(1f)
            // Same sensitivity as the bottom nav bar: ~40% width sweeps across all sub-pages
            val halfBarPx = (usableWidthPx * 0.40f).coerceAtLeast(tabWidthPx)
            val pixelsPerTab = (halfBarPx / (itemCount - 1).coerceAtLeast(1)).coerceAtLeast(1f)

            while (true) {
                if (claimingHorizontal) {
                    val initEvent = awaitPointerEvent(PointerEventPass.Initial)
                    val ch = initEvent.changes.firstOrNull { it.id == pointerId } ?: break
                    val delta = ch.position - ch.previousPosition
                    totalDx += delta.x
                    ch.consume()

                    if (supportsLongDrag) {
                        val dxHoriz = ch.position.x - horizAnchorX
                        val elapsed = ch.uptimeMillis - horizStartTime
                        if (!freeDragActive && (elapsed >= 140L || kotlin.math.abs(dxHoriz) >= tabWidthPx * 0.85f)) {
                            freeDragActive = true
                        }
                        if (freeDragActive) {
                            val rawDelta = -dxHoriz / pixelsPerTab
                            val targetIdx = (dragStartIndex + rawDelta)
                                .let { kotlin.math.round(it).toInt() }
                                .coerceIn(0, itemCount - 1)
                            if (targetIdx != lastDispatchedIndex) {
                                lastDispatchedIndex = targetIdx
                                onDragSelectIndex!!.invoke(targetIdx)
                            }
                        }
                        if (!ch.pressed) {
                            if (!freeDragActive && kotlin.math.abs(dxHoriz) >= flickConfirmPx) {
                                if (dxHoriz < 0f) onSwipeLeft() else onSwipeRight()
                            }
                            break
                        }
                    } else {
                        if (!triggered && kotlin.math.abs(totalDx) >= swipeThresholdPx) {
                            triggered = true
                            if (totalDx < 0f) onSwipeLeft() else onSwipeRight()
                        }
                        if (!ch.pressed) break
                    }
                    continue
                }

                val pass = if (useInitialPass) PointerEventPass.Initial else PointerEventPass.Final
                val event = awaitPointerEvent(pass)
                val ch = event.changes.firstOrNull { it.id == pointerId } ?: break
                if (!ch.pressed) break

                if (ch.isConsumed) {
                    totalDx = 0f
                    totalDy = 0f
                } else {
                    val delta = ch.position - ch.previousPosition
                    totalDx += delta.x
                    totalDy += delta.y

                    if (kotlin.math.abs(totalDx) > touchSlopPx && kotlin.math.abs(totalDx) > kotlin.math.abs(totalDy) * 1.25f) {
                        claimingHorizontal = true
                        horizAnchorX = ch.position.x
                        horizStartTime = ch.uptimeMillis
                        ch.consume()
                        if (!supportsLongDrag && !triggered && kotlin.math.abs(totalDx) >= swipeThresholdPx) {
                            triggered = true
                            if (totalDx < 0f) onSwipeLeft() else onSwipeRight()
                        }
                    } else if (kotlin.math.abs(totalDy) > touchSlopPx && kotlin.math.abs(totalDy) > kotlin.math.abs(totalDx) * 1.25f) {
                        break
                    }
                }
            }
        }
    }
}

/**
 * Minimalist borderless primary button.
 */
@Composable
fun MinimalButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = NotitiaColors.current.primary,
    contentColor: Color = NotitiaColors.current.onPrimary
) {
    val palette = NotitiaColors.current
    if (LocalPixelArtMode.current) {
        val fill = if (enabled) containerColor else palette.surfaceMuted
        val fg = if (enabled) contentColor else palette.textSecondary
        Box(
            modifier = modifier
                .pixelNineSliceBackground(fillColor = fill, pixelScaleDp = 2.dp, borderless = false)
                .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium.copy(
                    color = fg,
                    fontWeight = FontWeight.Bold
                )
            )
        }
        return
    }
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        border = null,
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor,
            disabledContainerColor = palette.surfaceMuted,
            disabledContentColor = palette.textSecondary
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(
                color = if (enabled) contentColor else palette.textSecondary,
                fontWeight = FontWeight.Medium
            )
        )
    }
}

/**
 * Minimalist borderless tonal pill button.
 */
@Composable
fun MinimalTonalButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = NotitiaColors.current.surfaceSubtle,
    contentColor: Color = NotitiaColors.current.textPrimary
) {
    if (LocalPixelArtMode.current) {
        Box(
            modifier = modifier
                .pixelNineSliceBackground(fillColor = containerColor, pixelScaleDp = 2.dp, borderless = false)
                .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 14.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium.copy(
                    color = contentColor,
                    fontWeight = FontWeight.Bold
                )
            )
        }
        return
    }
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        border = null,
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(
                color = contentColor,
                fontWeight = FontWeight.Medium
            )
        )
    }
}

/**
 * Minimalist borderless flat text action.
 */
@Composable
fun MinimalTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentColor: Color = NotitiaColors.current.primaryText
) {
    TextButton(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = contentColor),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(
                color = contentColor,
                fontWeight = FontWeight.Medium
            )
        )
    }
}

/**
 * Minimalist borderless pill chip.
 */
@Composable
fun MinimalFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selectedContainerColor: Color = NotitiaColors.current.primary,
    selectedContentColor: Color = NotitiaColors.current.onPrimary
) {
    val palette = NotitiaColors.current
    val bg = if (selected) selectedContainerColor else palette.surfaceSubtle
    val fg = if (selected) selectedContentColor else palette.textPrimary
    if (LocalPixelArtMode.current) {
        Box(
            modifier = modifier
                .pixelNineSliceBackground(fillColor = bg, pixelScaleDp = 2.dp, borderless = false)
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = fg,
                style = MaterialTheme.typography.labelMedium.copy(color = fg, fontWeight = FontWeight.Bold)
            )
        }
        return
    }
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        color = bg,
        shape = RoundedCornerShape(20.dp)
    ) {
        Text(
            text = label,
            color = fg,
            style = MaterialTheme.typography.labelMedium.copy(color = fg, fontWeight = FontWeight.Medium),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
        )
    }
}

@Composable
fun CategoryBadge(
    category: MessageCategory,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    isRelocated: Boolean = false
) {
    val palette = NotitiaColors.current
    val (label, bg, fg) = if (category == MessageCategory.CLASS_REPLACED && isRelocated) {
        Triple("Relocated", Color(0xFF0F766E).copy(alpha = if (palette.isDark) 0.30f else 0.16f), if (palette.isDark) Color(0xFF5EEAD4) else Color(0xFF0F766E))
    } else when (category) {
        MessageCategory.ASSIGNMENT -> Triple("Assignment", palette.accentSoft, palette.accentText)
        MessageCategory.TEST_EXAM -> Triple("Test / Interim", palette.dangerSoft, palette.danger)
        MessageCategory.MISSED_TEST -> Triple("Missed Test · Action Needed", palette.accentSoft, palette.primaryText)
        MessageCategory.CLASS_CANCELLED -> Triple("Cancelled", palette.dangerSoft, palette.danger)
        MessageCategory.CLASS_REPLACED -> Triple("Replaced", palette.primarySoft, palette.primaryText)
        MessageCategory.HOLIDAY -> Triple("Holiday", palette.dangerSoft, palette.danger)
        MessageCategory.NO_HOLIDAY -> Triple("Working Day", palette.successSoft, palette.success)
        MessageCategory.QUESTION -> Triple("Question", palette.primarySoft, palette.primaryText)
        MessageCategory.TEACHER_ALERT -> Triple("Teacher Alert", palette.accentSoft, palette.accentText)
        MessageCategory.BRING_ITEM -> Triple("Bring Item", palette.primarySoft, palette.primaryText)
        MessageCategory.OTHER -> Triple("Other", palette.surfaceSubtle, palette.textSecondary)
    }
    if (LocalPixelArtMode.current) {
        Box(
            modifier = modifier
                .pixelNineSliceBackground(fillColor = bg, pixelScaleDp = 2.dp, borderless = false)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 9.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = fg,
                style = MaterialTheme.typography.labelSmall.copy(color = fg, fontWeight = FontWeight.Bold)
            )
        }
        return
    }
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        color = bg,
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(
            text = label,
            color = fg,
            style = MaterialTheme.typography.labelSmall.copy(color = fg, fontWeight = FontWeight.Medium),
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun SlideNotificationBanner(
    visible: Boolean,
    content: @Composable () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInHorizontally(animationSpec = tween(260)) { fullWidth -> -fullWidth } +
            expandVertically(animationSpec = tween(220)),
        exit = slideOutHorizontally(animationSpec = tween(240)) { fullWidth -> fullWidth } +
            shrinkVertically(animationSpec = tween(200))
    ) {
        content()
    }
}

@Composable
fun MinimalEmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    pixelIconRes: Int = R.drawable.pixel_icon_empty_tray
) {
    val palette = NotitiaColors.current
    val isPixel = LocalPixelArtMode.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (isPixel) {
            Box(
                modifier = Modifier
                    .size(width = 64.dp, height = 36.dp)
                    .pixelPillContainerBackground(
                        fillColor = palette.surfaceSubtle,
                        borderless = true,
                        pixelScaleDp = 2.dp
                    ),
                contentAlignment = Alignment.Center
            ) {
                PixelIcon(
                    resId = pixelIconRes,
                    contentDescription = null,
                    tint = palette.textSecondary,
                    modifier = Modifier.size(24.dp)
                )
            }
        } else {
            Surface(
                color = palette.surfaceSubtle,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = palette.textSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
fun SectionHeader(
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.headlineSmall)
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(text = subtitle, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (trailing != null) {
            trailing()
        }
    }
}
