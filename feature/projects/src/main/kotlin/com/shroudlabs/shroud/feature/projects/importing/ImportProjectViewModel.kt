package com.shroudlabs.shroud.feature.projects.importing

import androidx.annotation.StringRes
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shroudlabs.shroud.core.data.ConnectivityMonitor
import com.shroudlabs.shroud.engine.libraries.Blocker
import com.shroudlabs.shroud.feature.projects.R
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class ImportProjectViewModel(
    private val importer: ProjectImporter,
    connectivity: ConnectivityMonitor,
) : ViewModel(), ImportProjectContract {
    private val linkField = TextFieldState()
    private val link = snapshotFlow { linkField.text.toString() }
    private val phase = MutableStateFlow<Phase>(Phase.Editing(null))

    private val _events = MutableSharedFlow<ImportProjectUiEvent>()
    val events: SharedFlow<ImportProjectUiEvent> = _events.asSharedFlow()

    val uiState: StateFlow<ImportProjectUiState> = combine(
        link,
        phase,
        connectivity.isOnline.onStart { emit(true) },
    ) { text, current, online ->
        when (current) {
            is Phase.Editing -> ImportProjectUiState.Form(linkField, current.failure?.message, online, text.isNotBlank())
            is Phase.Working -> ImportProjectUiState.Working(current.step.label)
            is Phase.Checked -> current.checked.toReport()
        }
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        ImportProjectUiState.Form(linkField, error = null, isOnline = true, canCheck = false),
    )

    init {
        viewModelScope.launch {
            link.drop(1).collect { phase.update { if (it is Phase.Editing) Phase.Editing(null) else it } }
        }
    }

    override fun onCheck() {
        if (phase.value !is Phase.Editing) return
        viewModelScope.launch {
            phase.value = Phase.Working(ImportStep.FindingRepo)
            phase.value = when (val outcome = importer.check(linkField.text.toString()) { phase.value = Phase.Working(it) }) {
                is ImportOutcome.Checked -> Phase.Checked(outcome)
                is ImportOutcome.Failed -> Phase.Editing(outcome.failure)
            }
        }
    }

    override fun onAdd() {
        val checked = (phase.value as? Phase.Checked)?.checked ?: return
        if (!checked.report.isSupported) return
        viewModelScope.launch {
            importer.add(checked.project)
            _events.emit(ImportProjectUiEvent.Added(checked.project.id))
        }
    }

    override fun onBack() {
        when (val current = phase.value) {
            is Phase.Working -> Unit
            is Phase.Checked -> viewModelScope.launch {
                importer.discard(current.checked.project)
                phase.value = Phase.Editing(null)
            }
            is Phase.Editing -> viewModelScope.launch { _events.emit(ImportProjectUiEvent.Close) }
        }
    }

    private sealed interface Phase {
        data class Editing(val failure: ImportFailure?) : Phase
        data class Working(val step: ImportStep) : Phase
        data class Checked(val checked: ImportOutcome.Checked) : Phase
    }
}

private fun ImportOutcome.Checked.toReport(): ImportProjectUiState.Report {
    val shape = report.shape
    val blockers = report.blockers
    return ImportProjectUiState.Report(
        repoFullName = project.repo?.fullName.orEmpty(),
        isSupported = report.isSupported,
        canRun = report.canRun,
        checks = listOf(
            ReportCheck(R.string.import_check_kmp, shape.isKotlinMultiplatform),
            ReportCheck(R.string.import_check_compose, shape.usesComposeMultiplatform),
            ReportCheck(R.string.import_check_android, shape.targetsAndroid),
            ReportCheck(R.string.import_check_ios, shape.targetsIos),
            ReportCheck(R.string.import_check_entry, report.entryFound),
            ReportCheck(
                R.string.import_check_libraries,
                blockers.none {
                    it is Blocker.NewerLibraries || it is Blocker.LibrariesNotFound || it is Blocker.LibrariesDownloadFailed
                },
            ),
        ),
        problems = if (report.isSupported) blockers.map { it.toProblem() } else emptyList(),
    )
}

private fun Blocker.toProblem(): ReportProblem = when (this) {
    Blocker.NoEntry -> ReportProblem(R.string.import_problem_no_entry)
    Blocker.KoinStartedOutsideApp -> ReportProblem(R.string.import_problem_koin)
    is Blocker.NewerKotlin -> ReportProblem(R.string.import_problem_newer_kotlin, listOf(requested, platform))
    is Blocker.NewerLibraries -> ReportProblem(R.string.import_problem_newer_libraries, listOf(libraries.joinToString()))
    Blocker.AnnotationProcessing -> ReportProblem(R.string.import_problem_annotation_processing)
    Blocker.NativeCode -> ReportProblem(R.string.import_problem_native_code)
    is Blocker.LibrariesNotFound -> ReportProblem(R.string.import_problem_libraries_not_found, listOf(libraries.joinToString()))
    Blocker.LibrariesDownloadFailed -> ReportProblem(R.string.import_problem_libraries_download_failed)
}

private val ImportStep.label: Int
    @StringRes get() = when (this) {
        ImportStep.FindingRepo -> R.string.import_step_finding
        ImportStep.Downloading -> R.string.import_step_downloading
        ImportStep.Checking -> R.string.import_step_checking
    }

private val ImportFailure.message: Int
    @StringRes get() = when (this) {
        ImportFailure.InvalidLink -> R.string.import_error_link
        ImportFailure.NotFound -> R.string.import_error_not_found
        ImportFailure.AlreadyAdded -> R.string.import_error_already_added
        ImportFailure.Offline -> R.string.failure_offline
        ImportFailure.GitHubRefused -> R.string.failure_github_refused
        ImportFailure.Unexpected -> R.string.failure_unexpected
    }
