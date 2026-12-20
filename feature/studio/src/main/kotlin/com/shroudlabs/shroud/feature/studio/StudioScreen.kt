package com.shroudlabs.shroud.feature.studio

import android.Manifest
import android.view.SurfaceView
import android.view.View
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shroudlabs.shroud.core.designsystem.component.LoadingState
import com.shroudlabs.shroud.core.designsystem.component.ShroudIcons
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
import com.shroudlabs.shroud.core.domain.MergeResolution
import com.shroudlabs.shroud.core.domain.ProjectId
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun StudioRoute(
    projectId: ProjectId,
    onClose: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPublish: () -> Unit,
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
            StudioUiEvent.OpenSettings -> onOpenSettings()
            StudioUiEvent.OpenPublish -> onOpenPublish()
        }
    }
    LifecycleResumeEffect(viewModel) {
        viewModel.onScreenResumed()
        onPauseOrDispose {}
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
            actions = {
                if (uiState is StudioUiState.Loaded) {
                    HistoryButton(uiState, contract)
                    PublishButton(uiState, contract)
                    AppStatusPill(uiState)
                }
            },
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
    val history = state.history
    BackHandler(enabled = history != null, onBack = contract::onCloseHistory)
    val coversApp = history != null || state.panel is StudioPanel.Problem || state.panel is StudioPanel.Conflict
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f),
    ) {
        // One SurfaceView for the screen's lifetime, hidden rather than removed (see topics/preview.md).
        appSurface(!coversApp && state.app != AppStatus.Stopped)
        when {
            history != null -> HistoryList(history, contract, Modifier.background(ShroudTheme.colors.background))
            state.panel is StudioPanel.Problem -> ProblemCard(state.panel, contract)
            state.panel is StudioPanel.Conflict -> ConflictCard(state.offline, contract)
        }
    }
    if (history == null) BottomPanel(state, contract)
}

@Composable
private fun BottomPanel(state: StudioUiState.Loaded, contract: StudioContract) {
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
            if (state.offline) OfflineRow()
            state.notice?.let { NoticeRow(it, contract) }
            when (val panel = state.panel) {
                is StudioPanel.Ready, is StudioPanel.Listening -> InputPanel(state, contract)
                is StudioPanel.Working -> WorkingPanel(panel)
                is StudioPanel.Review -> ReviewPanel(panel, contract)
                is StudioPanel.Problem, StudioPanel.Conflict -> Unit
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
private fun HistoryButton(state: StudioUiState.Loaded, contract: StudioContract) {
    IconButton(
        onClick = if (state.history == null) contract::onOpenHistory else contract::onCloseHistory,
        enabled = state.panel is StudioPanel.Ready,
        modifier = Modifier.testTag("studio_history_button"),
    ) {
        Icon(imageVector = ShroudIcons.History, contentDescription = stringResource(R.string.studio_history_open))
    }
}

@Composable
private fun PublishButton(state: StudioUiState.Loaded, contract: StudioContract) {
    // Publishing pushes saved changes only. It stays possible when the app can't run here (problem
    // card), since CI decides whether it builds; the publisher refuses while edits are unsaved.
    IconButton(
        onClick = contract::onOpenPublish,
        enabled = (state.panel is StudioPanel.Ready || state.panel is StudioPanel.Problem) && state.history == null,
        modifier = Modifier.testTag("studio_publish_button"),
    ) {
        Icon(imageVector = ShroudIcons.Publish, contentDescription = stringResource(R.string.studio_publish_open))
    }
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
    override fun onOpenSettings() {}
    override fun onOpenPublish() {}
    override fun onScreenResumed() {}
    override fun onDismissNotice() {}
    override fun onOpenHistory() {}
    override fun onCloseHistory() {}
    override fun onGoBackTo(changeId: String) {}
    override fun onResolveConflict(resolution: MergeResolution) {}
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
@FontScalePreview
@Composable
private fun StudioScreenKeyNeededPreview() {
    StudioPreview(StudioSampleData.loaded(StudioSampleData.keyNeeded))
}

@ThemePreviews
@Composable
private fun StudioScreenNoticePreview() {
    StudioPreview(
        StudioSampleData.loaded(StudioPanel.Ready(saved = false))
            .copy(notice = StudioNotice(R.string.studio_notice_mic_denied, isProblem = true)),
    )
}

@ThemePreviews
@FontScalePreview
@Composable
private fun StudioScreenOfflinePreview() {
    StudioPreview(StudioSampleData.loaded(StudioPanel.Ready(saved = true)).copy(draft = "make the title red", offline = true))
}

@ThemePreviews
@Composable
private fun StudioScreenOfflineCrashPreview() {
    StudioPreview(StudioSampleData.loaded(StudioSampleData.crash.copy(canFix = false)).copy(app = AppStatus.Stopped, offline = true))
}

@ThemePreviews
@FontScalePreview
@Composable
private fun StudioScreenConflictPreview() {
    StudioPreview(StudioSampleData.loaded(StudioPanel.Conflict))
}

@ThemePreviews
@FontScalePreview
@Composable
private fun StudioScreenHistoryPreview() {
    StudioPreview(StudioSampleData.loaded(StudioPanel.Ready(saved = true)).copy(history = StudioSampleData.history))
}

@ThemePreviews
@Composable
private fun StudioScreenHistoryEmptyPreview() {
    StudioPreview(StudioSampleData.loaded(StudioPanel.Ready(saved = false)).copy(history = emptyList()))
}

@ThemePreviews
@Composable
private fun StudioScreenMergeReviewPreview() {
    StudioPreview(
        StudioSampleData.loaded(
            StudioSampleData.review.copy(title = R.string.studio_review_title_theirs, summary = "", canTryAgain = false),
        ),
    )
}
