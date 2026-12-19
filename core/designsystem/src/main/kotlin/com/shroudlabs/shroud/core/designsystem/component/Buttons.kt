package com.shroudlabs.shroud.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.shroudlabs.shroud.core.designsystem.R
import com.shroudlabs.shroud.core.designsystem.preview.FontScalePreview
import com.shroudlabs.shroud.core.designsystem.preview.ShroudPreview
import com.shroudlabs.shroud.core.designsystem.preview.ThemePreviews
import com.shroudlabs.shroud.core.designsystem.theme.ShroudSpacing

enum class ShroudButtonStyle { Primary, Secondary, Text }

@Composable
fun ShroudButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: ShroudButtonStyle = ShroudButtonStyle.Primary,
    enabled: Boolean = true,
    isLoading: Boolean = false,
) {
    val loadingDescription = stringResource(R.string.designsystem_loading)
    val buttonModifier = if (isLoading) {
        modifier.semantics { stateDescription = loadingDescription }
    } else {
        modifier
    }
    // Loading keeps the enabled colors but swallows clicks, so a double tap can't start the action twice.
    val guardedClick = { if (!isLoading) onClick() }
    val content: @Composable () -> Unit = { LoadingAwareLabel(text = text, isLoading = isLoading) }
    when (style) {
        ShroudButtonStyle.Primary ->
            Button(onClick = guardedClick, modifier = buttonModifier, enabled = enabled) { content() }
        ShroudButtonStyle.Secondary ->
            OutlinedButton(onClick = guardedClick, modifier = buttonModifier, enabled = enabled) { content() }
        ShroudButtonStyle.Text ->
            TextButton(onClick = guardedClick, modifier = buttonModifier, enabled = enabled) { content() }
    }
}

// The label stays laid out (invisible) while loading so the button keeps its width and its spoken name.
@Composable
private fun LoadingAwareLabel(text: String, isLoading: Boolean) {
    Box(contentAlignment = Alignment.Center) {
        Text(text = text, modifier = Modifier.alpha(if (isLoading) 0f else 1f))
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = LocalContentColor.current,
                strokeWidth = 2.dp,
            )
        }
    }
}

@ThemePreviews
@FontScalePreview
@Composable
private fun ShroudButtonPreview() {
    ShroudPreview {
        Column(
            modifier = Modifier.padding(ShroudSpacing.md),
            verticalArrangement = Arrangement.spacedBy(ShroudSpacing.sm),
        ) {
            ShroudButton(text = "Publish", onClick = {})
            ShroudButton(text = "Publish", onClick = {}, isLoading = true)
            ShroudButton(text = "Try again", onClick = {}, style = ShroudButtonStyle.Secondary)
            ShroudButton(text = "Undo", onClick = {}, style = ShroudButtonStyle.Text)
            ShroudButton(text = "Publish", onClick = {}, enabled = false)
        }
    }
}
