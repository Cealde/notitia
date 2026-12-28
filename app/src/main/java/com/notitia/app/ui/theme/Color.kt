package com.notitia.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Light / Dark Themes:
@Immutable
data class NotitiaPalette(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceSubtle: Color,
    val surfaceMuted: Color,

    val primary: Color,
    val primaryText: Color,
    val primarySoft: Color,
    val onPrimary: Color,

    val secondary: Color,
    val secondarySoft: Color,

    val accent: Color,
    val accentText: Color,
    val accentSoft: Color,

    val danger: Color,
    val dangerSoft: Color,

    val info: Color,
    val infoSoft: Color,

    val success: Color,
    val successSoft: Color,

    val cancelledCellBg: Color,
    val cancelledCellText: Color,

    val holidayOverlay: Color,

    val textPrimary: Color,
    val textSecondary: Color,
    val divider: Color,
    val gridBorder: Color,
    val pixelBorder: Color
)

// 6 Light Themes:
// 1. Rosy White (Rosy Crimson #AD1430 · Cherry Rose #D42A4C · Soft Blush #FFF4F6)
// 2. Arctic Mint (Pine Teal #0B5D51 · Jade #147A68 · Glacier Mint #EFFAF7)
// 3. Lightest Blue (Deep Navy #123A6F · Steel Blue #1F5CA8 · Ice Paper #F6F9FD)
// 4. Forest Sage (Deep Moss #2D5A27 · Leaf Green #417A39 · Sunlit Sage #F3F7F2)
// 5. Pink Vice (GTA 6 pastel daylight — Flamingo Pink #E03C8A · Vice Aqua #00A8A8 · Palm Cream #FFF5F8)
// 6. Matcha Cream (Warm Oat #F7F4EC · Matcha Green #4F7A42 · Espresso #6E4F3A)
//
// 6 Dark Themes:
// 7. Midnight Rose (Inferno #A30000 · Midnight Crimson #23020E · Black #000507)
// 8. Jet Black (Pure Black #000000 · Lighter blacks tinted with dark blue #080B10 -> #101622 -> #182030)
// 9. Tinted Teal (Deep Marine #030C10 · Dark Teal Slate #0A1B24 · Emerald Cyan #14A089)
// 10. Charcoal Gold (Deep Espresso #0D0C08 · Charcoal #171510 · Brass Gold #C9A227)
// 11. Cyberpunk (Cyberpunk 2077 Night City — Neon Yellow #FCEE09 · Electric Cyan #00F0FF · Void #0A0B10)
// 12. Synthwave (Twilight Void #0B0A16 · Arcade Magenta #FF3CAC · Laser Blue #4CC9F0)

val LightCrimsonMistPalette = NotitiaPalette(
    isDark = false,
    background = Color(0xFFFFF4F6),
    surface = Color(0xFFFFFFFF),
    surfaceSubtle = Color(0xFFFCE5EA),
    surfaceMuted = Color(0xFFF6CCD6),

    primary = Color(0xFFAD1430),
    primaryText = Color(0xFF8F1027),
    primarySoft = Color(0xFFFAD8DF),
    onPrimary = Color(0xFFFFF8F9),

    secondary = Color(0xFFD42A4C),
    secondarySoft = Color(0xFFFCE3E8),

    accent = Color(0xFFD42A4C),
    accentText = Color(0xFF8F1027),
    accentSoft = Color(0xFFFCE3E8),

    danger = Color(0xFFC21833),
    dangerSoft = Color(0xFFFDDCE1),

    info = Color(0xFFB52B4A),
    infoSoft = Color(0xFFF9DEE4),

    success = Color(0xFF2B6F52),
    successSoft = Color(0xFFD9EFE4),

    cancelledCellBg = Color(0xFFDDD2D5),
    cancelledCellText = Color(0xFF6E5D62),

    holidayOverlay = Color(0xFFC21833),

    textPrimary = Color(0xFF260910),
    textSecondary = Color(0xFF6E434E),
    divider = Color(0xFFEFBAC6),
    gridBorder = Color(0xFFD42A4C),
    pixelBorder = Color(0xFFAD1430)
)

