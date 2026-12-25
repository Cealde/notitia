package com.notitia.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.notitia.app.R
import com.notitia.app.ui.theme.NotitiaColors
import kotlin.math.roundToInt

/** CompositionLocal toggling crisp pixel-art UI, BPdots font, icons, switches, sliders, progress bars, and 9-slice panels. */
val LocalPixelArtMode = staticCompositionLocalOf { false }

private object PixelSpriteCache {
    private val rawBitmaps = HashMap<Int, Bitmap>()

    fun getRawBitmap(context: Context, @DrawableRes resId: Int): Bitmap {
        rawBitmaps[resId]?.let { if (!it.isRecycled) return it }
        val opts = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = BitmapFactory.decodeResource(context.resources, resId, opts)
        rawBitmaps[resId] = bmp
        return bmp
    }

    /**
     * Remaps the sprite sheet's exact 3 grayscale shades to active theme colors:
     *  - #000000 (0,0,0)       -> borderOrInkColor (outline / icon ink)
     *  - #444444 (68,68,68)    -> darkGrayColor    (9-slice interior / pill track / progress bar)
     *  - #919191 (145,145,145) -> lightGrayColor   (toggle / slider thumb)
     */
    fun recolor(
        raw: Bitmap,
        borderOrInkColor: Color,
        darkGrayColor: Color = borderOrInkColor,
        lightGrayColor: Color = darkGrayColor
    ): ImageBitmap {
        val w = raw.width
        val h = raw.height
        val pixels = IntArray(w * h)
        raw.getPixels(pixels, 0, w, 0, 0, w, h)
        val borderArgb = borderOrInkColor.toArgb()
        val darkArgb = darkGrayColor.toArgb()
        val lightArgb = lightGrayColor.toArgb()

        for (i in pixels.indices) {
            val c = pixels[i]
            val a = (c ushr 24) and 0xFF
            if (a < 64) {
                pixels[i] = 0
                continue
            }
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            val lum = (r + g + b) / 3
            pixels[i] = when {
                lum < 34 -> borderArgb
                lum < 110 -> darkArgb
                else -> lightArgb
            }
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out.asImageBitmap()
    }
}

/** Theme-specific pixel border color so every theme has its own crisp outline in Pixel Art mode. */
@Composable
fun pixelOutlineColor(accentOverride: Color? = null): Color {
    if (accentOverride != null) return accentOverride
    return NotitiaColors.current.pixelBorder
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawNineSlice(
    image: ImageBitmap,
    sliceX: Int,
    sliceY: Int,
    pixelSizePx: Int
) {
    val w = size.width.roundToInt()
    val h = size.height.roundToInt()
    if (w <= 0 || h <= 0) return

    val srcMidW = (image.width - sliceX * 2).coerceAtLeast(1)
    val srcMidH = (image.height - sliceY * 2).coerceAtLeast(1)

    val px = pixelSizePx.coerceAtLeast(1)
    val dstSliceX = (sliceX * px).coerceAtMost(w / 2).coerceAtLeast(1)
    val dstSliceY = (sliceY * px).coerceAtMost(h / 2).coerceAtLeast(1)
    val dstMidW = (w - dstSliceX * 2).coerceAtLeast(0)
    val dstMidH = (h - dstSliceY * 2).coerceAtLeast(0)

    fun patch(sx: Int, sy: Int, sw: Int, sh: Int, dx: Int, dy: Int, dw: Int, dh: Int) {
        if (sw <= 0 || sh <= 0 || dw <= 0 || dh <= 0) return
        drawImage(
            image = image,
            srcOffset = IntOffset(sx, sy),
            srcSize = IntSize(sw, sh),
            dstOffset = IntOffset(dx, dy),
            dstSize = IntSize(dw, dh),
            filterQuality = FilterQuality.None
        )
    }

    // Top row
    patch(0, 0, sliceX, sliceY, 0, 0, dstSliceX, dstSliceY)
    patch(sliceX, 0, srcMidW, sliceY, dstSliceX, 0, dstMidW, dstSliceY)
    patch(image.width - sliceX, 0, sliceX, sliceY, dstSliceX + dstMidW, 0, dstSliceX, dstSliceY)
    // Middle row
    patch(0, sliceY, sliceX, srcMidH, 0, dstSliceY, dstSliceX, dstMidH)
    patch(sliceX, sliceY, srcMidW, srcMidH, dstSliceX, dstSliceY, dstMidW, dstMidH)
    patch(image.width - sliceX, sliceY, sliceX, srcMidH, dstSliceX + dstMidW, dstSliceY, dstSliceX, dstMidH)
    // Bottom row
    patch(0, image.height - sliceY, sliceX, sliceY, 0, dstSliceY + dstMidH, dstSliceX, dstSliceY)
    patch(sliceX, image.height - sliceY, srcMidW, sliceY, dstSliceX, dstSliceY + dstMidH, dstMidW, dstSliceY)
    patch(image.width - sliceX, image.height - sliceY, sliceX, sliceY, dstSliceX + dstMidW, dstSliceY + dstMidH, dstSliceX, dstSliceY)
}

/**
 * Draws the user's 16x16 rounded pixel panel (`pixel_panel_9slice` or `pixel_panel_borderless_9slice`)
 * using exact 3x3 corner insets and nearest-neighbor scaling ([FilterQuality.None]).
 */
@Composable
fun Modifier.pixelNineSliceBackground(
    fillColor: Color,
    borderColor: Color = pixelOutlineColor(),
    pixelScaleDp: Dp = 2.dp,
    borderless: Boolean = false
): Modifier {
    val context = LocalContext.current
    val resId = if (borderless) R.drawable.pixel_panel_borderless_9slice else R.drawable.pixel_panel_9slice
    val fillArgb = fillColor.toArgb()
    val borderArgb = borderColor.toArgb()
    val image = remember(context, resId, fillArgb, borderArgb) {
        val raw = PixelSpriteCache.getRawBitmap(context, resId)
        PixelSpriteCache.recolor(
            raw = raw,
            borderOrInkColor = borderColor,
            darkGrayColor = fillColor,
            lightGrayColor = fillColor
        )
    }
    return this.drawBehind {
        drawNineSlice(image, sliceX = 3, sliceY = 3, pixelSizePx = pixelScaleDp.toPx().roundToInt())
    }
}

/**
 * Draws the user's 16x8 pill capsule sprite (`pixel_pill_track_bordered` or `pixel_pill_track_borderless`)
 * 9-sliced cleanly for icon holders ("Head to", "Necessity", "TODAY", "Calendar is clear", "Nothing is here").
 */
@Composable
fun Modifier.pixelPillContainerBackground(
    fillColor: Color,
    borderColor: Color = pixelOutlineColor(),
    borderless: Boolean = true,
    pixelScaleDp: Dp = 2.dp
): Modifier {
    val context = LocalContext.current
    val resId = if (borderless) R.drawable.pixel_pill_track_borderless else R.drawable.pixel_pill_track_bordered
    val fillArgb = fillColor.toArgb()
    val borderArgb = borderColor.toArgb()
    val image = remember(context, resId, fillArgb, borderArgb) {
        val raw = PixelSpriteCache.getRawBitmap(context, resId)
        PixelSpriteCache.recolor(
            raw = raw,
            borderOrInkColor = borderColor,
            darkGrayColor = fillColor,
            lightGrayColor = fillColor
        )
    }
    return this.drawBehind {
        drawNineSlice(image, sliceX = 3, sliceY = 3, pixelSizePx = pixelScaleDp.toPx().roundToInt())
    }
}

/**
 * Renders any sprite icon (8x8 icons, 3x5 / 5x3 arrows, 5x5 plus/wrap) recolored to [tint]
 * using crisp nearest-neighbor scaling ([FilterQuality.None]).
 */
@Composable
fun PixelIcon(
    @DrawableRes resId: Int,
    contentDescription: String?,
    tint: Color,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val tintArgb = tint.toArgb()
    val image = remember(context, resId, tintArgb) {
        val raw = PixelSpriteCache.getRawBitmap(context, resId)
        PixelSpriteCache.recolor(raw = raw, borderOrInkColor = tint)
    }
    Canvas(modifier = modifier) {
        val iw = image.width.toFloat().coerceAtLeast(1f)
        val ih = image.height.toFloat().coerceAtLeast(1f)
        val scale = minOf(size.width / iw, size.height / ih)
        val dw = (iw * scale).roundToInt().coerceAtLeast(1)
        val dh = (ih * scale).roundToInt().coerceAtLeast(1)
        val ox = ((size.width - dw) / 2f).roundToInt()
        val oy = ((size.height - dh) / 2f).roundToInt()
        drawImage(
            image = image,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(image.width, image.height),
            dstOffset = IntOffset(ox, oy),
            dstSize = IntSize(dw, dh),
            filterQuality = FilterQuality.None
        )
    }
}

/**
 * Renders a crisp pixel circle (`pixel_circle_bordered` or `pixel_circle_thumb_borderless`)
 * for Calendar day highlights and the Tasks Add (`+`) button.
 */
@Composable
fun PixelCircleBox(
    fillColor: Color,
    borderColor: Color = pixelOutlineColor(),
    bordered: Boolean = false,
    useLargeCircle: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val context = LocalContext.current
    val resId = when {
        useLargeCircle && bordered -> R.drawable.pixel_circle_cal_bordered
        useLargeCircle -> R.drawable.pixel_circle_cal_borderless
        bordered -> R.drawable.pixel_circle_bordered
        else -> R.drawable.pixel_circle_borderless
    }
    val fillArgb = fillColor.toArgb()
    val borderArgb = borderColor.toArgb()
    val image = remember(context, resId, fillArgb, borderArgb) {
        val raw = PixelSpriteCache.getRawBitmap(context, resId)
        PixelSpriteCache.recolor(
            raw = raw,
            borderOrInkColor = borderColor,
            darkGrayColor = fillColor,
            lightGrayColor = fillColor
        )
    }
    Box(
        modifier = modifier.drawBehind {
            // Render at exact native * 2dp when it fits (20x20 -> 40dp, 24x24 -> 48dp), else clamp to box side.
            val targetPx = (image.width * 2f).dp.toPx().roundToInt()
            val maxSide = minOf(size.width, size.height).roundToInt().coerceAtLeast(1)
            val side = minOf(targetPx, maxSide).coerceAtLeast(1)
            val ox = ((size.width - side) / 2f).roundToInt()
            val oy = ((size.height - side) / 2f).roundToInt()
            drawImage(
                image = image,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(image.width, image.height),
                dstOffset = IntOffset(ox, oy),
                dstSize = IntSize(side, side),
                filterQuality = FilterQuality.None
            )
        },
        contentAlignment = Alignment.Center,
        content = content
    )
}

/**
 * Crisp 9-sliced pixel progress bar using the user's 19x4 `pixel_progress_bar.png` sprite.
 */
@Composable
fun PixelProgressBar(
    fraction: Float,
    trackColor: Color,
    fillColor: Color,
    modifier: Modifier = Modifier,
    height: Dp = 8.dp
) {
    val context = LocalContext.current
    val clamped = fraction.coerceIn(0f, 1f)
    val trackImg = remember(context, trackColor.toArgb()) {
        val raw = PixelSpriteCache.getRawBitmap(context, R.drawable.pixel_progress_bar)
        PixelSpriteCache.recolor(raw, trackColor, trackColor, trackColor)
    }
    val fillImg = remember(context, fillColor.toArgb()) {
        val raw = PixelSpriteCache.getRawBitmap(context, R.drawable.pixel_progress_bar)
        PixelSpriteCache.recolor(raw, fillColor, fillColor, fillColor)
    }
    Canvas(modifier = modifier.fillMaxWidth().height(height)) {
        val w = size.width.roundToInt()
        val h = size.height.roundToInt()
        if (w <= 0 || h <= 0) return@Canvas
        val px = (h / 4f).roundToInt().coerceAtLeast(1)
        drawNineSlice(trackImg, sliceX = 2, sliceY = 1, pixelSizePx = px)

        if (clamped > 0.01f) {
            val fillW = (w * clamped).roundToInt().coerceIn(px * 3, w)
            val dstSliceX = (2 * px).coerceAtMost(fillW / 2).coerceAtLeast(1)
            val dstSliceY = (1 * px).coerceAtMost(h / 2).coerceAtLeast(1)
            val dstMidW = (fillW - dstSliceX * 2).coerceAtLeast(0)
            val dstMidH = (h - dstSliceY * 2).coerceAtLeast(0)

            fun fpatch(sx: Int, sy: Int, sw: Int, sh: Int, dx: Int, dy: Int, dw: Int, dh: Int) {
                if (sw <= 0 || sh <= 0 || dw <= 0 || dh <= 0) return
                drawImage(fillImg, IntOffset(sx, sy), IntSize(sw, sh), IntOffset(dx, dy), IntSize(dw, dh), filterQuality = FilterQuality.None)
            }
            fpatch(0, 0, 2, 1, 0, 0, dstSliceX, dstSliceY)
            fpatch(2, 0, 15, 1, dstSliceX, 0, dstMidW, dstSliceY)
            fpatch(17, 0, 2, 1, dstSliceX + dstMidW, 0, dstSliceX, dstSliceY)
            fpatch(0, 1, 2, 2, 0, dstSliceY, dstSliceX, dstMidH)
            fpatch(2, 1, 15, 2, dstSliceX, dstSliceY, dstMidW, dstMidH)
            fpatch(17, 1, 2, 2, dstSliceX + dstMidW, dstSliceY, dstSliceX, dstMidH)
            fpatch(0, 3, 2, 1, 0, dstSliceY + dstMidH, dstSliceX, dstSliceY)
            fpatch(2, 3, 15, 1, dstSliceX, dstSliceY + dstMidH, dstMidW, dstSliceY)
            fpatch(17, 3, 2, 1, dstSliceX + dstMidW, dstSliceY + dstMidH, dstSliceX, dstSliceY)
        }
    }
}

/**
 * Pixel-art toggle switch built directly from `pixel_pill_track_bordered` (16x8) and
 * `pixel_circle_thumb_bordered` (6x6), sized strictly inside the inner cavity so the
 * inner circle NEVER clips the outer pill!
 */
@Composable
fun PixelSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    checkedTrackColor: Color = NotitiaColors.current.primary,
    uncheckedTrackColor: Color = NotitiaColors.current.surfaceMuted,
    checkedThumbColor: Color = NotitiaColors.current.onPrimary,
    uncheckedThumbColor: Color = NotitiaColors.current.textSecondary,
    borderColor: Color = pixelOutlineColor()
) {
    val context = LocalContext.current
    val trackColor = if (checked) checkedTrackColor else uncheckedTrackColor
    val thumbColor = if (checked) checkedThumbColor else uncheckedThumbColor
    val alpha = if (enabled) 1f else 0.48f

    val thumbOffsetFraction by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = if (LocalPixelArtMode.current) tween(durationMillis = 120) else snap(),
        label = "pixel_switch_thumb"
    )

