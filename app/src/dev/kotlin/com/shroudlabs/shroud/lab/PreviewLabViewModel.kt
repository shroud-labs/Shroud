package com.shroudlabs.shroud.lab

import android.view.SurfaceView
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shroudlabs.shroud.core.domain.FailureReason
import com.shroudlabs.shroud.core.domain.PreviewLoadResult
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.engine.preview.CompiledPreview
import com.shroudlabs.shroud.engine.preview.PreviewStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

interface PreviewLabContract {
    fun onRun()

    fun onRestart()

    fun onSelectModeChange(enabled: Boolean)

    fun onSurfaceCreated(view: SurfaceView)

    fun onSurfaceReleased(view: SurfaceView)
}

sealed interface PreviewLabUiState {
    data object Loading : PreviewLabUiState

    /** [problem] and [crash] are technical text: this is a developer tool, not user-facing UI. */
    data class Loaded(
        val compiling: Boolean,
        val status: PreviewStatus,
        val problem: String?,
        val selecting: Boolean,
        val selection: String?,
    ) : PreviewLabUiState {
        val crash: String? get() = (status as? PreviewStatus.Stopped)?.reason?.let(::describe)
    }
}

/** Dev-only host for the compiled preview until Studio (P2) exists; driven by `PreviewDeviceTest`. */
class PreviewLabViewModel(
    private val projectId: ProjectId,
    private val preview: CompiledPreview,
) : ViewModel(), PreviewLabContract {
    private val compiling = MutableStateFlow(false)
    private val problem = MutableStateFlow<String?>(null)
    private val selecting = MutableStateFlow(false)
    private val selection = MutableStateFlow<String?>(null)

    val uiState: StateFlow<PreviewLabUiState> =
        combine(compiling, preview.status, problem, selecting, selection) { compiling, status, problem, selecting, selection ->
            PreviewLabUiState.Loaded(compiling, status, problem, selecting, selection)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PreviewLabUiState.Loading)

    init {
        viewModelScope.launch {
            preview.selections.collect { selection.value = it?.shroudId ?: NOTHING_SELECTED }
        }
        onRun()
    }

    override fun onRun() {
        viewModelScope.launch {
            compiling.value = true
            problem.value = null
            problem.value = when (val result = preview.load(projectId)) {
                PreviewLoadResult.Ready -> null
                is PreviewLoadResult.Invalid -> result.diagnostics.joinToString("\n") { d ->
                    d.range?.let { "${it.path}:${it.startLine}: ${d.message}" } ?: d.message
                }
                is PreviewLoadResult.Failed -> describe(result.reason)
            }
            compiling.value = false
        }
    }

    override fun onRestart() {
        viewModelScope.launch { preview.restart() }
    }

    override fun onSelectModeChange(enabled: Boolean) {
        selecting.value = enabled
        preview.setSelectMode(enabled)
    }

    override fun onSurfaceCreated(view: SurfaceView) {
        preview.attach(view)
    }

    override fun onSurfaceReleased(view: SurfaceView) {
        preview.detach(view)
    }

    override fun onCleared() {
        preview.close()
    }

    private companion object {
        const val NOTHING_SELECTED = "-"
    }
}

private fun describe(reason: FailureReason): String = when (reason) {
    is FailureReason.PreviewCrashed -> "Crashed: ${reason.detail.lines().take(MAX_LINES).joinToString("\n")}"
    is FailureReason.PreviewHung -> "Hung: ${reason.detail}"
    else -> reason.toString()
}

private const val MAX_LINES = 6
