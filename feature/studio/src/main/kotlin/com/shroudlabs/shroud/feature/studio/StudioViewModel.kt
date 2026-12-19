package com.shroudlabs.shroud.feature.studio

import android.graphics.BitmapFactory
import android.view.SurfaceView
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shroudlabs.shroud.core.data.ProjectRepository
import com.shroudlabs.shroud.core.domain.FailureReason
import com.shroudlabs.shroud.core.domain.InputMode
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private class Pipeline(val state: PipelineState, val progress: String?, val review: ReviewImages?)

private class ReviewImages(val before: ImageBitmap?, val after: ImageBitmap?)

class StudioViewModel(
    private val projectId: ProjectId,
    private val coordinator: StudioCoordinator,
    private val preview: CompiledPreview,
    private val voice: VoiceRecognizer,
    projects: ProjectRepository,
) : ViewModel(), StudioContract {
    private data class Input(
        val draft: String = "",
        val fromVoice: Boolean = false,
        val selecting: Boolean = false,
        val selection: String? = null,
        val notice: Int? = null,
    )

    private val input = MutableStateFlow(Input())
    private val _events = MutableSharedFlow<StudioUiEvent>()
    val events: SharedFlow<StudioUiEvent> = _events.asSharedFlow()

    private val reviewImages = coordinator.review
        .map { review -> review?.let { ReviewImages(it.before?.toImageBitmap(), it.after?.toImageBitmap()) } }
        .flowOn(Dispatchers.Default)

    private val pipeline = combine(coordinator.state, coordinator.progress, reviewImages, ::Pipeline)

    private val projectName = projects.projects.map { list -> list.firstOrNull { it.id == projectId }?.name.orEmpty() }

    val uiState: StateFlow<StudioUiState> =
        combine(projectName, pipeline, preview.status, input) { name, pipeline, status, input ->
            StudioUiState.Loaded(
                projectName = name,
                app = status.toAppStatus(),
                panel = panelFor(pipeline),
                draft = input.draft,
                selecting = input.selecting,
                selection = input.selection,
                notice = input.notice,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StudioUiState.Loading)

    init {
        coordinator.open()
        viewModelScope.launch {
            preview.selections.collect { hit -> input.update { it.copy(selection = hit?.shroudId) } }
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
        if (granted) startListening() else input.update { it.copy(notice = R.string.studio_notice_mic_denied) }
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

    override fun onDismissNotice() {
        input.update { it.copy(notice = null) }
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
                    input.update { it.copy(notice = R.string.studio_notice_voice_no_match) }
                } else {
                    // Shown for editing before it is sent: speech recognition gets words wrong.
                    input.update { it.copy(draft = result.text, fromVoice = true) }
                }
                is VoiceEvent.Failed -> input.update { it.copy(notice = result.error.toNotice()) }
                else -> Unit
            }
        }
    }
}

private fun panelFor(pipeline: Pipeline): StudioPanel = when (val state = pipeline.state) {
    PipelineState.Idle -> StudioPanel.Ready(saved = false)
    is PipelineState.Synced -> StudioPanel.Ready(saved = true)
    is PipelineState.Listening -> StudioPanel.Listening(state.transcript)
    is PipelineState.Understanding ->
        StudioPanel.Working(state.request.instruction, R.string.studio_step_understanding, pipeline.progress)
    is PipelineState.Editing -> StudioPanel.Working(state.request.instruction, R.string.studio_step_editing, pipeline.progress)
    is PipelineState.Validating -> StudioPanel.Working(state.request.instruction, R.string.studio_step_checking, null)
    is PipelineState.FixLoop -> StudioPanel.Working(state.request.instruction, R.string.studio_step_fixing, null)
    is PipelineState.Previewing -> StudioPanel.Working(state.changeSet.summary, R.string.studio_step_starting, null)
    is PipelineState.AwaitingApproval ->
        StudioPanel.Review(state.changeSet.summary, pipeline.review?.before, pipeline.review?.after)
    is PipelineState.Committing -> StudioPanel.Working(state.changeSet.summary, R.string.studio_step_saving, null)
    is PipelineState.Failed -> problemFor(state.reason)
    // Publishing, conflicts and the offline queue arrive with P3/P5 and phase 6.
    is PipelineState.Pushing, is PipelineState.Conflict, is PipelineState.OfflineQueued -> StudioPanel.Ready(saved = false)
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
