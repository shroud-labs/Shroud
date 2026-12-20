package com.shroudlabs.hello.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val Plum = Color(0xFF6B2E83)
private val PlumLight = Color(0xFFD9B8E6)
private val Sand = Color(0xFFFFF8F0)
private val Ink = Color(0xFF1E1B20)
private val Leaf = Color(0xFF2E7D4F)
private val LeafLight = Color(0xFF8FD6A8)

private val LightColors = lightColorScheme(
    primary = Plum,
    onPrimary = Color.White,
    background = Sand,
    onBackground = Ink,
    surface = Sand,
    onSurface = Ink,
)

private val DarkColors = darkColorScheme(
    primary = PlumLight,
    onPrimary = Ink,
)

/** Colors Material doesn't have. Read them with HelloTheme.colors. */
@Immutable
data class HelloColors(
    val success: Color,
    val onSuccess: Color,
)

private val LightHelloColors = HelloColors(success = Leaf, onSuccess = Color.White)
private val DarkHelloColors = HelloColors(success = LeafLight, onSuccess = Ink)

private val LocalHelloColors = staticCompositionLocalOf { LightHelloColors }

private val HelloTypography = Typography(
    headlineMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp),
    bodyLarge = TextStyle(fontSize = 17.sp, lineHeight = 24.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
)

@Composable
fun HelloTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalHelloColors provides if (darkTheme) DarkHelloColors else LightHelloColors) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = HelloTypography,
            content = content,
        )
    }
}

object HelloTheme {
    val colors: HelloColors
        @Composable get() = LocalHelloColors.current
}
