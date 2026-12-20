package com.shroudlabs.shroud.feature.projects.create

import androidx.annotation.StringRes
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shroudlabs.shroud.core.data.ConnectivityMonitor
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
    private val creator: ProjectCreator,
    connectivity: ConnectivityMonitor,
) : ViewModel(), CreateProjectContract {
    private val appNameField = TextFieldState()
    private val packageField = TextFieldState()
    private val showErrors = MutableStateFlow(false)
    private val phase = MutableStateFlow<Phase>(Phase.Editing(null))

    private val _events = MutableSharedFlow<CreateProjectUiEvent>()
    val events: SharedFlow<CreateProjectUiEvent> = _events.asSharedFlow()

    private val fieldText = combine(
        snapshotFlow { appNameField.text.toString() },
        snapshotFlow { packageField.text.toString() },
    ) { appName, packageName -> FormInput(appName, packageName, showErrors = false) }

    private val input = combine(fieldText, showErrors) { fields, show -> fields.copy(showErrors = show) }

    val uiState: StateFlow<CreateProjectUiState> = combine(
        input,
        phase,
        connectivity.isOnline.onStart { emit(true) },
    ) { form, current, online -> current.toUiState(form, online) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Phase.Editing(null).toUiState(FormInput("", "", false), true))

    init {
        viewModelScope.launch {
            fieldText.drop(1).collect { clearFailure() }
        }
    }

    override fun onCreate() {
        if (phase.value !is Phase.Editing) return
        val appName = appNameField.text.toString().trim()
        val spec = NewProjectSpec(
            appName = appName,
            packageName = packageField.text.toString().trim(),
            repoName = projectNameFor(appName),
        )
        showErrors.value = true
        if (spec.problems().isNotEmpty()) return
        viewModelScope.launch {
            phase.value = Phase.Working(null)
            when (val outcome = creator.create(spec) { phase.value = Phase.Working(it) }) {
                is CreateOutcome.Created -> _events.emit(CreateProjectUiEvent.Created(outcome.project.id))
                is CreateOutcome.Failed -> phase.value = Phase.Editing(outcome.failure)
            }
        }
    }

    override fun onBack() {
        if (phase.value is Phase.Working) return
        viewModelScope.launch { _events.emit(CreateProjectUiEvent.Close) }
    }

    private fun clearFailure() {
        phase.update { if (it is Phase.Editing) Phase.Editing(null) else it }
    }

    private data class FormInput(
        val appName: String,
        val packageName: String,
        val showErrors: Boolean,
    )

    private sealed interface Phase {
        data class Editing(val failure: CreateFailure?) : Phase
        data class Working(val step: CreateStep?) : Phase
    }

    private fun Phase.toUiState(input: FormInput, online: Boolean): CreateProjectUiState = when (this) {
        is Phase.Working -> {
            val current = step ?: CreateStep.entries.first()
            CreateProjectUiState.Working(current.label, current.ordinal + 1, CreateStep.entries.size)
        }
        is Phase.Editing -> {
            val appName = input.appName.trim()
            val problems = if (input.showErrors) {
                NewProjectSpec(appName, input.packageName.trim(), projectNameFor(appName)).problems()
            } else {
                emptySet()
            }
            CreateProjectUiState.Form(
                appName = appNameField,
                packageName = packageField,
                appNameError = problems.appNameError(),
                packageNameError = R.string.create_error_package.takeIf { SpecProblem.PackageNameInvalid in problems },
                failureMessage = failure?.takeUnless { it is CreateFailure.InvalidSpec }?.message,
                isOnline = online,
            )
        }
    }

    companion object {
        /** Gradle's root project name, derived from the app name and also safe as a GitHub repo name. */
        fun projectNameFor(appName: String): String = repoNameFor(appName).ifEmpty { FALLBACK_PROJECT_NAME }

        fun repoNameFor(appName: String): String = Normalizer.normalize(appName, Normalizer.Form.NFD)
            .replace(COMBINING_MARKS, "")
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(MAX_REPO_NAME)
            .trimEnd('-')

        private const val MAX_REPO_NAME = 100
        private const val FALLBACK_PROJECT_NAME = "app"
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
        CreateStep.DownloadingTemplate -> R.string.create_step_downloading
        CreateStep.PreparingApp -> R.string.create_step_preparing
    }

internal val CreateFailure.message: Int
    @StringRes get() = when (this) {
        CreateFailure.Offline -> R.string.failure_offline
        is CreateFailure.InvalidSpec -> R.string.failure_unexpected
        CreateFailure.TemplateProblem -> R.string.failure_template
        CreateFailure.Unexpected -> R.string.failure_unexpected
    }
