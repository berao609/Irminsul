package com.irminsul.codex.presentation

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Application-level Material 3 palettes.
 *
 * Keep game identity colors separate from Material status colors and app identity.
 * Feature screens should consume theme roles or the semantic palettes below rather
 * than defining their own raw color values.
 */
internal val CodexDarkColors = darkColorScheme(
    primary = Color(0xFF657EF8),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF363F7E),
    onPrimaryContainer = Color(0xFFE1E7FF),
    secondary = Color(0xFFB2BDCE),
    onSecondary = Color(0xFF1B1D2A),
    secondaryContainer = Color(0xFF343746),
    onSecondaryContainer = Color(0xFFE1E7FF),
    tertiary = Color(0xFF4EA4DC),
    onTertiary = Color(0xFF0C0F1D),
    background = Color(0xFF0C0F1D),
    onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF1B1D2A),
    onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFF242734),
    onSurfaceVariant = Color(0xFFB2BDCE),
    outline = Color(0xFF40434C),
    outlineVariant = Color(0xFF40434C),
    inverseSurface = Color(0xFFF6F9FB),
    inverseOnSurface = Color(0xFF1B1D2A),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6)
)

internal val CodexLightColors = lightColorScheme(
    primary = Color(0xFF657EF8),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE1E7FF),
    onPrimaryContainer = Color(0xFF1B1D2A),
    secondary = Color(0xFF40434C),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFECEFF4),
    onSecondaryContainer = Color(0xFF1B1D2A),
    tertiary = Color(0xFF287EAF),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF6F9FB),
    onBackground = Color(0xFF1B1D2A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1B1D2A),
    surfaceVariant = Color(0xFFF1F4F9),
    onSurfaceVariant = Color(0xFF40434C),
    outline = Color(0xFFDDE3EC),
    outlineVariant = Color(0xFFDDE3EC),
    inverseSurface = Color(0xFF1B1D2A),
    inverseOnSurface = Color(0xFFF6F9FB),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002)
)

/** Contextual Genshin element colors. Use only when element identity conveys information. */
internal data class CodexElementPalette(
    val pyro: Color,
    val hydro: Color,
    val anemo: Color,
    val electro: Color,
    val dendro: Color,
    val cryo: Color,
    val geo: Color
)

internal val CodexDarkElementColors = CodexElementPalette(
    pyro = Color(0xFFFF8068),
    hydro = Color(0xFF75B7FF),
    anemo = Color(0xFF83D6B5),
    electro = Color(0xFFC4A0FF),
    dendro = Color(0xFFA9D96B),
    cryo = Color(0xFF9DE5F2),
    geo = Color(0xFFFFD078)
)

internal val CodexLightElementColors = CodexElementPalette(
    pyro = Color(0xFFB94732),
    hydro = Color(0xFF236DB5),
    anemo = Color(0xFF287D5B),
    electro = Color(0xFF7950B5),
    dendro = Color(0xFF527F20),
    cryo = Color(0xFF267D91),
    geo = Color(0xFF94620C)
)

/** Character rarity colors are semantic game identity, not app status colors. */
internal data class CodexRarityPalette(
    val fourStar: Color,
    val fiveStar: Color
)

internal val CodexDarkRarityColors = CodexRarityPalette(
    fourStar = Color(0xFFC4A0FF),
    fiveStar = Color(0xFFFFD078)
)

internal val CodexLightRarityColors = CodexRarityPalette(
    fourStar = Color(0xFF7950B5),
    fiveStar = Color(0xFF94620C)
)

/**
 * HoYoLAB Enhancement Calculator reference palette.
 *
 * Values are observed in the captured calculator HTML. Keep this palette
 * separate from the app identity palette: it describes a feature-specific
 * reference surface, not the global Irminsul theme.
 */
