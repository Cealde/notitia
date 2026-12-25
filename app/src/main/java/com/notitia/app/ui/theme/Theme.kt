package com.notitia.app.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.notitia.app.R
import com.notitia.app.ui.components.LocalPixelArtMode

val ZtNatureTitleFont = FontFamily(
    Font(R.font.ztnature_black, FontWeight.Black),
    Font(R.font.ztnature_black, FontWeight.Bold),
    Font(R.font.ztnature_medium, FontWeight.SemiBold)
)

val ZtNatureSubtitleFont = FontFamily(
    Font(R.font.ztnature_medium, FontWeight.Medium),
    Font(R.font.ztnature_medium, FontWeight.Normal),
    Font(R.font.ztnature_black, FontWeight.Bold)
)

val ZtNatureBodyFont = FontFamily(
    Font(R.font.ztnature_thin, FontWeight.Thin),
    Font(R.font.ztnature_thin, FontWeight.Normal),
    Font(R.font.ztnature_medium, FontWeight.Medium)
)

val BpDotsSquareBoldFont = FontFamily(
    Font(R.font.bpdots_square_bold, FontWeight.Thin),
    Font(R.font.bpdots_square_bold, FontWeight.Normal),
    Font(R.font.bpdots_square_bold, FontWeight.Medium),
    Font(R.font.bpdots_square_bold, FontWeight.SemiBold),
    Font(R.font.bpdots_square_bold, FontWeight.Bold),
    Font(R.font.bpdots_square_bold, FontWeight.Black)
)

enum class ThemeMode(val label: String, val isDark: Boolean) {
    CRIMSON_MIST("Azure Rose", false),
    ARCTIC_MINT("Arctic Mint", false),
    PAPER_COBALT("Ivory Cobalt", false),
    MIDNIGHT_CRIMSON("Midnight Rose", true),
    JET_BLACK("Jet Black", true),
    DEEP_OCEAN("Abyssal Teal", true);

    companion object {
        fun fromStorage(raw: String?, systemDark: Boolean = false): ThemeMode = when (raw?.uppercase()) {
            null, "SYSTEM" -> if (systemDark) MIDNIGHT_CRIMSON else CRIMSON_MIST
            "LIGHT" -> CRIMSON_MIST
            "DARK" -> MIDNIGHT_CRIMSON
            else -> entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: CRIMSON_MIST
        }
    }
}

private fun buildTypography(palette: NotitiaPalette, pixelArtMode: Boolean): Typography {
    if (pixelArtMode) {
        return Typography(
            headlineSmall = TextStyle(
                fontFamily = BpDotsSquareBoldFont,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.2.sp,
                color = palette.textPrimary
            ),
            titleLarge = TextStyle(
                fontFamily = BpDotsSquareBoldFont,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary
            ),
            titleMedium = TextStyle(
                fontFamily = BpDotsSquareBoldFont,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary
            ),
            titleSmall = TextStyle(
                fontFamily = BpDotsSquareBoldFont,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary
            ),
            bodyLarge = TextStyle(
                fontFamily = BpDotsSquareBoldFont,
                fontSize = 14.sp,
                fontWeight = FontWeight.Normal,
                lineHeight = 20.sp,
                color = palette.textPrimary
            ),
            bodyMedium = TextStyle(
                fontFamily = BpDotsSquareBoldFont,
                fontSize = 13.sp,
                fontWeight = FontWeight.Normal,
                lineHeight = 19.sp,
                color = palette.textPrimary
            ),
            bodySmall = TextStyle(
                fontFamily = BpDotsSquareBoldFont,
                fontSize = 11.sp,
                fontWeight = FontWeight.Normal,
                lineHeight = 15.sp,
                color = palette.textSecondary
            ),
            labelLarge = TextStyle(
                fontFamily = BpDotsSquareBoldFont,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary
            ),
            labelMedium = TextStyle(
                fontFamily = BpDotsSquareBoldFont,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textSecondary
            ),
            labelSmall = TextStyle(
                fontFamily = BpDotsSquareBoldFont,
                fontSize = 10.sp,
                fontWeight = FontWeight.Normal,
                color = palette.textSecondary
            )
        )
    }
    return Typography(
    headlineSmall = TextStyle(
        fontFamily = ZtNatureTitleFont,
        fontSize = 23.sp,
        fontWeight = FontWeight.Black,
        letterSpacing = (-0.2).sp,
        color = palette.textPrimary
    ),
    titleLarge = TextStyle(
        fontFamily = ZtNatureTitleFont,
        fontSize = 20.sp,
        fontWeight = FontWeight.Black,
        color = palette.textPrimary
    ),
    titleMedium = TextStyle(
        fontFamily = ZtNatureTitleFont,
        fontSize = 16.sp,
        fontWeight = FontWeight.Black,
        color = palette.textPrimary
    ),
    titleSmall = TextStyle(
        fontFamily = ZtNatureSubtitleFont,
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        color = palette.textPrimary
    ),
    bodyLarge = TextStyle(
        fontFamily = ZtNatureBodyFont,
        fontSize = 15.sp,
        fontWeight = FontWeight.Thin,
        lineHeight = 21.sp,
        color = palette.textPrimary
    ),
    bodyMedium = TextStyle(
        fontFamily = ZtNatureBodyFont,
        fontSize = 14.sp,
        fontWeight = FontWeight.Thin,
        lineHeight = 20.sp,
        color = palette.textPrimary
    ),
    bodySmall = TextStyle(
        fontFamily = ZtNatureSubtitleFont,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 16.sp,
        color = palette.textSecondary
    ),
    labelLarge = TextStyle(
        fontFamily = ZtNatureSubtitleFont,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        color = palette.textPrimary
    ),
    labelMedium = TextStyle(
        fontFamily = ZtNatureSubtitleFont,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        color = palette.textSecondary
    ),
    labelSmall = TextStyle(
        fontFamily = ZtNatureSubtitleFont,
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        color = palette.textSecondary
    )
)
}

