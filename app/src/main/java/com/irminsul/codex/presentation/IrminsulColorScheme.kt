package com.irminsul.codex.presentation

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color

/**
 * AMOLED-first application palette.
 *
 * The window background is true black for OLED displays. Elevated surfaces use
 * progressively lighter charcoal-green tones so cards and panels remain distinct.
 */
internal val IrminsulDarkColors = darkColorScheme(
    primary = Color(0xFF7DE0B2),
    onPrimary = Color(0xFF003824),
    primaryContainer = Color(0xFF124B36),
    onPrimaryContainer = Color(0xFFB7F3D2),
    secondary = Color(0xFFA5C4B5),
    onSecondary = Color(0xFF17372B),
    secondaryContainer = Color(0xFF294438),
    onSecondaryContainer = Color(0xFFD0EBDD),
    tertiary = Color(0xFFA8C2EF),
    onTertiary = Color(0xFF19314F),
    tertiaryContainer = Color(0xFF304969),
    onTertiaryContainer = Color(0xFFD9E6FF),
    background = Color(0xFF000000),
    onBackground = Color(0xFFE7F0EA),
    surface = Color(0xFF080C0A),
    onSurface = Color(0xFFE7F0EA),
    surfaceVariant = Color(0xFF1A241E),
    onSurfaceVariant = Color(0xFFB3C1B8),
    surfaceTint = Color(0xFF7DE0B2),
    surfaceDim = Color(0xFF000000),
    surfaceBright = Color(0xFF202923),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF080C0A),
    surfaceContainer = Color(0xFF101713),
    surfaceContainerHigh = Color(0xFF17211B),
    surfaceContainerHighest = Color(0xFF202B24),
    outline = Color(0xFF718178),
    outlineVariant = Color(0xFF2B3930),
    inverseSurface = Color(0xFFE0EAE3),
    inverseOnSurface = Color(0xFF1A241E),
    inversePrimary = Color(0xFF286B4D),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6)
)