val LightArcticMintPalette = NotitiaPalette(
    isDark = false,
    background = Color(0xFFEFFAF7),
    surface = Color(0xFFFFFFFF),
    surfaceSubtle = Color(0xFFDDF3EC),
    surfaceMuted = Color(0xFFC2E7DC),

    primary = Color(0xFF0B5D51),
    primaryText = Color(0xFF0A4E44),
    primarySoft = Color(0xFFCFEFE5),
    onPrimary = Color(0xFFFFFFFF),

    secondary = Color(0xFF147A68),
    secondarySoft = Color(0xFFDCF4EC),

    accent = Color(0xFF0F766E),
    accentText = Color(0xFF0A4E44),
    accentSoft = Color(0xFFD3F1EB),

    danger = Color(0xFFB41729),
    dangerSoft = Color(0xFFFBE0E3),

    info = Color(0xFF0F6B7A),
    infoSoft = Color(0xFFD7EFF4),

    success = Color(0xFF157347),
    successSoft = Color(0xFFD3EFE0),

    cancelledCellBg = Color(0xFFD1D5DB),
    cancelledCellText = Color(0xFF5C6672),

    holidayOverlay = Color(0xFFB41729),

    textPrimary = Color(0xFF0A211D),
    textSecondary = Color(0xFF3E5E57),
    divider = Color(0xFFBFE2D7),
    gridBorder = Color(0xFF147A68),
    pixelBorder = Color(0xFF0B5D51)
)

val LightPaperCobaltPalette = NotitiaPalette(
    isDark = false,
    background = Color(0xFFF4F8FD),
    surface = Color(0xFFFFFFFF),
    surfaceSubtle = Color(0xFFE3ECF7),
    surfaceMuted = Color(0xFFCCDCF0),

    primary = Color(0xFF123A6F),
    primaryText = Color(0xFF103463),
    primarySoft = Color(0xFFD8E7FB),
    onPrimary = Color(0xFFFFFFFF),

    secondary = Color(0xFF1F5CA8),
    secondarySoft = Color(0xFFE1EDFC),

    accent = Color(0xFF2563A8),
    accentText = Color(0xFF123A6F),
    accentSoft = Color(0xFFDDEAFB),

    danger = Color(0xFFB91C2E),
    dangerSoft = Color(0xFFFCE2E5),

    info = Color(0xFF1D4F91),
    infoSoft = Color(0xFFDDE9FA),

    success = Color(0xFF1B6E4A),
    successSoft = Color(0xFFD5EFE2),

    cancelledCellBg = Color(0xFFD5DCE4),
    cancelledCellText = Color(0xFF5E6B7B),

    holidayOverlay = Color(0xFFB91C2E),

    textPrimary = Color(0xFF0D1B2E),
    textSecondary = Color(0xFF475B75),
    divider = Color(0xFFC8D7EA),
    gridBorder = Color(0xFF255694),
    pixelBorder = Color(0xFF123A6F)
)

val DarkMidnightCrimsonPalette = NotitiaPalette(
    isDark = true,
    background = Color(0xFF000507),
    surface = Color(0xFF23020E),
    surfaceSubtle = Color(0xFF3A162B),
    surfaceMuted = Color(0xFF52203B),

    primary = Color(0xFFC9182B),
    primaryText = Color(0xFFECFAFF),
    primarySoft = Color(0xFF6B142C),
    onPrimary = Color(0xFFFFFFFF),

    secondary = Color(0xFFF0C6D2),
    secondarySoft = Color(0xFF471B33),

    accent = Color(0xFF7AD2F2),
    accentText = Color(0xFFDDF5FF),
    accentSoft = Color(0xFF223042),

    danger = Color(0xFFFF5959),
    dangerSoft = Color(0xFF570C14),

    info = Color(0xFFDCEBF5),
    infoSoft = Color(0xFF371C33),

    success = Color(0xFF8BE0B0),
    successSoft = Color(0xFF1A3D2B),

    cancelledCellBg = Color(0xFF2F2A30),
    cancelledCellText = Color(0xFFD1D5DB),

    holidayOverlay = Color(0xFFA30000),

    textPrimary = Color(0xFFECFAFF),
    textSecondary = Color(0xFFDCC8D0),
    divider = Color(0xFF54162D),
    gridBorder = Color(0xFF751D3B),
    pixelBorder = Color(0xFFC9182B)
)

