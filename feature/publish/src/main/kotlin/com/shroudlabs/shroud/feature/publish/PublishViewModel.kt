package com.shroudlabs.shroud.feature.publish

import androidx.annotation.StringRes
import androidx.compose.foundation.text.input.TextFieldState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shroudlabs.shroud.core.data.ProjectRepository
import com.shroudlabs.shroud.core.domain.Project
import com.shroudlabs.shroud.core.domain.ProjectId
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class PublishViewModel(
    private val projectId: ProjectId,
    private val projects: ProjectRepository,
    private val connector: RepoConnector,
    private val publisher: Publisher,
    private val apkBuilder: CiApkBuilder,
    private val access: RepoAccess,
) : ViewModel(), PublishContract {
    private val linkField = TextFieldState()
    private val connect = MutableStateFlow(ConnectInput(isChecking = false, problem = null))
    private val available = MutableStateFlow<Boolean?>(null)

    private val _events = MutableSharedFlow<PublishUiEvent>()
    val events: SharedFlow<PublishUiEvent> = _events.asSharedFlow()

    val uiState: StateFlow<PublishUiState> = combine(
        projects.projects.map { list -> list.firstOrNull { it.id == projectId } },
        publisher.run(projectId),
        apkBuilder.run(projectId),
        connect,
        available,
    ) { project, publish, apk, input, canPublish ->
        when {
            canPublish == null -> PublishUiState.Loading
            project == null -> PublishUiState.Missing
            else -> loaded(project, publish, apk, input, canPublish)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PublishUiState.Loading)

    init {
        viewModelScope.launch { available.value = access.isAvailable() }
    }

    override fun onBack() {
        viewModelScope.launch { _events.emit(PublishUiEvent.Close) }
    }

    override fun onConnect() {
        if (connect.value.isChecking) return
        viewModelScope.launch {
            val project = projects.get(projectId) ?: return@launch
            connect.value = ConnectInput(isChecking = true, problem = null)
            when (val result = connector.connect(project, linkField.text.toString())) {
                is RepoConnector.Result.Connected -> {
                    connect.value = ConnectInput(isChecking = false, problem = null)
                    publisher.publish(projectId)
                }
                is RepoConnector.Result.Failed -> connect.value = ConnectInput(isChecking = false, problem = result.problem)
            }
        }
    }

    override fun onPublish() {
        publisher.publish(projectId)
    }

    override fun onCreateApk() {
        apkBuilder.build(projectId)
    }

    override fun onOpenLink(url: String) {
        viewModelScope.launch { _events.emit(PublishUiEvent.OpenLink(url)) }
    }

    override fun onDone() {
        publisher.clear(projectId)
        viewModelScope.launch { _events.emit(PublishUiEvent.Close) }
    }

    private fun loaded(
        project: Project,
        publish: PublishRun,
        apk: ApkRun,
        input: ConnectInput,
        canPublish: Boolean,
    ) = PublishUiState.Loaded(
        projectName = project.name,
        repoFullName = project.repo?.fullName,
        github = when {
            !canPublish -> GitHubCard.Unavailable
            project.repo == null -> GitHubCard.Connect(linkField, input.isChecking, input.problem?.message)
            else -> publish.toCard()
        },
        apk = when {
            !canPublish -> ApkCard.Unavailable
            project.repo == null -> ApkCard.NeedsGitHub
            else -> apk.toCard()
        },
    )

    private data class ConnectInput(
        val isChecking: Boolean,
        val problem: PublishProblem?,
    )
}

private fun PublishRun.toCard(): GitHubCard = when (this) {
    PublishRun.Idle -> GitHubCard.Ready
    is PublishRun.Working -> GitHubCard.Working(step.label, step.ordinal + 1, PublishStep.entries.size, checksUrl)
    is PublishRun.Published -> GitHubCard.Published(pullRequestUrl)
    is PublishRun.Failed -> GitHubCard.Failed(problem.message, checksUrl)
}

private fun ApkRun.toCard(): ApkCard = when (this) {
    ApkRun.Idle -> ApkCard.Ready
    is ApkRun.Working -> ApkCard.Working(step.label, runUrl)
    is ApkRun.Ready -> ApkCard.Done(downloadUrl)
    is ApkRun.Failed -> ApkCard.Failed(
        if (problem == PublishProblem.ChecksFailed) R.string.publish_apk_build_failed else problem.message,
        runUrl,
    )
}

private val PublishStep.label: Int
    @StringRes get() = when (this) {
        PublishStep.CheckingAccess -> R.string.publish_step_access
        PublishStep.AddingChecks -> R.string.publish_step_checks
        PublishStep.Uploading -> R.string.publish_step_uploading
        PublishStep.OpeningRequest -> R.string.publish_step_request
        PublishStep.WaitingForChecks -> R.string.publish_step_waiting
        PublishStep.Merging -> R.string.publish_step_merging
    }

private val ApkStep.label: Int
    @StringRes get() = when (this) {
        ApkStep.Starting -> R.string.publish_apk_step_starting
        ApkStep.Building -> R.string.publish_apk_step_building
        ApkStep.Collecting -> R.string.publish_apk_step_collecting
    }

internal val PublishProblem.message: Int
    @StringRes get() = when (this) {
        PublishProblem.NotAvailable -> R.string.publish_problem_not_available
        PublishProblem.InvalidLink -> R.string.publish_problem_invalid_link
        PublishProblem.RepoNotFound -> R.string.publish_problem_not_found
        PublishProblem.BotNotInvited -> R.string.publish_problem_not_invited
        PublishProblem.BotCannotPush -> R.string.publish_problem_cannot_push
        PublishProblem.RepoNotEmpty -> R.string.publish_problem_not_empty
        PublishProblem.RepoAlreadyUsed -> R.string.publish_problem_already_used
        PublishProblem.NotConnected -> R.string.publish_problem_not_connected
        PublishProblem.NothingToPublish -> R.string.publish_problem_nothing
        PublishProblem.ChangeInProgress -> R.string.publish_problem_change_in_progress
        PublishProblem.SomeoneElseChanged -> R.string.publish_problem_someone_else
        PublishProblem.Offline -> R.string.publish_problem_offline
        PublishProblem.GitHubBusy -> R.string.publish_problem_busy
        PublishProblem.ChecksFailed -> R.string.publish_problem_checks_failed
        PublishProblem.NoChecks -> R.string.publish_problem_no_checks
        PublishProblem.CouldNotMerge -> R.string.publish_problem_merge
        PublishProblem.NoApkBuild -> R.string.publish_problem_no_apk
        PublishProblem.Unexpected -> R.string.publish_problem_unexpected
    }