    val trackImage = remember(context, trackColor.toArgb(), borderColor.toArgb(), alpha) {
        val raw = PixelSpriteCache.getRawBitmap(context, R.drawable.pixel_pill_track_bordered)
        PixelSpriteCache.recolor(
            raw = raw,
            borderOrInkColor = borderColor.copy(alpha = borderColor.alpha * alpha),
            darkGrayColor = trackColor.copy(alpha = trackColor.alpha * alpha),
            lightGrayColor = trackColor.copy(alpha = trackColor.alpha * alpha)
        )
    }

    val thumbImage = remember(context, thumbColor.toArgb(), borderColor.toArgb(), alpha) {
        val raw = PixelSpriteCache.getRawBitmap(context, R.drawable.pixel_circle_thumb_bordered)
        PixelSpriteCache.recolor(
            raw = raw,
            borderOrInkColor = borderColor.copy(alpha = borderColor.alpha * alpha),
            darkGrayColor = thumbColor.copy(alpha = thumbColor.alpha * alpha),
            lightGrayColor = thumbColor.copy(alpha = thumbColor.alpha * alpha)
        )
    }

    val interaction = remember { MutableInteractionSource() }
    Canvas(
        modifier = modifier
            .size(width = 48.dp, height = 24.dp)
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null
            ) { onCheckedChange(!checked) }
    ) {
        val w = size.width.roundToInt()
        val h = size.height.roundToInt()
        if (w <= 0 || h <= 0) return@Canvas

        // Exact 3x draw of 16x8 pill track -> 1-pixel border is h/8, inner cavity is 6/8 = 0.75 * h
        drawImage(
            image = trackImage,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(trackImage.width, trackImage.height),
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(w, h),
            filterQuality = FilterQuality.None
        )

        // Strict inner-cavity thumb size: 60% of track height leaves clear margin inside top/bottom/left/right border
        val borderPx = (h / 8f).roundToInt().coerceAtLeast(1)
        val innerPadPx = borderPx + (borderPx * 0.4f).roundToInt().coerceAtLeast(1)
        val thumbPx = (h - innerPadPx * 2).coerceAtLeast(1)
        val travelPx = (w - thumbPx - innerPadPx * 2).coerceAtLeast(0)
        val tx = innerPadPx + (travelPx * thumbOffsetFraction).roundToInt()
        val ty = (h - thumbPx) / 2
        drawImage(
            image = thumbImage,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(thumbImage.width, thumbImage.height),
            dstOffset = IntOffset(tx, ty),
            dstSize = IntSize(thumbPx, thumbPx),
            filterQuality = FilterQuality.None
        )
    }
}

