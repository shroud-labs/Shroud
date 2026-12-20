package com.shroudlabs.shroud.feature.studio

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.shroudlabs.shroud.core.designsystem.component.MicButton
import com.shroudlabs.shroud.core.designsystem.component.ShroudButton
import com.shroudlabs.shroud.core.designsystem.component.ShroudButtonStyle
import com.shroudlabs.shroud.core.designsystem.theme.ShroudSpacing
import com.shroudlabs.shroud.core.designsystem.theme.ShroudTheme

@Composable
internal fun NoticeRow(notice: StudioNotice, contract: StudioContract) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(notice.text),
            style = ShroudTheme.typography.bodyMedium,
            color = if (notice.isProblem) ShroudTheme.colors.error else ShroudTheme.colors.onSurface,
            modifier = Modifier
                .weight(1f)
                .semantics { liveRegion = LiveRegionMode.Polite }
                .testTag("studio_notice"),
        )
        TextButton(onClick = contract::onDismissNotice) { Text(stringResource(R.string.studio_notice_dismiss)) }
    }
}

@Composable
internal fun OfflineRow() {
    Text(
        text = stringResource(R.string.studio_offline),
        style = ShroudTheme.typography.bodyMedium,
        color = ShroudTheme.colors.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag("studio_offline"),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun InputPanel(state: StudioUiState.Loaded, contract: StudioContract) {
    val listening = state.panel as? StudioPanel.Listening
    if ((state.panel as? StudioPanel.Ready)?.saved == true && state.draft.isEmpty()) {
        Text(stringResource(R.string.studio_saved_message), style = ShroudTheme.typography.bodyMedium)
    }
    SelectionRow(state, contract)
    if (listening != null) {
        Text(
            text = listening.transcript.ifEmpty { stringResource(R.string.studio_input_listening) },
            style = ShroudTheme.typography.bodyLarge,
            modifier = Modifier
                .semantics { liveRegion = LiveRegionMode.Polite }
                .testTag("studio_transcript"),
        )
    }
    val canSend = listening == null && state.draft.isNotBlank() && !state.offline
    OutlinedTextField(
        value = state.draft,
        onValueChange = contract::onDraftChange,
        label = { Text(stringResource(R.string.studio_input_label)) },
        enabled = listening == null,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
        keyboardActions = KeyboardActions(onSend = { if (canSend) contract.onSend() }),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("studio_input"),
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(ShroudSpacing.sm),
        verticalArrangement = Arrangement.Center,
        itemVerticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        FilterChip(
            selected = state.selecting,
            onClick = { contract.onSelectModeChange(!state.selecting) },
            label = { Text(stringResource(R.string.studio_select)) },
            enabled = listening == null,
            modifier = Modifier.testTag("studio_select"),
        )
        ShroudButton(
            text = stringResource(R.string.studio_send),
            onClick = contract::onSend,
            enabled = canSend,
            modifier = Modifier.testTag("studio_send"),
        )
        // Speech recognition and the agent both need the internet.
        if (!state.offline || listening != null) {
            MicButton(
                contentDescription = stringResource(if (listening != null) R.string.studio_mic_stop else R.string.studio_mic),
                onClick = contract::onMicClick,
                isListening = listening != null,
                modifier = Modifier.testTag("studio_mic"),
            )
        }
    }
}

@Composable
private fun SelectionRow(state: StudioUiState.Loaded, contract: StudioContract) {
    val selection = state.selection
    when {
        selection != null -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.studio_selected, selection),
                style = ShroudTheme.typography.bodyMedium,
                modifier = Modifier
                    .weight(1f)
                    .testTag("studio_selection"),
            )
            TextButton(onClick = contract::onClearSelection) { Text(stringResource(R.string.studio_clear_selection)) }
        }
        state.selecting -> Text(stringResource(R.string.studio_select_hint), style = ShroudTheme.typography.bodyMedium)
    }
}

