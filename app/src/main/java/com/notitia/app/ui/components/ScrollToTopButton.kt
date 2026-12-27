package com.notitia.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.notitia.app.R
import com.notitia.app.ui.theme.NotitiaColors

@Composable
fun ScrollToTopButton(
    visible: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = NotitiaColors.current
    val isPixelMode = LocalPixelArtMode.current

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(220)) + scaleIn(initialScale = 0.86f, animationSpec = tween(220)),
        exit = fadeOut(animationSpec = tween(180)) + scaleOut(targetScale = 0.86f, animationSpec = tween(180)),
        modifier = modifier
    ) {
        if (isPixelMode) {
            PixelCircleBox(
                fillColor = palette.primarySoft,
                borderColor = palette.primary,
                bordered = true,
                modifier = Modifier
                    .size(40.dp)
                    .clickable(onClick = onClick)
            ) {
                PixelIcon(
                    resId = R.drawable.pixel_arrow_up,
                    contentDescription = "Back to top",
                    tint = palette.primaryText,
                    modifier = Modifier.size(width = 12.dp, height = 6.dp)
                )
            }
        } else {
            Surface(
                color = palette.primarySoft.copy(alpha = 0.96f),
                shape = CircleShape,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onClick)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowUp,
                        contentDescription = "Back to top",
                        tint = palette.primaryText,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

suspend fun LazyListState.smoothScrollToTop() {
    val visible = layoutInfo.visibleItemsInfo
    if (visible.isEmpty()) {
        animateScrollToItem(0)
        return
    }
    val avgItemHeight = visible.sumOf { it.size }.toFloat() / visible.size.coerceAtLeast(1)
    val estimatedOffset = (firstVisibleItemIndex * avgItemHeight + firstVisibleItemScrollOffset).coerceAtLeast(0f)
    val decelEasing = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)

    if (estimatedOffset > 120f) {
        val durationMs = (estimatedOffset / 10f).toInt().coerceIn(360, 620)
        // Jump quickly if absurdly far down so we stay in one smooth decelerating glide
        if (firstVisibleItemIndex > 20) {
            scrollToItem(14)
            val newEst = (14 * avgItemHeight + firstVisibleItemScrollOffset).coerceAtLeast(0f)
            animateScrollBy(-newEst, animationSpec = tween(durationMillis = 480, easing = decelEasing))
        } else {
            animateScrollBy(-estimatedOffset, animationSpec = tween(durationMillis = durationMs, easing = decelEasing))
        }
    }
    if (firstVisibleItemIndex > 0 || firstVisibleItemScrollOffset > 0) {
        animateScrollToItem(0)
    }
}
