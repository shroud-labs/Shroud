package com.shroudlabs.shroud.feature.studio

import android.Manifest
import android.view.SurfaceView
import android.view.View
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shroudlabs.shroud.core.designsystem.component.LoadingState
import com.shroudlabs.shroud.core.designsystem.component.ShroudButton
import com.shroudlabs.shroud.core.designsystem.component.ShroudButtonStyle
import com.shroudlabs.shroud.core.designsystem.component.ShroudTopBar
import com.shroudlabs.shroud.core.designsystem.component.StatusPill
import com.shroudlabs.shroud.core.designsystem.component.StatusTone
import com.shroudlabs.shroud.core.designsystem.component.TopBarBack
import com.shroudlabs.shroud.core.designsystem.preview.FontScalePreview
import com.shroudlabs.shroud.core.designsystem.preview.ShroudPreview
import com.shroudlabs.shroud.core.designsystem.preview.ThemePreviews
import com.shroudlabs.shroud.core.designsystem.theme.ShroudSpacing
import com.shroudlabs.shroud.core.designsystem.theme.ShroudTheme
import com.shroudlabs.shroud.core.designsystem.util.ObserveAsEvents
import com.shroudlabs.shroud.core.domain.ProjectId
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun StudioRoute(
    projectId: ProjectId,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: StudioViewModel = koinViewModel { parametersOf(projectId) },
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        viewModel.onMicPermissionResult(granted)
    }
    ObserveAsEvents(viewModel.events) { event ->
        when (event) {
            StudioUiEvent.Close -> onClose()
            StudioUiEvent.RequestMicPermission -> micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    StudioScreen(uiState = uiState, contract = viewModel, modifier = modifier)
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun StudioScreen(
    uiState: StudioUiState,
    contract: StudioContract,
    modifier: Modifier = Modifier,
    appSurface: @Composable (visible: Boolean) -> Unit = { visible -> AppSurface(visible, contract) },
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ShroudTheme.colors.background)
            .semantics { testTagsAsResourceId = true },
    ) {
        val title = (uiState as? StudioUiState.Loaded)?.projectName.orEmpty()
        ShroudTopBar(
            title = title,
            back = TopBarBack(contentDescription = stringResource(R.string.studio_back), onClick = contract::onBack),
            actions = { if (uiState is StudioUiState.Loaded) AppStatusPill(uiState) },
        )
        when (uiState) {
            StudioUiState.Loading -> LoadingState(label = stringResource(R.string.studio_loading))
            is StudioUiState.Loaded -> LoadedStudio(uiState, contract, appSurface)
        }
    }
}

@Composable
private fun ColumnScope.LoadedStudio(
    state: StudioUiState.Loaded,
    contract: StudioContract,
    appSurface: @Composable (visible: Boolean) -> Unit,
) {
    val problem = state.panel as? StudioPanel.Problem
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f),
    ) {
        // One SurfaceView for the screen's lifetime, hidden rather than removed (see topics/preview.md).
        appSurface(problem == null && state.app != AppStatus.Stopped)
        if (problem != null) ProblemCard(problem, contract)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .navigationBarsPadding(),
    ) {
        HorizontalDivider()
        Column(
            verticalArrangement = Arrangement.spacedBy(ShroudSpacing.sm),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(ShroudSpacing.md),
        ) {
            state.notice?.let { NoticeRow(it, contract) }
            when (val panel = state.panel) {
                is StudioPanel.Ready, is StudioPanel.Listening -> InputPanel(state, contract)
                is StudioPanel.Working -> WorkingPanel(panel)
                is StudioPanel.Review -> ReviewPanel(panel, contract)
                is StudioPanel.Problem -> Unit
            }
        }
    }
}

@Composable
private fun AppSurface(visible: Boolean, contract: StudioContract) {
    AndroidView(
        factory = { context -> SurfaceView(context).also(contract::onSurfaceCreated) },
        // The embedded app draws above Shroud's window, so cards over it would be hidden: hide it instead.
        update = { it.visibility = if (visible) View.VISIBLE else View.INVISIBLE },
        onRelease = contract::onSurfaceReleased,
        modifier = Modifier
            .fillMaxSize()
            .testTag("studio_app"),
    )
}

