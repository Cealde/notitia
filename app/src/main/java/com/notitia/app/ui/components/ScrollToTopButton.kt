package com.notitia.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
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