// Pure black background (#000000); desaturated darker black surfaces with a subtle cool dark-blue tint and crisp contrast
val DarkJetBlackPalette = NotitiaPalette(
    isDark = true,
    background = Color(0xFF000000),
    surface = Color(0xFF06080B),
    surfaceSubtle = Color(0xFF0C1016),
    surfaceMuted = Color(0xFF131822),

    primary = Color(0xFF3E4B5C),
    primaryText = Color(0xFFECF1F7),
    primarySoft = Color(0xFF141A24),
    onPrimary = Color(0xFFFFFFFF),

    secondary = Color(0xFF99A5B5),
    secondarySoft = Color(0xFF0E131B),

    accent = Color(0xFFA0AEC0),
    accentText = Color(0xFFE6ECF4),
    accentSoft = Color(0xFF111720),

    danger = Color(0xFFD66A6A),
    dangerSoft = Color(0xFF200B0E),

    info = Color(0xFFA8B5C4),
    infoSoft = Color(0xFF0E141C),

    success = Color(0xFF6DB891),
    successSoft = Color(0xFF0B1C14),

    cancelledCellBg = Color(0xFF0D1117),
    cancelledCellText = Color(0xFF98A3B3),

    holidayOverlay = Color(0xFF7D161F),

    textPrimary = Color(0xFFF3F6FA),
    textSecondary = Color(0xFF96A0AE),
    divider = Color(0xFF161D28),
    gridBorder = Color(0xFF222B3A),
    pixelBorder = Color(0xFF3E4B5C)
)

val DarkDeepOceanPalette = NotitiaPalette(
    isDark = true,
    background = Color(0xFF030C10),
    surface = Color(0xFF0A1B24),
    surfaceSubtle = Color(0xFF112A36),
    surfaceMuted = Color(0xFF1A3C4C),

    primary = Color(0xFF14A089),
    primaryText = Color(0xFFD6FFF6),
    primarySoft = Color(0xFF0D443D),
    onPrimary = Color(0xFF03120F),

    secondary = Color(0xFF7CE0CE),
    secondarySoft = Color(0xFF12333D),

    accent = Color(0xFF5AD2C5),
    accentText = Color(0xFFD7FFF9),
    accentSoft = Color(0xFF103A3D),

    danger = Color(0xFFFF6B6B),
    dangerSoft = Color(0xFF42141B),

    info = Color(0xFF8ADCF0),
    infoSoft = Color(0xFF123140),

    success = Color(0xFF7BE8AC),
    successSoft = Color(0xFF113829),

    cancelledCellBg = Color(0xFF192830),
    cancelledCellText = Color(0xFFA8BAC4),

    holidayOverlay = Color(0xFFA31D28),

    textPrimary = Color(0xFFE7FBF8),
    textSecondary = Color(0xFF9DC2C7),
    divider = Color(0xFF183D4C),
    gridBorder = Color(0xFF225568),
    pixelBorder = Color(0xFF14A089)
)

val LightForestSagePalette = NotitiaPalette(
    isDark = false,
    background = Color(0xFFF3F7F2),
    surface = Color(0xFFFFFFFF),
    surfaceSubtle = Color(0xFFE4ECE2),
    surfaceMuted = Color(0xFFCEDDCE),

    primary = Color(0xFF2D5A27),
    primaryText = Color(0xFF23481E),
    primarySoft = Color(0xFFD7E8D4),
    onPrimary = Color(0xFFF7FAF6),

    secondary = Color(0xFF417A39),
    secondarySoft = Color(0xFFE0EFE0),

    accent = Color(0xFF3E6B48),
    accentText = Color(0xFF23481E),
    accentSoft = Color(0xFFDCEBE0),

    danger = Color(0xFFAB2330),
    dangerSoft = Color(0xFFF9E0E3),

    info = Color(0xFF2F6270),
    infoSoft = Color(0xFFDCECEF),

    success = Color(0xFF226B3E),
    successSoft = Color(0xFFD3ECE0),

    cancelledCellBg = Color(0xFFD8DDD7),
    cancelledCellText = Color(0xFF5D695C),

    holidayOverlay = Color(0xFFAB2330),

    textPrimary = Color(0xFF132012),
    textSecondary = Color(0xFF4B5D49),
    divider = Color(0xFFC9DAC6),
    gridBorder = Color(0xFF417A39),
    pixelBorder = Color(0xFF2D5A27)
)