/**
 * Interactive pixel-art slider built from `pixel_pill_track_bordered` (9-sliced) and
 * `pixel_circle_thumb_bordered` sized strictly INSIDE the pill so the inner circle NEVER clips!
 */
@Composable
fun PixelSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    trackColor: Color = NotitiaColors.current.surfaceMuted,
    activeTrackColor: Color = NotitiaColors.current.primary,
    thumbColor: Color = NotitiaColors.current.onPrimary,
    borderColor: Color = pixelOutlineColor()
) {
    val norm = ((value - valueRange.start) / (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-5f)).coerceIn(0f, 1f)
    val context = LocalContext.current

    val trackImg = remember(context, trackColor.toArgb(), borderColor.toArgb()) {
        val raw = PixelSpriteCache.getRawBitmap(context, R.drawable.pixel_pill_track_bordered)
        PixelSpriteCache.recolor(raw, borderColor, trackColor, trackColor)
    }
    val thumbImg = remember(context, thumbColor.toArgb(), borderColor.toArgb()) {
        val raw = PixelSpriteCache.getRawBitmap(context, R.drawable.pixel_circle_thumb_bordered)
        PixelSpriteCache.recolor(raw, borderColor, thumbColor, thumbColor)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(24.dp)
            .pointerInput(valueRange) {
                detectTapGestures { offset ->
                    val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                    onValueChange(valueRange.start + frac * (valueRange.endInclusive - valueRange.start))
                }
            }
            .pointerInput(valueRange) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val frac = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                    onValueChange(valueRange.start + frac * (valueRange.endInclusive - valueRange.start))
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width.roundToInt()
            val h = size.height.roundToInt()
            if (w <= 0 || h <= 0) return@Canvas
            val px = (h / 8f).roundToInt().coerceAtLeast(1)

            // 9-slice bordered pill track across full width
            drawNineSlice(trackImg, sliceX = 3, sliceY = 3, pixelSizePx = px)

            // Active fill strictly INSIDE the pill border
            val innerPad = px + (px * 0.4f).roundToInt().coerceAtLeast(1)
            val thumbSize = (h - innerPad * 2).coerceAtLeast(1)
            val travel = (w - thumbSize - innerPad * 2).coerceAtLeast(0)
            val tx = innerPad + (travel * norm).roundToInt()
            val fillW = (tx + thumbSize / 2 - px * 2).coerceIn(0, (w - px * 4).coerceAtLeast(0))
            if (fillW > 0) {
                drawRect(
                    color = activeTrackColor,
                    topLeft = androidx.compose.ui.geometry.Offset((px * 2).toFloat(), (px * 2).toFloat()),
                    size = androidx.compose.ui.geometry.Size(fillW.toFloat(), (h - px * 4).coerceAtLeast(1).toFloat())
                )
            }

            // Inner circular pixel thumb strictly inside the outer pill (zero clipping!)
            drawImage(
                image = thumbImg,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(thumbImg.width, thumbImg.height),
                dstOffset = IntOffset(tx, (h - thumbSize) / 2),
                dstSize = IntSize(thumbSize, thumbSize),
                filterQuality = FilterQuality.None
            )
        }
    }
}

