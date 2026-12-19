package com.shroudlabs.shroud.feature.projects.create

import androidx.annotation.StringRes
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shroudlabs.shroud.core.data.ConnectivityMonitor
import com.shroudlabs.shroud.core.data.ProjectRepository
import com.shroudlabs.shroud.core.domain.Project
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.ProjectStatus
import com.shroudlabs.shroud.engine.workspace.NewProjectSpec
import com.shroudlabs.shroud.engine.workspace.SpecProblem
import com.shroudlabs.shroud.feature.projects.R
import java.text.Normalizer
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

class CreateProjectViewModel(
    private val resumeId: ProjectId?,
    private val creator: ProjectCreator,
    private val projects: ProjectRepository,
    connectivity: ConnectivityMonitor,
) : ViewModel(), CreateProjectContract {
    private val appNameField = TextFieldState()
    private val packageField = TextFieldState()
    private val repoField = TextFieldState()
    private val showErrors = MutableStateFlow(false)
    private var autoRepoName = ""
    private val phase = MutableStateFlow<Phase>(if (resumeId == null) Phase.Editing(null) else Phase.Loading)
    private var pending: Project? = null

    private val _events = MutableSharedFlow<CreateProjectUiEvent>()
    val events: SharedFlow<CreateProjectUiEvent> = _events.asSharedFlow()

    private val fieldText = combine(
        snapshotFlow { appNameField.text.toString() },
        snapshotFlow { packageField.text.toString() },
        snapshotFlow { repoField.text.toString() },
    ) { appName, packageName, repoName -> FormInput(appName, packageName, repoName, showErrors = false) }

    private val input = combine(fieldText, showErrors) { fields, show -> fields.copy(showErrors = show) }

    val uiState: StateFlow<CreateProjectUiState> = combine(
        input,
        phase,
        connectivity.isOnline.onStart { emit(true) },
    ) { form, current, online -> current.toUiState(form, online) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CreateProjectUiState.Loading)

    init {
        viewModelScope.launch {
            // The GitHub name follows the app name until the user types their own.
            snapshotFlow { appNameField.text.toString() }.collect { appName ->
                if (repoField.text.toString() == autoRepoName) {
                    autoRepoName = repoNameFor(appName)
                    repoField.setTextAndPlaceCursorAtEnd(autoRepoName)
                }
            }
        }
        viewModelScope.launch {
            fieldText.drop(1).collect { clearFailure() }
        }
        if (resumeId != null) {
            viewModelScope.launch {
                val project = projects.get(resumeId)
                if (project == null || project.status != ProjectStatus.SettingUp) {
                    _events.emit(CreateProjectUiEvent.Close)
                } else {
                    pending = project
                    finish(project)
                }
            }
        }
    }

    override fun onCreate() {
        if (phase.value !is Phase.Editing) return
        val spec = NewProjectSpec(
            appName = appNameField.text.toString().trim(),
            packageName = packageField.text.toString().trim(),
            repoName = repoField.text.toString().trim(),
        )
        showErrors.value = true
        if (spec.problems().isNotEmpty()) return
        viewModelScope.launch {
            phase.value = Phase.Working(null)
            when (val outcome = creator.create(spec) { phase.value = Phase.Working(it) }) {
                is CreateOutcome.Created -> _events.emit(CreateProjectUiEvent.Created(outcome.project.id))
                is CreateOutcome.Failed -> {
                    pending = outcome.project
                    phase.value = if (outcome.project != null) Phase.Failed(outcome.failure) else Phase.Editing(outcome.failure)
                }
            }
        }
    }

    override fun onRetry() {
        val project = pending ?: return
        if (phase.value !is Phase.Failed) return
        viewModelScope.launch { finish(project) }
    }

    override fun onBack() {
        if (phase.value is Phase.Working) return
        viewModelScope.launch { _events.emit(CreateProjectUiEvent.Close) }
    }

    private suspend fun finish(project: Project) {
        phase.value = Phase.Working(null)
        when (val outcome = creator.finish(project) { phase.value = Phase.Working(it) }) {
            is CreateOutcome.Created -> _events.emit(CreateProjectUiEvent.Created(outcome.project.id))
            is CreateOutcome.Failed -> phase.value = Phase.Failed(outcome.failure)
        }
    }

    private fun clearFailure() {
        phase.update { if (it is Phase.Editing) Phase.Editing(null) else it }
    }

    private data class FormInput(
        val appName: String,
        val packageName: String,
        val repoName: String,
        val showErrors: Boolean,
    )

    private sealed interface Phase {
        data object Loading : Phase
        data class Editing(val failure: CreateFailure?) : Phase
        data class Working(val step: CreateStep?) : Phase
        data class Failed(val failure: CreateFailure) : Phase
    }

    private fun Phase.toUiState(input: FormInput, online: Boolean): CreateProjectUiState = when (this) {
        Phase.Loading -> CreateProjectUiState.Loading
        is Phase.Working -> {
            val current = step ?: CreateStep.entries.first()
            CreateProjectUiState.Working(current.label, current.ordinal + 1, CreateStep.entries.size)
        }
        is Phase.Failed -> CreateProjectUiState.Failed(failure.message)
        is Phase.Editing -> {
            val problems = if (input.showErrors) {
                NewProjectSpec(input.appName.trim(), input.packageName.trim(), input.repoName.trim()).problems()
            } else {
                emptySet()
            }
            CreateProjectUiState.Form(
                appName = appNameField,
                packageName = packageField,
                repoName = repoField,
                repoOwner = ProjectCreator.GENERATED_REPO_OWNER,
                appNameError = problems.appNameError(),
                packageNameError = R.string.create_error_package.takeIf { SpecProblem.PackageNameInvalid in problems },
                repoNameError = when {
                    SpecProblem.RepoNameInvalid in problems -> R.string.create_error_repo
                    failure == CreateFailure.NameTaken -> R.string.create_error_repo_taken
                    else -> null
                },
                failureMessage = failure?.takeUnless { it == CreateFailure.NameTaken || it is CreateFailure.InvalidSpec }?.message,
                isOnline = online,
            )
        }
    }

    companion object {
        /** GitHub-safe default derived from the app name; the user can still edit it. */
        fun repoNameFor(appName: String): String = Normalizer.normalize(appName, Normalizer.Form.NFD)
            .replace(COMBINING_MARKS, "")
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(MAX_REPO_NAME)
            .trimEnd('-')

        private const val MAX_REPO_NAME = 100
        private val COMBINING_MARKS = Regex("\\p{Mn}+")
    }
}