val DarkCharcoalGoldPalette = NotitiaPalette(
    isDark = true,
    background = Color(0xFF0D0C08),
    surface = Color(0xFF171510),
    surfaceSubtle = Color(0xFF232018),
    surfaceMuted = Color(0xFF312D21),

    primary = Color(0xFFC9A227),
    primaryText = Color(0xFFF4DC82),
    primarySoft = Color(0xFF352C12),
    onPrimary = Color(0xFF141108),

    secondary = Color(0xFFD9C373),
    secondarySoft = Color(0xFF2B2514),

    accent = Color(0xFFE0C86E),
    accentText = Color(0xFFFAF0C3),
    accentSoft = Color(0xFF2E2815),

    danger = Color(0xFFE35D5D),
    dangerSoft = Color(0xFF3D1414),

    info = Color(0xFF9EC5D1),
    infoSoft = Color(0xFF1A292E),

    success = Color(0xFF7FD19D),
    successSoft = Color(0xFF172E20),

    cancelledCellBg = Color(0xFF242119),
    cancelledCellText = Color(0xFFB3AA93),

    holidayOverlay = Color(0xFFA32626),

    textPrimary = Color(0xFFF7F3E3),
    textSecondary = Color(0xFFB8B09A),
    divider = Color(0xFF2E2A1E),
    gridBorder = Color(0xFF6B5924),
    pixelBorder = Color(0xFFC9A227)
)

// GTA 6 sunlit Vice City daylight vibe: warm palm cream + flamingo pink + Miami turquoise
val LightVicePalette = NotitiaPalette(
    isDark = false,
    background = Color(0xFFFFF4F8),
    surface = Color(0xFFFFFFFF),
    surfaceSubtle = Color(0xFFFFE4EE),
    surfaceMuted = Color(0xFFF9D1E0),

    primary = Color(0xFFE03C8A),
    primaryText = Color(0xFFB31E66),
    primarySoft = Color(0xFFFFD8EA),
    onPrimary = Color(0xFFFFFFFF),

    secondary = Color(0xFF00A8A8),
    secondarySoft = Color(0xFFD6F6F5),

    accent = Color(0xFF00A8A8),
    accentText = Color(0xFF007575),
    accentSoft = Color(0xFFD4F5F4),

    danger = Color(0xFFD6284B),
    dangerSoft = Color(0xFFFFD9E1),

    info = Color(0xFF008FA3),
    infoSoft = Color(0xFFD6F2F6),

    success = Color(0xFF0C8A78),
    successSoft = Color(0xFFD1F2EC),

    cancelledCellBg = Color(0xFFDFD6DC),
    cancelledCellText = Color(0xFF6B5C66),

    holidayOverlay = Color(0xFFD6284B),

    textPrimary = Color(0xFF1D132B),
    textSecondary = Color(0xFF614968),
    divider = Color(0xFFF2C8DA),
    gridBorder = Color(0xFF00A8A8),
    pixelBorder = Color(0xFFE03C8A)
)

// Cyberpunk 2077 Night City UI vibe: deep charcoal-void + iconic neon yellow + electric cyan
val DarkCyberpunkPalette = NotitiaPalette(
    isDark = true,
    background = Color(0xFF090A0F),
    surface = Color(0xFF12141E),
    surfaceSubtle = Color(0xFF1A1D2B),
    surfaceMuted = Color(0xFF25293B),

    primary = Color(0xFFFCEE09),
    primaryText = Color(0xFFFCEE09),
    primarySoft = Color(0xFF332F06),
    onPrimary = Color(0xFF0A0B0F),

    secondary = Color(0xFF00F0FF),
    secondarySoft = Color(0xFF072D33),

    accent = Color(0xFF00F0FF),
    accentText = Color(0xFF7BF7FF),
    accentSoft = Color(0xFF08323A),

    danger = Color(0xFFFF2A6D),
    dangerSoft = Color(0xFF3D0A1C),

    info = Color(0xFF00F0FF),
    infoSoft = Color(0xFF092C33),

    success = Color(0xFF3EF29C),
    successSoft = Color(0xFF0C3322),

    cancelledCellBg = Color(0xFF1E2130),
    cancelledCellText = Color(0xFF9EA6BD),

    holidayOverlay = Color(0xFFFF2A6D),

    textPrimary = Color(0xFFF7F7F2),
    textSecondary = Color(0xFF9DA7BD),
    divider = Color(0xFF272C40),
    gridBorder = Color(0xFF00F0FF),
    pixelBorder = Color(0xFFFCEE09)
)