/** Adaptive switch: renders [PixelSwitch] in Pixel Art mode, Material 3 [Switch] otherwise. */
@Composable
fun NotitiaSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    checkedTrackColor: Color = NotitiaColors.current.primary
) {
    val palette = NotitiaColors.current
    if (LocalPixelArtMode.current) {
        PixelSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = modifier,
            checkedTrackColor = checkedTrackColor,
            uncheckedTrackColor = palette.surfaceMuted,
            checkedThumbColor = palette.onPrimary,
            uncheckedThumbColor = palette.textSecondary
        )
    } else {
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = modifier,
            colors = SwitchDefaults.colors(
                checkedThumbColor = palette.onPrimary,
                checkedTrackColor = checkedTrackColor,
                uncheckedThumbColor = palette.textSecondary,
                uncheckedTrackColor = palette.surfaceMuted
            )
        )
    }
}

/** Adaptive text field: crisp bordered 9-slice pixel box in Pixel Art mode, standard OutlinedTextField otherwise. */
@Composable
fun NotitiaTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    textStyle: androidx.compose.ui.text.TextStyle? = null,
    keyboardOptions: androidx.compose.foundation.text.KeyboardOptions = androidx.compose.foundation.text.KeyboardOptions.Default
) {
    val palette = NotitiaColors.current
    val effectiveStyle = textStyle ?: androidx.compose.material3.MaterialTheme.typography.bodyMedium.copy(color = palette.textPrimary)
    if (LocalPixelArtMode.current) {
        androidx.compose.material3.OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = label,
            placeholder = placeholder,
            supportingText = supportingText,
            isError = isError,
            singleLine = singleLine,
            minLines = minLines,
            maxLines = maxLines,
            keyboardOptions = keyboardOptions,
            textStyle = effectiveStyle.copy(color = palette.textPrimary),
            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Color.Transparent,
                unfocusedBorderColor = Color.Transparent,
                errorBorderColor = Color.Transparent,
                disabledBorderColor = Color.Transparent,
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                errorContainerColor = Color.Transparent,
                focusedLabelColor = palette.primaryText,
                unfocusedLabelColor = palette.textSecondary,
                cursorColor = palette.primary
            ),
            modifier = modifier.pixelNineSliceBackground(
                fillColor = palette.surfaceSubtle,
                borderColor = if (isError) palette.danger else pixelOutlineColor(),
                pixelScaleDp = 2.dp,
                borderless = false
            )
        )
    } else {
        androidx.compose.material3.OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = label,
            placeholder = placeholder,
            supportingText = supportingText,
            isError = isError,
            singleLine = singleLine,
            minLines = minLines,
            maxLines = maxLines,
            textStyle = effectiveStyle,
            keyboardOptions = keyboardOptions,
            modifier = modifier
        )
    }
}