private fun Set<SpecProblem>.appNameError(): Int? = when {
    SpecProblem.AppNameBlank in this -> R.string.create_error_app_name_blank
    SpecProblem.AppNameTooLong in this -> R.string.create_error_app_name_too_long
    SpecProblem.AppNameInvalid in this -> R.string.create_error_app_name_invalid
    else -> null
}

private val CreateStep.label: Int
    @StringRes get() = when (this) {
        CreateStep.CheckingName -> R.string.create_step_checking_name
        CreateStep.DownloadingTemplate -> R.string.create_step_downloading
        CreateStep.PreparingApp -> R.string.create_step_preparing
        CreateStep.CreatingRepo -> R.string.create_step_creating_repo
        CreateStep.Uploading -> R.string.create_step_uploading
        CreateStep.Protecting -> R.string.create_step_protecting
    }

internal val CreateFailure.message: Int
    @StringRes get() = when (this) {
        CreateFailure.Offline -> R.string.failure_offline
        CreateFailure.GitHubNotConnected -> R.string.failure_github_not_connected
        CreateFailure.NameTaken -> R.string.create_error_repo_taken
        is CreateFailure.InvalidSpec -> R.string.failure_unexpected
        CreateFailure.TemplateProblem -> R.string.failure_template
        CreateFailure.GitHubRefused -> R.string.failure_github_refused
        CreateFailure.Unexpected -> R.string.failure_unexpected
    }
