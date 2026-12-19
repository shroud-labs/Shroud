package com.shroudlabs.shroud.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import com.shroudlabs.shroud.core.designsystem.preview.FontScalePreview
import com.shroudlabs.shroud.core.designsystem.preview.ShroudPreview
import com.shroudlabs.shroud.core.designsystem.preview.ThemePreviews
import com.shroudlabs.shroud.core.designsystem.theme.ShroudSpacing
import com.shroudlabs.shroud.core.designsystem.theme.ShroudTheme

@Composable
fun LoadingState(
    label: String,
    modifier: Modifier = Modifier,
) {
    CenteredColumn(modifier = modifier) {
        CircularProgressIndicator()
        Text(text = label, style = ShroudTheme.typography.bodyLarge, color = ShroudTheme.colors.onSurfaceVariant)
    }
}

@Composable
fun EmptyState(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
) {
    CenteredColumn(modifier = modifier) {
        Text(
            text = title,
            style = ShroudTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = body,
            style = ShroudTheme.typography.bodyLarge,
            color = ShroudTheme.colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null) {
            ShroudButton(text = actionLabel, onClick = onAction)
        }
    }
}

@Composable
fun ErrorState(
    message: String,
    retryLabel: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    CenteredColumn(modifier = modifier) {
        Text(
            text = message,
            style = ShroudTheme.typography.bodyLarge,
            color = ShroudTheme.colors.error,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        ShroudButton(text = retryLabel, onClick = onRetry, style = ShroudButtonStyle.Secondary)
    }
}

@Composable
private fun CenteredColumn(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = modifier.fillMaxSize().padding(ShroudSpacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(ShroudSpacing.md, Alignment.CenterVertically),
    ) {
        content()
    }
}

@ThemePreviews
@Composable
private fun LoadingStatePreview() {
    ShroudPreview { LoadingState(label = "Opening your app…") }
}

@ThemePreviews
@FontScalePreview
@Composable
private fun EmptyStatePreview() {
    ShroudPreview {
        EmptyState(
            title = "No apps yet",
            body = "Start from a blank Hello World app or bring one from GitHub.",
            actionLabel = "Create an app",
        )
    }
}

@ThemePreviews
@FontScalePreview
@Composable
private fun ErrorStatePreview() {
    ShroudPreview {
        ErrorState(message = "Couldn't reach GitHub. Check your connection.", retryLabel = "Try again", onRetry = {})
    }
}
