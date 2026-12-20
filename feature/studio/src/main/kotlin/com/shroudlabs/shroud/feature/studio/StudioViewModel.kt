package com.shroudlabs.shroud.feature.studio

import android.graphics.BitmapFactory
import android.view.SurfaceView
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import com.shroudlabs.shroud.core.data.ConnectivityMonitor
import com.shroudlabs.shroud.core.data.ProjectRepository
import com.shroudlabs.shroud.core.domain.ChangeRequest
import com.shroudlabs.shroud.core.domain.FailureReason
import com.shroudlabs.shroud.core.domain.HistoryEntry
import com.shroudlabs.shroud.core.domain.InputMode
import com.shroudlabs.shroud.core.domain.MergeResolution
import com.shroudlabs.shroud.core.domain.NodeId
import com.shroudlabs.shroud.core.domain.NodeSelection
import com.shroudlabs.shroud.core.domain.PipelineState
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.engine.preview.CompiledPreview
import com.shroudlabs.shroud.engine.preview.PreviewStatus
import com.shroudlabs.shroud.engine.voice.VoiceError
import com.shroudlabs.shroud.engine.voice.VoiceEvent
import com.shroudlabs.shroud.engine.voice.VoiceRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private class Pipeline(
    val state: PipelineState,
    val progress: String?,
    val review: ReviewImages?,
    val resolution: MergeResolution?,
)

private class AppAndNetwork(val status: PreviewStatus, val online: Boolean)

private class ReviewImages(val before: ImageBitmap?, val after: ImageBitmap?, val details: ReviewDevDetails?)

