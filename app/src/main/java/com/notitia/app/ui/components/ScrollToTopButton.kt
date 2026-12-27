package com.notitia.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
        enter = fadeIn(animationSpec = tween(220)) + scaleIn(initialScale = 0.88f, animationSpec = tween(220)),
        exit = fadeOut(animationSpec = tween(180)) + scaleOut(targetScale = 0.88f, animationSpec = tween(180)),
        modifier = modifier
    ) {
        if (isPixelMode) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .height(34.dp)
                    .pixelNineSliceBackground(
                        fillColor = palette.primarySoft,
                        borderColor = palette.primary,
                        pixelScaleDp = 2.dp,
                        borderless = false
                    )
                    .clickable(onClick = onClick)
                    .padding(horizontal = 14.dp)
            ) {
                PixelIcon(
                    resId = R.drawable.pixel_arrow_up,
                    contentDescription = "Back to top",
                    tint = palette.primaryText,
                    modifier = Modifier.size(width = 12.dp, height = 6.dp)
                )
                Text(
                    text = "Top",
                    style = MaterialTheme.typography.labelMedium.copy(color = palette.primaryText)
                )
            }
        } else {
            Surface(
                color = palette.primarySoft.copy(alpha = 0.96f),
                shape = RoundedCornerShape(20.dp),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .clickable(onClick = onClick)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowUp,
                        contentDescription = "Back to top",
                        tint = palette.primaryText,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Top",
                        style = MaterialTheme.typography.labelMedium.copy(color = palette.primaryText)
                    )
                }
            }
        }
    }
}
