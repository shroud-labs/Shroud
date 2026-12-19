package com.shroudlabs.shroud.feature.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.shroudlabs.shroud.core.designsystem.component.ShroudButton
import com.shroudlabs.shroud.core.designsystem.component.ShroudButtonStyle
import com.shroudlabs.shroud.core.designsystem.theme.ShroudSpacing
import com.shroudlabs.shroud.core.designsystem.theme.ShroudTheme
import java.text.NumberFormat

/** Developer mode (debug builds only): token counts and the raw diff of the change under review. */
@Composable
internal fun ReviewDevDetailsView(details: ReviewDevDetails, modifier: Modifier = Modifier) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(ShroudSpacing.xs), modifier = modifier.fillMaxWidth()) {
        ShroudButton(
            text = stringResource(R.string.studio_dev_details),
            onClick = { expanded = !expanded },
            style = ShroudButtonStyle.Text,
            modifier = Modifier.testTag("studio_dev_details"),
        )
        if (!expanded) return@Column
        details.usage?.let { usage ->
            val format = NumberFormat.getIntegerInstance()
            Text(
                text = stringResource(
                    R.string.studio_dev_tokens,
                    format.format(usage.inputTokens),
                    format.format(usage.outputTokens),
                    format.format(usage.cacheReadTokens),
                    format.format(usage.cacheWriteTokens),
                ),
                style = ShroudTheme.typography.bodySmall,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = DIFF_MAX_HEIGHT)
                .clip(ShroudTheme.shapes.small)
                .background(ShroudTheme.colors.surfaceVariant)
                .verticalScroll(rememberScrollState())
                .horizontalScroll(rememberScrollState())
                .padding(ShroudSpacing.sm)
                .testTag("studio_dev_diff"),
        ) {
            Text(
                text = details.diff.ifBlank { stringResource(R.string.studio_dev_no_diff) },
                style = ShroudTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = ShroudTheme.colors.onSurfaceVariant,
            )
        }
    }
}

private val DIFF_MAX_HEIGHT = 240.dp