class StudioViewModel(
    private val projectId: ProjectId,
    private val coordinator: StudioCoordinator,
    private val preview: CompiledPreview,
    private val voice: VoiceRecognizer,
    projects: ProjectRepository,
    connectivity: ConnectivityMonitor,
) : ViewModel(), StudioContract {
    private data class Input(
        val draft: String = "",
        val fromVoice: Boolean = false,
        val selecting: Boolean = false,
        val selection: String? = null,
        val notice: StudioNotice? = null,
        val historyOpen: Boolean = false,
    )

    private val input = MutableStateFlow(Input())
    private val _events = MutableSharedFlow<StudioUiEvent>()
    val events: SharedFlow<StudioUiEvent> = _events.asSharedFlow()

    private val reviewImages = coordinator.review
        .map { review ->
            review?.let {
                ReviewImages(
                    before = it.before?.toImageBitmap(),
                    after = it.after?.toImageBitmap(),
                    details = it.details?.let { details -> ReviewDevDetails(details.diff, details.usage) },
                )
            }
        }
        .flowOn(Dispatchers.Default)

    private val pipeline = combine(coordinator.state, coordinator.progress, reviewImages, coordinator.resolution, ::Pipeline)

    private val history = coordinator.history.map { it.toItems() }

    private val projectName = projects.projects.map { list -> list.firstOrNull { it.id == projectId }?.name.orEmpty() }

    private val appStatus = combine(preview.status, connectivity.isOnline.onStart { emit(true) }, ::AppAndNetwork)

    val uiState: StateFlow<StudioUiState> =
        combine(projectName, pipeline, appStatus, input, history) { name, pipeline, app, input, history ->
            val panel = panelFor(pipeline).withoutAgent(offline = !app.online)
            StudioUiState.Loaded(
                projectName = name,
                app = app.status.toAppStatus(),
                panel = panel,
                draft = input.draft,
                selecting = input.selecting,
                selection = input.selection,
                notice = input.notice,
                // The history only makes sense while nothing else is going on.
                history = history.takeIf { input.historyOpen && panel is StudioPanel.Ready },
                offline = !app.online,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StudioUiState.Loading)

    private var checkOnReturn = false

    init {
        coordinator.open()
        viewModelScope.launch {
            preview.selections.collect { hit -> input.update { it.copy(selection = hit?.shroudId) } }
        }
        viewModelScope.launch {
            coordinator.messages.collect { message -> input.update { it.copy(notice = message.toNotice()) } }
        }
    }

    override fun onBack() {
        viewModelScope.launch { _events.emit(StudioUiEvent.Close) }
    }

    override fun onDraftChange(text: String) {
        input.update { it.copy(draft = text) }
    }

    override fun onSend() {
        val current = input.value
        if (current.draft.isBlank()) return
        coordinator.submit(
            instruction = current.draft,
            inputMode = if (current.fromVoice) InputMode.Voice else InputMode.Typed,
            selection = current.selection?.let { NodeSelection(NodeId(it), range = null) },
        )
        input.update { it.copy(draft = "", fromVoice = false, selecting = false, selection = null, notice = null) }
        preview.setSelectMode(false)
    }

    override fun onMicClick() {
        if (coordinator.state.value is PipelineState.Listening) {
            voice.stop()
            return
        }
        if (voice.hasPermission()) {
            startListening()
        } else {
            viewModelScope.launch { _events.emit(StudioUiEvent.RequestMicPermission) }
        }
    }

    override fun onMicPermissionResult(granted: Boolean) {
        if (granted) startListening() else input.update { it.copy(notice = problem(R.string.studio_notice_mic_denied)) }
    }

    override fun onSelectModeChange(enabled: Boolean) {
        input.update { it.copy(selecting = enabled, selection = if (enabled) it.selection else null) }
        preview.setSelectMode(enabled)
    }

    override fun onClearSelection() {
        onSelectModeChange(false)
    }

    override fun onAccept() {
        coordinator.accept()
    }

    override fun onTryAgain() {
        coordinator.tryAgain()
    }

    override fun onUndo() {
        coordinator.undo()
    }

    override fun onFix() {
        coordinator.fix()
    }

    override fun onOpenSettings() {
        viewModelScope.launch { _events.emit(StudioUiEvent.OpenSettings) }
    }

    override fun onOpenPublish() {
        checkOnReturn = true
        viewModelScope.launch { _events.emit(StudioUiEvent.OpenPublish) }
    }

    override fun onScreenResumed() {
        // Back from Publish: it may have published, or found that someone else did (R3).
        Logger.withTag("StudioViewModel").i { "screen resumed, back from Publish: $checkOnReturn" }
        if (!checkOnReturn) return
        checkOnReturn = false
        coordinator.checkPublished()
    }

    override fun onDismissNotice() {
        input.update { it.copy(notice = null) }
    }

    override fun onOpenHistory() {
        onSelectModeChange(false)
        input.update { it.copy(historyOpen = true, notice = null) }
    }

    override fun onCloseHistory() {
        input.update { it.copy(historyOpen = false) }
    }

    override fun onGoBackTo(changeId: String) {
        val entry = coordinator.history.value.firstOrNull { it.commit.value == changeId } ?: return
        input.update { it.copy(historyOpen = false) }
        coordinator.goBack(entry)
    }

    override fun onResolveConflict(resolution: MergeResolution) {
        coordinator.resolveConflict(resolution)
    }

    override fun onSurfaceCreated(view: SurfaceView) {
        preview.attach(view)
    }

    override fun onSurfaceReleased(view: SurfaceView) {
        preview.detach(view)
    }

    override fun onCleared() {
        coordinator.close()
        preview.close()
    }

    private fun startListening() {
        input.update { it.copy(notice = null) }
        viewModelScope.launch {
            when (val result = coordinator.listen(voice.listen())) {
                is VoiceEvent.Final -> if (result.text.isBlank()) {
                    input.update { it.copy(notice = problem(R.string.studio_notice_voice_no_match)) }
                } else {
                    // Shown for editing before it is sent: speech recognition gets words wrong.
                    input.update { it.copy(draft = result.text, fromVoice = true) }
                }
                is VoiceEvent.Failed -> input.update { it.copy(notice = problem(result.error.toNotice())) }
                else -> Unit
            }
        }
    }
}

private fun panelFor(pipeline: Pipeline): StudioPanel {
    val merging = pipeline.resolution != null
    // While combining, the request is Shroud's own instruction to the agent, not the user's words.
    fun said(request: ChangeRequest) = if (merging) "" else request.instruction
    return when (val state = pipeline.state) {
        PipelineState.Idle -> StudioPanel.Ready(saved = false)
        is PipelineState.Synced -> StudioPanel.Ready(saved = true)
        is PipelineState.Listening -> StudioPanel.Listening(state.transcript)
        is PipelineState.Understanding ->
            StudioPanel.Working(said(state.request), R.string.studio_step_understanding, pipeline.progress)
        is PipelineState.Editing -> StudioPanel.Working(said(state.request), R.string.studio_step_editing, pipeline.progress)
        is PipelineState.Validating -> StudioPanel.Working(said(state.request), R.string.studio_step_checking, null)
        is PipelineState.FixLoop -> StudioPanel.Working(said(state.request), R.string.studio_step_fixing, null)
        is PipelineState.Previewing -> if (merging) {
            StudioPanel.Working("", R.string.studio_step_combining, null)
        } else {
            StudioPanel.Working(state.changeSet.summary, R.string.studio_step_starting, null)
        }
        is PipelineState.AwaitingApproval -> StudioPanel.Review(
            title = reviewTitle(pipeline.resolution),
            summary = state.changeSet.summary,
            canTryAgain = pipeline.resolution == null || pipeline.resolution == MergeResolution.Combine,
            before = pipeline.review?.before,
            after = pipeline.review?.after,
            devDetails = pipeline.review?.details,
        )
        is PipelineState.Committing -> StudioPanel.Working(state.changeSet.summary, R.string.studio_step_saving, null)
        is PipelineState.Conflict -> StudioPanel.Conflict
        is PipelineState.Failed -> problemFor(state.reason)
        // Publishing and the offline queue arrive with P5 and phase 6.
        is PipelineState.Pushing, is PipelineState.OfflineQueued -> StudioPanel.Ready(saved = false)
    }
}

/** Offline, the agent can't fix or redo anything: those actions are hidden (sending is disabled in the panel). */
private fun StudioPanel.withoutAgent(offline: Boolean): StudioPanel = when {
    !offline -> this
    this is StudioPanel.Problem -> copy(canFix = false)
    this is StudioPanel.Review -> copy(canTryAgain = false)
    else -> this
}

private fun reviewTitle(resolution: MergeResolution?): Int = when (resolution) {
    null -> R.string.studio_review_title
    MergeResolution.Combine -> R.string.studio_review_title_combined
    MergeResolution.KeepMine -> R.string.studio_review_title_mine
    MergeResolution.KeepTheirs -> R.string.studio_review_title_theirs
}

private fun List<HistoryEntry>.toItems(): List<ChangeItem> {
    val undone = mapNotNull { it.undoes?.value }.toSet()
    val subjects = associate { it.commit.value to it.subject }
    return map { entry ->
        val id = entry.commit.value
        ChangeItem(
            id = id,
            subject = entry.undoes?.let { subjects[it.value] } ?: entry.subject.removeSurrounding("Revert \"", "\""),
            kind = when {
                entry.undoes != null -> ChangeKind.GoBack
                entry.isMerge -> ChangeKind.Merge
                else -> ChangeKind.Change
            },
            published = entry.published,
            committedAtMillis = entry.committedAt.toEpochMilliseconds(),
            undone = id in undone,
            // Published history (the template, other people's work) is not the user's to undo here.
            canGoBack = !entry.published && !entry.isMerge && !entry.isRoot && entry.undoes == null && id !in undone,
        )
    }
}

private fun problem(@StringRes text: Int) = StudioNotice(text, isProblem = true)

private fun StudioMessage.toNotice(): StudioNotice = when (this) {
    StudioMessage.GotLatest -> StudioNotice(R.string.studio_notice_got_latest, isProblem = false)
    StudioMessage.WentBack -> StudioNotice(R.string.studio_notice_went_back, isProblem = false)
    StudioMessage.CantGoBack -> problem(R.string.studio_notice_cant_go_back)
}

private fun problemFor(reason: FailureReason): StudioPanel.Problem = when (reason) {
    is FailureReason.PreviewCrashed ->
        StudioPanel.Problem(R.string.studio_problem_crashed_title, R.string.studio_problem_crashed_message, canFix = true)
    is FailureReason.PreviewHung ->
        StudioPanel.Problem(R.string.studio_problem_hung_title, R.string.studio_problem_crashed_message, canFix = true)
    is FailureReason.ValidationFailed ->
        StudioPanel.Problem(R.string.studio_problem_invalid_title, R.string.studio_problem_invalid_message, canFix = true)
    is FailureReason.AgentFailed ->
        StudioPanel.Problem(R.string.studio_problem_agent_title, R.string.studio_problem_agent_message, canFix = true)
    is FailureReason.SecretsDetected ->
        StudioPanel.Problem(R.string.studio_problem_secret_title, R.string.studio_problem_secret_message, canFix = true)
    is FailureReason.GitFailed ->
        StudioPanel.Problem(R.string.studio_problem_save_title, R.string.studio_problem_save_message, canFix = false)
    is FailureReason.ApiKeyNeeded -> if (reason.rejected) {
        StudioPanel.Problem(R.string.studio_problem_key_rejected_title, R.string.studio_problem_key_rejected_message, canFix = true, needsKey = true)
    } else {
        StudioPanel.Problem(R.string.studio_problem_key_title, R.string.studio_problem_key_message, canFix = true, needsKey = true)
    }
    is FailureReason.BuildFailed, is FailureReason.Unexpected ->
        StudioPanel.Problem(R.string.studio_problem_other_title, R.string.studio_problem_crashed_message, canFix = true)
}

private fun PreviewStatus.toAppStatus(): AppStatus = when (this) {
    PreviewStatus.Idle, PreviewStatus.Starting -> AppStatus.Starting
    is PreviewStatus.Running -> AppStatus.Running
    is PreviewStatus.Stopped -> AppStatus.Stopped
}

private fun VoiceError.toNotice(): Int = when (this) {
    VoiceError.MissingPermission -> R.string.studio_notice_mic_denied
    VoiceError.NoSpeech, VoiceError.NoMatch -> R.string.studio_notice_voice_no_match
    VoiceError.Network -> R.string.studio_notice_voice_offline
    VoiceError.Unavailable, VoiceError.LanguageUnsupported -> R.string.studio_notice_voice_unavailable
    VoiceError.Busy, VoiceError.Audio, VoiceError.Unknown -> R.string.studio_notice_voice_failed
}

private fun ByteArray.toImageBitmap(): ImageBitmap? = BitmapFactory.decodeByteArray(this, 0, size)?.asImageBitmap()