@Composable
private fun AppStatusPill(state: StudioUiState.Loaded) {
    val saved = (state.panel as? StudioPanel.Ready)?.saved == true
    val (label, tone) = when {
        state.app == AppStatus.Stopped -> R.string.studio_app_stopped to StatusTone.Error
        state.app == AppStatus.Starting -> R.string.studio_app_starting to StatusTone.Working
        saved -> R.string.studio_app_saved to StatusTone.Success
        else -> R.string.studio_app_running to StatusTone.Neutral
    }
    StatusPill(
        label = stringResource(label),
        tone = tone,
        modifier = Modifier
            .padding(end = ShroudSpacing.md)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag("studio_app_status"),
    )
}

@Composable
private fun ProblemCard(problem: StudioPanel.Problem, contract: StudioContract) {
    Card(
        modifier = Modifier
            .padding(ShroudSpacing.lg)
            .widthIn(max = 480.dp)
            .testTag("studio_problem"),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(ShroudSpacing.sm),
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(ShroudSpacing.lg),
        ) {
            Text(
                text = stringResource(problem.title),
                style = ShroudTheme.typography.titleLarge,
                modifier = Modifier.semantics {
                    heading()
                    liveRegion = LiveRegionMode.Polite
                },
            )
            Text(stringResource(problem.message), style = ShroudTheme.typography.bodyMedium)
            if (problem.canFix) {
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
                style = if (problem.canFix) ShroudButtonStyle.Secondary else ShroudButtonStyle.Primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("studio_go_back"),
            )
        }
    }
}

private object PreviewStudioContract : StudioContract {
    override fun onBack() {}
    override fun onDraftChange(text: String) {}
    override fun onSend() {}
    override fun onMicClick() {}
    override fun onMicPermissionResult(granted: Boolean) {}
    override fun onSelectModeChange(enabled: Boolean) {}
    override fun onClearSelection() {}
    override fun onAccept() {}
    override fun onTryAgain() {}
    override fun onUndo() {}
    override fun onFix() {}
    override fun onDismissNotice() {}
    override fun onSurfaceCreated(view: SurfaceView) {}
    override fun onSurfaceReleased(view: SurfaceView) {}
}

/** Stands in for the embedded app, which only exists on a device. */
@Composable
private fun PreviewAppSurface(visible: Boolean) {
    if (visible) {
        Box(
            Modifier
                .fillMaxSize()
                .background(ShroudTheme.colors.surfaceVariant),
        )
    }
}

@Composable
private fun StudioPreview(state: StudioUiState) {
    ShroudPreview {
        StudioScreen(uiState = state, contract = PreviewStudioContract, appSurface = { PreviewAppSurface(it) })
    }
}

@ThemePreviews
@Composable
private fun StudioScreenLoadingPreview() {
    StudioPreview(StudioUiState.Loading)
}

@ThemePreviews
@FontScalePreview
@Composable
private fun StudioScreenReadyPreview() {
    StudioPreview(StudioSampleData.loaded(StudioPanel.Ready(saved = false)))
}

@ThemePreviews
@Composable
private fun StudioScreenSelectingPreview() {
    StudioPreview(StudioSampleData.loaded(StudioPanel.Ready(saved = true)).copy(selecting = true, selection = "home/title"))
}

@ThemePreviews
@Composable
private fun StudioScreenListeningPreview() {
    StudioPreview(StudioSampleData.loaded(StudioPanel.Listening("make the title")))
}

@ThemePreviews
@FontScalePreview
@Composable
private fun StudioScreenWorkingPreview() {
    StudioPreview(StudioSampleData.loaded(StudioSampleData.working))
}

@ThemePreviews
@FontScalePreview
@Composable
private fun StudioScreenReviewPreview() {
    StudioPreview(StudioSampleData.loaded(StudioSampleData.review))
}

@ThemePreviews
@FontScalePreview
@Composable
private fun StudioScreenCrashPreview() {
    StudioPreview(StudioSampleData.loaded(StudioSampleData.crash).copy(app = AppStatus.Stopped))
}

@ThemePreviews
@Composable
private fun StudioScreenNoticePreview() {
    StudioPreview(StudioSampleData.loaded(StudioPanel.Ready(saved = false)).copy(notice = R.string.studio_notice_mic_denied))
}