internal data class CodexHoyolabCalculatorPalette(
    val background: Color,
    val surface: Color,
    val elevatedSurface: Color,
    val controlSurface: Color,
    val outline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val accentContainer: Color,
    val success: Color,
    val information: Color,
    val warmHighlight: Color,
    val fiveStar: Color
)

internal val CodexHoyolabCalculatorDark = CodexHoyolabCalculatorPalette(
    background = Color(0xFF0C0F1D),
    surface = Color(0xFF1B1D2A),
    elevatedSurface = Color(0xFF242734),
    controlSurface = Color(0xFF343746),
    outline = Color(0xFF40434C),
    textPrimary = Color(0xFFFFFFFF),
    textSecondary = Color(0xFFB2BDCE),
    textMuted = Color(0xFF8592A3),
    accent = Color(0xFF657EF8),
    accentContainer = Color(0xFF363F7E),
    success = Color(0xFF57D9AD),
    information = Color(0xFF4EA4DC),
    warmHighlight = Color(0xFFECE5D8),
    fiveStar = Color(0xFFFFCC33)
)

internal val CodexHoyolabCalculatorLight = CodexHoyolabCalculatorPalette(
    background = Color(0xFFF6F9FB),
    surface = Color(0xFFFFFFFF),
    elevatedSurface = Color(0xFFF1F4F9),
    controlSurface = Color(0xFFECEFF4),
    outline = Color(0xFFDDE3EC),
    textPrimary = Color(0xFF1B1D2A),
    textSecondary = Color(0xFF40434C),
    textMuted = Color(0xFF8592A3),
    accent = Color(0xFF657EF8),
    accentContainer = Color(0xFFE1E7FF),
    success = Color(0xFF238B6B),
    information = Color(0xFF287EAF),
    warmHighlight = Color(0xFFECE5D8),
    fiveStar = Color(0xFFFFCC33)
)

/**
 * Battle Chronicle's warm neutral surfaces and Archival Gold accents.
 * These are contextual reference roles and must not replace Material roles.
 */
internal data class CodexBattleChroniclePalette(
    val canvas: Color,
    val sectionSurface: Color,
    val tooltipSurface: Color,
    val parchmentSurface: Color,
    val parchmentBorder: Color,
    val gold: Color,
    val paleGold: Color,
    val mutedGold: Color,
    val primaryOnDark: Color,
    val secondaryOnDark: Color
)

internal val CodexBattleChronicleColors = CodexBattleChroniclePalette(
    canvas = Color(0xFF2A2A2A),
    sectionSurface = Color(0xFF333333),
    tooltipSurface = Color(0xFF2C323D),
    parchmentSurface = Color(0xFFF6F3ED),
    parchmentBorder = Color(0xFFD2C4AA),
    gold = Color(0xFFD3BC8E),
    paleGold = Color(0xFFDDCA9F),
    mutedGold = Color(0xFFB9A98E),
    primaryOnDark = Color(0xFFFFFFFF),
    secondaryOnDark = Color(0xFFC0C5C8)
)

/** Distinctive mode accents observed in the dedicated Battle Chronicle pages. */
internal data class CodexGameModePalette(
    val accent: Color,
    val accentSecondary: Color,
    val surface: Color,
    val supportingSurface: Color
)

internal val CodexTheaterColors = CodexGameModePalette(
    accent = Color(0xFFF39001),
    accentSecondary = Color(0xFFB78B64),
    surface = Color(0xFF6A5443),
    supportingSurface = Color(0xFFE0DCD5)
)

internal val CodexStygianColors = CodexGameModePalette(
    accent = Color(0xFF927EDE),
    accentSecondary = Color(0xFF635493),
    surface = Color(0xFF2A1B2E),
    supportingSurface = Color(0xFF3B2A43)
)

internal val CodexAccountOverviewColors = CodexGameModePalette(
    accent = Color(0xFFDBD1BF),
    accentSecondary = Color(0xFF997754),
    surface = Color(0xFF181818),
    supportingSurface = Color(0xFF161616)
)

