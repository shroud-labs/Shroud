package com.shroudlabs.shroud.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.shroudlabs.shroud.core.designsystem.preview.FontScalePreview
import com.shroudlabs.shroud.core.designsystem.preview.ShroudPreview
import com.shroudlabs.shroud.core.designsystem.preview.ThemePreviews
import com.shroudlabs.shroud.core.designsystem.theme.ShroudSpacing
import com.shroudlabs.shroud.core.designsystem.theme.ShroudTheme

enum class StatusTone { Neutral, Working, Success, Warning, Error }

// The label always carries the meaning; the tone only reinforces it (WCAG 1.4.1).
@Composable
fun StatusPill(
    label: String,
    tone: StatusTone,
    modifier: Modifier = Modifier,
) {
    val (container, content, dot) = toneColors(tone)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .background(container, CircleShape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Box(modifier = Modifier.size(8.dp).background(dot, CircleShape))
        Text(text = label, style = ShroudTheme.typography.labelLarge, color = content)
    }
}

@Composable
private fun toneColors(tone: StatusTone): Triple<Color, Color, Color> {
    val colors = ShroudTheme.colors
    val extended = ShroudTheme.extendedColors
    return when (tone) {
        StatusTone.Neutral -> Triple(colors.surfaceContainerHighest, colors.onSurfaceVariant, colors.outline)
        StatusTone.Working -> Triple(colors.primaryContainer, colors.onPrimaryContainer, colors.primary)
        StatusTone.Success -> with(extended.success) { Triple(container, onContainer, color) }
        StatusTone.Warning -> with(extended.warning) { Triple(container, onContainer, color) }
        StatusTone.Error -> Triple(colors.errorContainer, colors.onErrorContainer, colors.error)
    }
}

@ThemePreviews
@FontScalePreview
@Composable
private fun StatusPillPreview() {
    ShroudPreview {
        Column(
            modifier = Modifier.padding(ShroudSpacing.md),
            verticalArrangement = Arrangement.spacedBy(ShroudSpacing.sm),
        ) {
            StatusPill(label = "Draft", tone = StatusTone.Neutral)
            StatusPill(label = "Building preview", tone = StatusTone.Working)
            StatusPill(label = "Saved", tone = StatusTone.Success)
            StatusPill(label = "Waiting for network", tone = StatusTone.Warning)
            StatusPill(label = "Couldn't build", tone = StatusTone.Error)
        }
    }
}
