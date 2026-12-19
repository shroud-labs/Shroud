package com.shroudlabs.shroud.core.designsystem.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// Brand hues sampled from the Shroud Labs logo (neon cyan to violet on near-black ink).
internal object BrandColors {
    val Cyan = Color(0xFF7FC5D4)
    val Steel = Color(0xFF5B72AB)
    val Violet = Color(0xFF766AB5)
    val Ink = Color(0xFF0B0E14)
}

// Every on-color pair below is at least 4.5:1; the ratios are recorded in brain/topics/design-system.md.
internal val LightColors = lightColorScheme(
    primary = Color(0xFF00687A),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFB3EBF7),
    onPrimaryContainer = Color(0xFF001F26),
    inversePrimary = Color(0xFF7FD3E6),
    secondary = Color(0xFF4A5C92),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDBE1FF),
    onSecondaryContainer = Color(0xFF021849),
    tertiary = Color(0xFF5E52A6),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE5DEFF),
    onTertiaryContainer = Color(0xFF1A0A5E),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF8FAFD),
    onBackground = Color(0xFF171C22),
    surface = Color(0xFFF8FAFD),
    onSurface = Color(0xFF171C22),
    surfaceVariant = Color(0xFFDCE3EA),
    onSurfaceVariant = Color(0xFF40484F),
    surfaceTint = Color(0xFF00687A),
    inverseSurface = Color(0xFF2C3137),
    inverseOnSurface = Color(0xFFEEF1F6),
    outline = Color(0xFF70787F),
    outlineVariant = Color(0xFFC0C8CF),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFF8FAFD),
    surfaceDim = Color(0xFFD7DADF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF1F4F8),
    surfaceContainer = Color(0xFFEBEEF3),
    surfaceContainerHigh = Color(0xFFE5E8ED),
    surfaceContainerHighest = Color(0xFFDFE3E7),
)

internal val DarkColors = darkColorScheme(
    primary = Color(0xFF7FD3E6),
    onPrimary = Color(0xFF00363F),
    primaryContainer = Color(0xFF004E5C),
    onPrimaryContainer = Color(0xFFB3EBF7),
    inversePrimary = Color(0xFF00687A),
    secondary = Color(0xFFB4C5FF),
    onSecondary = Color(0xFF1B2D60),
    secondaryContainer = Color(0xFF324478),
    onSecondaryContainer = Color(0xFFDBE1FF),
    tertiary = Color(0xFFC8BFFF),
    onTertiary = Color(0xFF2F2275),
    tertiaryContainer = Color(0xFF463A8D),
    onTertiaryContainer = Color(0xFFE5DEFF),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = BrandColors.Ink,
    onBackground = Color(0xFFDFE3EA),
    surface = BrandColors.Ink,
    onSurface = Color(0xFFDFE3EA),
    surfaceVariant = Color(0xFF40484F),
    onSurfaceVariant = Color(0xFFC0C8CF),
    surfaceTint = Color(0xFF7FD3E6),
    inverseSurface = Color(0xFFDFE3EA),
    inverseOnSurface = Color(0xFF2C3137),
    outline = Color(0xFF8A9299),
    outlineVariant = Color(0xFF40484F),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF31353C),
    surfaceDim = BrandColors.Ink,
    surfaceContainerLowest = Color(0xFF06080D),
    surfaceContainerLow = Color(0xFF13171D),
    surfaceContainer = Color(0xFF171B22),
    surfaceContainerHigh = Color(0xFF21252C),
    surfaceContainerHighest = Color(0xFF2C3037),
)
