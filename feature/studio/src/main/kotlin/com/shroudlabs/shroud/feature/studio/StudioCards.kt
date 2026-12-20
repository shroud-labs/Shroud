package com.shroudlabs.shroud.feature.studio

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.shroudlabs.shroud.core.designsystem.component.ShroudButton
import com.shroudlabs.shroud.core.designsystem.component.ShroudButtonStyle
import com.shroudlabs.shroud.core.designsystem.theme.ShroudSpacing
import com.shroudlabs.shroud.core.designsystem.theme.ShroudTheme
import com.shroudlabs.shroud.core.domain.MergeResolution

@Composable
private fun StudioCard(
    tag: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier
            .padding(ShroudSpacing.lg)
            .widthIn(max = 480.dp)
            .testTag(tag),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(ShroudSpacing.sm),
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(ShroudSpacing.lg),
            content = content,
        )
    }
}

@Composable
private fun CardTitle(text: String) {
    Text(
        text = text,
        style = ShroudTheme.typography.titleLarge,
        modifier = Modifier.semantics {
            heading()
            liveRegion = LiveRegionMode.Polite
        },
    )
}

@Composable
internal fun ProblemCard(problem: StudioPanel.Problem, contract: StudioContract) {
    StudioCard(tag = "studio_problem") {
        CardTitle(stringResource(problem.title))
        Text(stringResource(problem.message), style = ShroudTheme.typography.bodyMedium)
        if (problem.needsKey) {
            ShroudButton(
                text = stringResource(R.string.studio_open_settings),
                onClick = contract::onOpenSettings,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("studio_open_settings"),
            )
            if (problem.canFix) {
                ShroudButton(
                    text = stringResource(R.string.studio_try_again),
                    onClick = contract::onFix,
                    style = ShroudButtonStyle.Secondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("studio_retry"),
                )
            }
        } else if (problem.canFix) {
            ShroudButton(
                text = stringResource(R.string.studio_fix),
                onClick = contract::onFix,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("studio_fix"),
            )
        }
        ShroudButton(
            text = stringResource(R.string.studio_undo),
            onClick = contract::onUndo,
            style = when {
                problem.needsKey -> ShroudButtonStyle.Text
                problem.canFix -> ShroudButtonStyle.Secondary
                else -> ShroudButtonStyle.Primary
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("studio_go_back"),
        )
    }
}

@Composable
internal fun ConflictCard(offline: Boolean, contract: StudioContract) {
    StudioCard(tag = "studio_conflict") {
        CardTitle(stringResource(R.string.studio_conflict_title))
        Text(stringResource(R.string.studio_conflict_message), style = ShroudTheme.typography.bodyMedium)
        // Combining is the agent's job; keeping one side works offline.
        if (!offline) {
            ShroudButton(
                text = stringResource(R.string.studio_conflict_combine),
                onClick = { contract.onResolveConflict(MergeResolution.Combine) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("studio_conflict_combine"),
            )
        }
        ShroudButton(
            text = stringResource(R.string.studio_conflict_mine),
            onClick = { contract.onResolveConflict(MergeResolution.KeepMine) },
            style = ShroudButtonStyle.Secondary,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("studio_conflict_mine"),
        )
        ShroudButton(
            text = stringResource(R.string.studio_conflict_theirs),
            onClick = { contract.onResolveConflict(MergeResolution.KeepTheirs) },
            style = ShroudButtonStyle.Secondary,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("studio_conflict_theirs"),
        )
    }
}

/** The change history in place of the app. Newest first. */
@Composable
internal fun HistoryList(
    items: List<ChangeItem>,
    contract: StudioContract,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("studio_history"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ShroudSpacing.md, vertical = ShroudSpacing.sm),
        ) {
            Text(
                text = stringResource(R.string.studio_history_title),
                style = ShroudTheme.typography.titleLarge,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            ShroudButton(
                text = stringResource(R.string.studio_history_close),
                onClick = contract::onCloseHistory,
                style = ShroudButtonStyle.Text,
                modifier = Modifier.testTag("studio_history_close"),
            )
        }
        HorizontalDivider()
        if (items.isEmpty()) {
            Text(
                text = stringResource(R.string.studio_history_empty),
                style = ShroudTheme.typography.bodyMedium,
                modifier = Modifier.padding(ShroudSpacing.md),
            )
        }
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(items, key = { it.id }) { item ->
                HistoryRow(item, contract)
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun HistoryRow(item: ChangeItem, contract: StudioContract) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShroudSpacing.sm),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ShroudSpacing.md, vertical = ShroudSpacing.sm)
            .testTag("studio_history_item"),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(ShroudSpacing.xs), modifier = Modifier.weight(1f)) {
            Text(
                text = when (item.kind) {
                    ChangeKind.Change -> item.subject
                    ChangeKind.GoBack -> stringResource(R.string.studio_history_went_back, item.subject)
                    ChangeKind.Merge -> stringResource(R.string.studio_history_merge)
                },
                style = ShroudTheme.typography.bodyLarge,
            )
            Text(
                text = listOfNotNull(
                    DateUtils.getRelativeTimeSpanString(item.committedAtMillis).toString(),
                    stringResource(if (item.published) R.string.studio_history_published else R.string.studio_history_saved),
                    if (item.undone) stringResource(R.string.studio_history_undone) else null,
                ).joinToString(" · "),
                style = ShroudTheme.typography.bodySmall,
                color = ShroudTheme.colors.onSurfaceVariant,
            )
        }
        if (item.canGoBack) {
            val label = stringResource(R.string.studio_history_go_back_label, item.subject)
            ShroudButton(
                text = stringResource(R.string.studio_undo),
                onClick = { contract.onGoBackTo(item.id) },
                style = ShroudButtonStyle.Secondary,
                modifier = Modifier
                    .semantics { contentDescription = label }
                    .testTag("studio_history_go_back"),
            )
        }
    }
}