@Composable
internal fun WorkingPanel(panel: StudioPanel.Working) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(ShroudSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("studio_working"),
    ) {
        CircularProgressIndicator(modifier = Modifier.size(28.dp))
        Column(verticalArrangement = Arrangement.spacedBy(ShroudSpacing.xs)) {
            Text(
                text = stringResource(panel.step),
                style = ShroudTheme.typography.titleMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            panel.detail?.let { Text(it, style = ShroudTheme.typography.bodySmall) }
        }
    }
    if (panel.instruction.isNotBlank()) {
        Text(text = panel.instruction, style = ShroudTheme.typography.bodyMedium, color = ShroudTheme.colors.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReviewPanel(panel: StudioPanel.Review, contract: StudioContract) {
    Text(
        text = stringResource(panel.title),
        style = ShroudTheme.typography.titleMedium,
        modifier = Modifier.semantics {
            heading()
            liveRegion = LiveRegionMode.Polite
        },
    )
    if (panel.summary.isNotBlank()) {
        Text(panel.summary, style = ShroudTheme.typography.bodyLarge, modifier = Modifier.testTag("studio_summary"))
    }
    Text(stringResource(R.string.studio_review_hint), style = ShroudTheme.typography.bodySmall)
    Row(horizontalArrangement = Arrangement.spacedBy(ShroudSpacing.md), modifier = Modifier.fillMaxWidth()) {
        Snapshot(R.string.studio_review_before, R.string.studio_review_before_image, panel.before, Modifier.weight(1f))
        Snapshot(R.string.studio_review_after, R.string.studio_review_after_image, panel.after, Modifier.weight(1f))
    }
    if (BuildConfig.DEBUG) panel.devDetails?.let { ReviewDevDetailsView(it) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(ShroudSpacing.sm), modifier = Modifier.fillMaxWidth()) {
        ShroudButton(
            text = stringResource(R.string.studio_accept),
            onClick = contract::onAccept,
            modifier = Modifier.testTag("studio_accept"),
        )
        if (panel.canTryAgain) {
            ShroudButton(
                text = stringResource(R.string.studio_try_again),
                onClick = contract::onTryAgain,
                style = ShroudButtonStyle.Secondary,
                modifier = Modifier.testTag("studio_try_again"),
            )
        }
        ShroudButton(
            text = stringResource(R.string.studio_undo),
            onClick = contract::onUndo,
            style = ShroudButtonStyle.Text,
            modifier = Modifier.testTag("studio_undo"),
        )
    }
}

@Composable
private fun Snapshot(@StringRes label: Int, @StringRes description: Int, image: ImageBitmap?, modifier: Modifier = Modifier) {
    Column(verticalArrangement = Arrangement.spacedBy(ShroudSpacing.xs), modifier = modifier) {
        Text(stringResource(label), style = ShroudTheme.typography.labelLarge)
        val frame = Modifier
            .fillMaxWidth()
            .height(SNAPSHOT_HEIGHT)
            .clip(ShroudTheme.shapes.small)
            .background(ShroudTheme.colors.surfaceVariant)
        if (image != null) {
            Image(bitmap = image, contentDescription = stringResource(description), contentScale = ContentScale.Fit, modifier = frame)
        } else {
            Box(contentAlignment = Alignment.Center, modifier = frame) {
                Text(stringResource(R.string.studio_review_no_image), style = ShroudTheme.typography.bodySmall)
            }
        }
    }
}

private val SNAPSHOT_HEIGHT = 160.dp

internal object StudioSampleData {
    val working = StudioPanel.Working(
        instruction = "Add a blue Sign up button under the title that opens a sign up screen with name and email",
        step = R.string.studio_step_editing,
        detail = "Working on HomeContent.kt",
    )

    val review = StudioPanel.Review(
        title = R.string.studio_review_title,
        canTryAgain = true,
        summary = "Added a blue \"Sign up\" button under the title. It doesn't do anything yet; tell me what it should open.",
        before = null,
        after = null,
    )

    val crash = StudioPanel.Problem(
        title = R.string.studio_problem_crashed_title,
        message = R.string.studio_problem_crashed_message,
        canFix = true,
    )

    val keyNeeded = StudioPanel.Problem(
        title = R.string.studio_problem_key_title,
        message = R.string.studio_problem_key_message,
        canFix = true,
        needsKey = true,
    )

    fun loaded(panel: StudioPanel) = StudioUiState.Loaded(
        projectName = "Recipe Box",
        app = AppStatus.Running,
        panel = panel,
        draft = "",
        selecting = false,
        selection = null,
        notice = null,
        history = null,
    )

    val history = listOf(
        ChangeItem("c4", "Make the title red", ChangeKind.GoBack, published = false, 1_766_140_000_000, undone = false, canGoBack = false),
        ChangeItem("c3", "Make the title red", ChangeKind.Change, published = false, 1_766_139_000_000, undone = true, canGoBack = false),
        ChangeItem("c2", "Add a Sign up button", ChangeKind.Change, published = false, 1_766_138_000_000, undone = false, canGoBack = true),
        ChangeItem("c1", "Create app", ChangeKind.Change, published = true, 1_766_000_000_000, undone = false, canGoBack = false),
    )
}