/** Adaptive small pill / badge container: crisp 9-slice pixel pill in Pixel Art mode, rounded Surface otherwise. */
@Composable
fun NotitiaPill(
    color: Color,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 8.dp,
    borderColor: Color = pixelOutlineColor(),
    borderless: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    if (LocalPixelArtMode.current) {
        Box(
            modifier = modifier.pixelNineSliceBackground(
                fillColor = color,
                borderColor = borderColor,
                pixelScaleDp = 2.dp,
                borderless = borderless
            ),
            contentAlignment = Alignment.Center,
            content = content
        )
    } else {
        Surface(
            color = color,
            shape = RoundedCornerShape(cornerRadius),
            modifier = modifier
        ) {
            Box(contentAlignment = Alignment.Center, content = content)
        }
    }
}

/** Adaptive card container: renders the borderless/bordered 9-slice pixel panel in Pixel Art mode, rounded Surface otherwise. */
@Composable
fun NotitiaCard(
    modifier: Modifier = Modifier,
    color: Color = NotitiaColors.current.surface,
    cornerRadius: Dp = 16.dp,
    borderColor: Color = pixelOutlineColor(),
    borderless: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    if (LocalPixelArtMode.current) {
        Box(
            modifier = modifier.pixelNineSliceBackground(
                fillColor = color,
                borderColor = borderColor,
                pixelScaleDp = 2.dp,
                borderless = borderless
            )
        ) {
            Column(content = content)
        }
    } else {
        Surface(
            color = color,
            shape = RoundedCornerShape(cornerRadius),
            modifier = modifier
        ) {
            Column(content = content)
        }
    }
}