// Cozy cafe Matcha Cream light theme: warm oat milk + earthy matcha + roasted espresso
val LightMatchaCreamPalette = NotitiaPalette(
    isDark = false,
    background = Color(0xFFF7F4EC),
    surface = Color(0xFFFFFFFF),
    surfaceSubtle = Color(0xFFECE7DA),
    surfaceMuted = Color(0xFFDDD6C4),

    primary = Color(0xFF4F7A42),
    primaryText = Color(0xFF36572C),
    primarySoft = Color(0xFFDFEBD8),
    onPrimary = Color(0xFFFFFFFF),

    secondary = Color(0xFF6E4F3A),
    secondarySoft = Color(0xFFEEE4DC),

    accent = Color(0xFF6E4F3A),
    accentText = Color(0xFF4F3727),
    accentSoft = Color(0xFFEDE2D9),

    danger = Color(0xFFB5333A),
    dangerSoft = Color(0xFFF9E2E3),

    info = Color(0xFF476B75),
    infoSoft = Color(0xFFE0ECEF),

    success = Color(0xFF387246),
    successSoft = Color(0xFFD9EDE0),

    cancelledCellBg = Color(0xFFDFDAD0),
    cancelledCellText = Color(0xFF6B6559),

    holidayOverlay = Color(0xFFB5333A),

    textPrimary = Color(0xFF211C15),
    textSecondary = Color(0xFF635A4D),
    divider = Color(0xFFD8D0BE),
    gridBorder = Color(0xFF4F7A42),
    pixelBorder = Color(0xFF6E4F3A)
)

// Retro Synthwave dark theme: deep twilight indigo + electric magenta + laser blue
val DarkSynthwavePalette = NotitiaPalette(
    isDark = true,
    background = Color(0xFF0B0A16),
    surface = Color(0xFF151229),
    surfaceSubtle = Color(0xFF211C3D),
    surfaceMuted = Color(0xFF2F2854),

    primary = Color(0xFFFF3CAC),
    primaryText = Color(0xFFFF82CD),
    primarySoft = Color(0xFF3D1433),
    onPrimary = Color(0xFF120612),

    secondary = Color(0xFF4CC9F0),
    secondarySoft = Color(0xFF102E44),

    accent = Color(0xFF4CC9F0),
    accentText = Color(0xFF9EE4FA),
    accentSoft = Color(0xFF12334D),

    danger = Color(0xFFFF4D6D),
    dangerSoft = Color(0xFF421020),

    info = Color(0xFF4CC9F0),
    infoSoft = Color(0xFF123047),

    success = Color(0xFF56E39F),
    successSoft = Color(0xFF103628),

    cancelledCellBg = Color(0xFF201C36),
    cancelledCellText = Color(0xFFA9A2C7),

    holidayOverlay = Color(0xFFD92B5A),

    textPrimary = Color(0xFFF6F1FF),
    textSecondary = Color(0xFFB4A9D4),
    divider = Color(0xFF2D2752),
    gridBorder = Color(0xFF4CC9F0),
    pixelBorder = Color(0xFFFF3CAC)
)

fun themeSwatchColors(mode: ThemeMode): Pair<Color, Color> = when (mode) {
    ThemeMode.CRIMSON_MIST -> Color(0xFFFFE6EC) to Color(0xFFAD1430)
    ThemeMode.ARCTIC_MINT -> Color(0xFFEFFAF7) to Color(0xFF0B5D51)
    ThemeMode.PAPER_COBALT -> Color(0xFFF4F8FD) to Color(0xFF123A6F)
    ThemeMode.FOREST_SAGE -> Color(0xFFF3F7F2) to Color(0xFF2D5A27)
    ThemeMode.LIGHT_VICE -> Color(0xFFFF7DB8) to Color(0xFF00C2B8)
    ThemeMode.MATCHA_CREAM -> Color(0xFF4F7A42) to Color(0xFFE8DFC9)
    ThemeMode.MIDNIGHT_CRIMSON -> Color(0xFF23020E) to Color(0xFFC9182B)
    ThemeMode.JET_BLACK -> Color(0xFF000000) to Color(0xFF3E4B5C)
    ThemeMode.DEEP_OCEAN -> Color(0xFF0A1B24) to Color(0xFF14A089)
    ThemeMode.CHARCOAL_GOLD -> Color(0xFF171510) to Color(0xFFC9A227)
    ThemeMode.CYBERPUNK -> Color(0xFFFCEE09) to Color(0xFF00F0FF)
    ThemeMode.SYNTHWAVE -> Color(0xFFFF3CAC) to Color(0xFF4CC9F0)
}

val LightNotitiaPalette = LightCrimsonMistPalette
val DarkNotitiaPalette = DarkMidnightCrimsonPalette

val LocalNotitiaPalette = staticCompositionLocalOf { LightCrimsonMistPalette }

object NotitiaColors {
    val current: NotitiaPalette
        @Composable get() = LocalNotitiaPalette.current
}
