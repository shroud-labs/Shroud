package com.shroudlabs.shroud.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

@Immutable
data class StatusColors(
    val color: Color,
    val onColor: Color,
    val container: Color,
    val onContainer: Color,
)

// Roles Material 3 lacks: positive/attention statuses and the logo gradient.
@Immutable
data class ExtendedColors(
    val success: StatusColors,
    val warning: StatusColors,
    val brandGradient: Brush,
    val onBrandGradient: Color,
)

private val brandGradient = Brush.linearGradient(listOf(BrandColors.Cyan, BrandColors.Steel, BrandColors.Violet))

internal val LightExtendedColors = ExtendedColors(
    success = StatusColors(
        color = Color(0xFF1B6D2F),
        onColor = Color(0xFFFFFFFF),
        container = Color(0xFFA3F5A8),
        onContainer = Color(0xFF002107),
    ),
    warning = StatusColors(
        color = Color(0xFF7A5900),
        onColor = Color(0xFFFFFFFF),
        container = Color(0xFFFFDEA0),
        onContainer = Color(0xFF261A00),
    ),
    brandGradient = brandGradient,
    onBrandGradient = BrandColors.Ink,
)

internal val DarkExtendedColors = ExtendedColors(
    success = StatusColors(
        color = Color(0xFF88D98E),
        onColor = Color(0xFF00390F),
        container = Color(0xFF005320),
        onContainer = Color(0xFFA3F5A8),
    ),
    warning = StatusColors(
        color = Color(0xFFF4BF48),
        onColor = Color(0xFF402D00),
        container = Color(0xFF5C4200),
        onContainer = Color(0xFFFFDEA0),
    ),
    brandGradient = brandGradient,
    onBrandGradient = BrandColors.Ink,
)

internal val LocalExtendedColors = staticCompositionLocalOf { LightExtendedColors }