@Composable
private fun animColor(target: Color, key: String): Color =
    animateColorAsState(
        targetValue = target,
        animationSpec = tween(durationMillis = 380),
        label = key
    ).value

@Composable
private fun animatePalette(target: NotitiaPalette): NotitiaPalette = NotitiaPalette(
    isDark = target.isDark,
    background = animColor(target.background, "bg"),
    surface = animColor(target.surface, "surface"),
    surfaceSubtle = animColor(target.surfaceSubtle, "surfaceSubtle"),
    surfaceMuted = animColor(target.surfaceMuted, "surfaceMuted"),
    primary = animColor(target.primary, "primary"),
    primaryText = animColor(target.primaryText, "primaryText"),
    primarySoft = animColor(target.primarySoft, "primarySoft"),
    onPrimary = animColor(target.onPrimary, "onPrimary"),
    secondary = animColor(target.secondary, "secondary"),
    secondarySoft = animColor(target.secondarySoft, "secondarySoft"),
    accent = animColor(target.accent, "accent"),
    accentText = animColor(target.accentText, "accentText"),
    accentSoft = animColor(target.accentSoft, "accentSoft"),
    danger = animColor(target.danger, "danger"),
    dangerSoft = animColor(target.dangerSoft, "dangerSoft"),
    info = animColor(target.info, "info"),
    infoSoft = animColor(target.infoSoft, "infoSoft"),
    success = animColor(target.success, "success"),
    successSoft = animColor(target.successSoft, "successSoft"),
    cancelledCellBg = animColor(target.cancelledCellBg, "cancelledCellBg"),
    cancelledCellText = animColor(target.cancelledCellText, "cancelledCellText"),
    holidayOverlay = animColor(target.holidayOverlay, "holidayOverlay"),
    textPrimary = animColor(target.textPrimary, "textPrimary"),
    textSecondary = animColor(target.textSecondary, "textSecondary"),
    divider = animColor(target.divider, "divider"),
    gridBorder = animColor(target.gridBorder, "gridBorder"),
    pixelBorder = animColor(target.pixelBorder, "pixelBorder")
)

@Composable
fun NotitiaTheme(
    themeMode: ThemeMode = ThemeMode.CRIMSON_MIST,
    pixelArtMode: Boolean = false,
    content: @Composable () -> Unit
) {
    val targetPalette = when (themeMode) {
        ThemeMode.CRIMSON_MIST -> LightCrimsonMistPalette
        ThemeMode.ARCTIC_MINT -> LightArcticMintPalette
        ThemeMode.PAPER_COBALT -> LightPaperCobaltPalette
        ThemeMode.MIDNIGHT_CRIMSON -> DarkMidnightCrimsonPalette
        ThemeMode.JET_BLACK -> DarkJetBlackPalette
        ThemeMode.DEEP_OCEAN -> DarkDeepOceanPalette
    }
    val useDark = targetPalette.isDark
    val palette = animatePalette(targetPalette)

    val materialScheme = if (useDark) {
        darkColorScheme(
            primary = palette.primary,
            onPrimary = palette.onPrimary,
            primaryContainer = palette.primarySoft,
            onPrimaryContainer = palette.primaryText,
            secondary = palette.secondary,
            onSecondary = palette.onPrimary,
            secondaryContainer = palette.secondarySoft,
            onSecondaryContainer = palette.textPrimary,
            tertiary = palette.info,
            onTertiary = palette.onPrimary,
            tertiaryContainer = palette.infoSoft,
            onTertiaryContainer = palette.info,
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceSubtle,
            onSurfaceVariant = palette.textSecondary,
            error = palette.danger,
            onError = palette.onPrimary,
            errorContainer = palette.dangerSoft,
            onErrorContainer = palette.danger,
            outline = palette.divider,
            outlineVariant = palette.surfaceMuted
        )
    } else {
        lightColorScheme(
            primary = palette.primary,
            onPrimary = palette.onPrimary,
            primaryContainer = palette.primarySoft,
            onPrimaryContainer = palette.primaryText,
            secondary = palette.secondary,
            onSecondary = palette.onPrimary,
            secondaryContainer = palette.secondarySoft,
            onSecondaryContainer = palette.textPrimary,
            tertiary = palette.info,
            onTertiary = palette.onPrimary,
            tertiaryContainer = palette.infoSoft,
            onTertiaryContainer = palette.info,
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceSubtle,
            onSurfaceVariant = palette.textSecondary,
            error = palette.danger,
            onError = palette.onPrimary,
            errorContainer = palette.dangerSoft,
            onErrorContainer = palette.danger,
            outline = palette.divider,
            outlineVariant = palette.surfaceMuted
        )
    }

    CompositionLocalProvider(
        LocalNotitiaPalette provides palette,
        LocalPixelArtMode provides pixelArtMode
    ) {
        MaterialTheme(
            colorScheme = materialScheme,
            typography = buildTypography(palette, pixelArtMode),
            content = content
        )
    }
}
