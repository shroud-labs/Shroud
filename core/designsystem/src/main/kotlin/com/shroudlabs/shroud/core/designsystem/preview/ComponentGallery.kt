package com.shroudlabs.shroud.core.designsystem.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.shroudlabs.shroud.core.designsystem.component.EmptyState
import com.shroudlabs.shroud.core.designsystem.component.MicButton
import com.shroudlabs.shroud.core.designsystem.component.ShroudButton
import com.shroudlabs.shroud.core.designsystem.component.ShroudButtonStyle
import com.shroudlabs.shroud.core.designsystem.component.ShroudTopBar
import com.shroudlabs.shroud.core.designsystem.component.StatusPill
import com.shroudlabs.shroud.core.designsystem.component.StatusTone
import com.shroudlabs.shroud.core.designsystem.theme.ShroudSpacing
import com.shroudlabs.shroud.core.designsystem.theme.ShroudTheme

// Design review surface: every token and base component on one scrollable page. Sample copy is preview-only.
@Composable
fun ComponentGallery(modifier: Modifier = Modifier) {
    Column(modifier = modifier.verticalScroll(rememberScrollState())) {
        ShroudTopBar(title = "Shroud design system")
        Column(
            modifier = Modifier.padding(ShroudSpacing.md),
            verticalArrangement = Arrangement.spacedBy(ShroudSpacing.lg),
        ) {
            Section("Brand") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .background(ShroudTheme.extendedColors.brandGradient, ShroudTheme.shapes.medium),
                )
            }
            Section("Color roles") { ColorSwatches() }
            Section("Type") {
                Text("Display small", style = ShroudTheme.typography.displaySmall)
                Text("Title large", style = ShroudTheme.typography.titleLarge)
                Text("Body large: Add a blue Sign up button under the title.", style = ShroudTheme.typography.bodyLarge)
                Text("Label large", style = ShroudTheme.typography.labelLarge)
            }
            Section("Buttons") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(ShroudSpacing.sm)) {
                    ShroudButton(text = "Accept", onClick = {})
                    ShroudButton(text = "Saving", onClick = {}, isLoading = true)
                    ShroudButton(text = "Try again", onClick = {}, style = ShroudButtonStyle.Secondary)
                    ShroudButton(text = "Undo", onClick = {}, style = ShroudButtonStyle.Text)
                    ShroudButton(text = "Publish", onClick = {}, enabled = false)
                }
            }
            Section("Status") {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(ShroudSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(ShroudSpacing.sm),
                ) {
                    StatusPill(label = "Draft", tone = StatusTone.Neutral)
                    StatusPill(label = "Building preview", tone = StatusTone.Working)
                    StatusPill(label = "Saved", tone = StatusTone.Success)
                    StatusPill(label = "Offline", tone = StatusTone.Warning)
                    StatusPill(label = "Couldn't build", tone = StatusTone.Error)
                }
            }
            Section("Change card") { SampleChangeCard() }
            Section("Mic") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(ShroudSpacing.md)) {
                    MicButton(contentDescription = "Speak a change", onClick = {})
                    MicButton(contentDescription = "Stop listening", onClick = {}, isListening = true)
                }
            }
            Section("Empty state") {
                Card(modifier = Modifier.fillMaxWidth().height(260.dp)) {
                    EmptyState(
                        title = "No apps yet",
                        body = "Start from a blank app or bring one from GitHub.",
                        actionLabel = "Create an app",
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorSwatches() {
    val c = ShroudTheme.colors
    val e = ShroudTheme.extendedColors
    val swatches = listOf(
        "primary" to c.primary,
        "primaryC" to c.primaryContainer,
        "secondary" to c.secondary,
        "secondaryC" to c.secondaryContainer,
        "tertiary" to c.tertiary,
        "tertiaryC" to c.tertiaryContainer,
        "error" to c.error,
        "success" to e.success.color,
        "warning" to e.warning.color,
        "surface" to c.surface,
        "container" to c.surfaceContainer,
        "outline" to c.outline,
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(ShroudSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(ShroudSpacing.sm),
    ) {
        swatches.forEach { (name, color) -> Swatch(name, color) }
    }
}

@Composable
private fun Swatch(name: String, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(ShroudSpacing.xs)) {
        Box(
            modifier = Modifier
                .size(width = 72.dp, height = 40.dp)
                .background(color, ShroudTheme.shapes.small)
                .border(1.dp, ShroudTheme.colors.outlineVariant, ShroudTheme.shapes.small),
        )
        Text(name, style = ShroudTheme.typography.labelSmall, color = ShroudTheme.colors.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SampleChangeCard() {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(ShroudSpacing.md),
            verticalArrangement = Arrangement.spacedBy(ShroudSpacing.sm),
        ) {
            StatusPill(label = "Ready to review", tone = StatusTone.Working)
            Text(
                "Added a blue Sign up button under the title. It opens the Sign up screen.",
                style = ShroudTheme.typography.bodyLarge,
            )
            HorizontalDivider()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(ShroudSpacing.sm)) {
                ShroudButton(text = "Accept", onClick = {})
                ShroudButton(text = "Try again", onClick = {}, style = ShroudButtonStyle.Secondary)
                ShroudButton(text = "Undo", onClick = {}, style = ShroudButtonStyle.Text)
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(ShroudSpacing.sm)) {
        Text(title, style = ShroudTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        content()
    }
}

@ThemePreviews
@FontScalePreview
@Preview(name = "Gallery tall", heightDp = 1800)
@Composable
private fun ComponentGalleryPreview() {
    ShroudPreview { ComponentGallery() }
}
