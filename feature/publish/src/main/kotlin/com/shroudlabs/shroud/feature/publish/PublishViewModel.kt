package com.shroudlabs.shroud.feature.publish

import androidx.annotation.StringRes
import androidx.compose.foundation.text.input.TextFieldState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shroudlabs.shroud.core.data.ConnectivityMonitor
import com.shroudlabs.shroud.core.data.ProjectRepository
import com.shroudlabs.shroud.core.domain.Project
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.engine.apk.ApkBuildStep
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class PublishViewModel(
    private val projectId: ProjectId,
    private val projects: ProjectRepository,
    private val connector: RepoConnector,
    private val publisher: Publisher,
    private val apkBuilder: CiApkBuilder,
    private val phoneApkBuilder: PhoneApkBuilder,
    private val access: RepoAccess,
    connectivity: ConnectivityMonitor,
) : ViewModel(), PublishContract {
    private val linkField = TextFieldState()
    private val connect = MutableStateFlow(ConnectInput(isChecking = false, problem = null))
    private val available = MutableStateFlow<Boolean?>(null)

    private val _events = MutableSharedFlow<PublishUiEvent>()
    val events: SharedFlow<PublishUiEvent> = _events.asSharedFlow()

    val uiState: StateFlow<PublishUiState> = combine(
        projects.projects.map { list -> list.firstOrNull { it.id == projectId } },
        combine(publisher.run(projectId), apkBuilder.run(projectId), phoneApkBuilder.run(projectId), ::Runs),
        connect,
        available,
        connectivity.isOnline.onStart { emit(true) },
    ) { project, runs, input, canPublish, online ->
        when {
            canPublish == null -> PublishUiState.Loading
            project == null -> PublishUiState.Missing
            else -> loaded(project, runs, input, canPublish, online)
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

    override fun onBuildOnPhone() {
        phoneApkBuilder.build(projectId)
    }

    override fun onOpenBuiltApp() {
        phoneApkBuilder.open(projectId)
    }

    override fun onOpenLink(url: String) {
        viewModelScope.launch { _events.emit(PublishUiEvent.OpenLink(url)) }
    }

    override fun onDone() {
        publisher.clear(projectId)
        viewModelScope.launch { _events.emit(PublishUiEvent.Close) }
    }

    override fun onCancelQueued() {
        publisher.cancelQueued(projectId)
    }

    private fun loaded(
        project: Project,
        runs: Runs,
        input: ConnectInput,
        canPublish: Boolean,
        online: Boolean,
    ) = PublishUiState.Loaded(
        projectName = project.name,
        repoFullName = project.repo?.fullName,
        github = when {
            !canPublish -> GitHubCard.Unavailable
            project.repo == null -> GitHubCard.Connect(linkField, input.isChecking, input.problem?.message)
            else -> runs.publish.toCard(online)
        },
        phoneApk = runs.phoneApk.toCard(),
        apk = when {
            !canPublish -> ApkCard.Unavailable
            project.repo == null -> ApkCard.NeedsGitHub
            else -> runs.apk.toCard()
        },
    )

    private data class Runs(
        val publish: PublishRun,
        val apk: ApkRun,
        val phoneApk: PhoneApkRun,
    )

    private data class ConnectInput(
        val isChecking: Boolean,
        val problem: PublishProblem?,
    )
}

private fun PublishRun.toCard(online: Boolean): GitHubCard = when (this) {
    PublishRun.Idle -> GitHubCard.Ready(offline = !online)
    PublishRun.Queued -> GitHubCard.Queued
    is PublishRun.Working -> GitHubCard.Working(step.label, step.number, PublishStep.entries.size - 1, checksUrl)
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

private fun PhoneApkRun.toCard(): PhoneApkCard = when (this) {
    PhoneApkRun.Idle -> PhoneApkCard.Ready
    is PhoneApkRun.Building -> PhoneApkCard.Working(progress.step.label, progress.done, progress.total)
    PhoneApkRun.Installing -> PhoneApkCard.Working(R.string.publish_phone_step_installing, 0, 0)
    is PhoneApkRun.Installed -> PhoneApkCard.Installed
    is PhoneApkRun.Failed -> PhoneApkCard.Failed(problem.message)
}

private val ApkBuildStep.label: Int
    @StringRes get() = when (this) {
        ApkBuildStep.Preparing -> R.string.publish_phone_step_preparing
        ApkBuildStep.Compiling -> R.string.publish_phone_step_compiling
        ApkBuildStep.Resources -> R.string.publish_phone_step_resources
        ApkBuildStep.PlatformLibraries -> R.string.publish_phone_step_platform
        ApkBuildStep.Packaging -> R.string.publish_phone_step_packaging
        ApkBuildStep.Signing -> R.string.publish_phone_step_signing
    }

private val PhoneApkProblem.message: Int
    @StringRes get() = when (this) {
        PhoneApkProblem.AppDoesNotBuild -> R.string.publish_phone_problem_does_not_build
        PhoneApkProblem.UnsupportedDevice -> R.string.publish_phone_problem_unsupported
        PhoneApkProblem.LibrariesMissing -> R.string.publish_phone_problem_libraries
        PhoneApkProblem.Crashed -> R.string.publish_phone_problem_crashed
        PhoneApkProblem.Cancelled -> R.string.publish_phone_problem_cancelled
        PhoneApkProblem.Conflict -> R.string.publish_phone_problem_conflict
        PhoneApkProblem.NoSpace -> R.string.publish_phone_problem_space
        PhoneApkProblem.InstallFailed -> R.string.publish_phone_problem_install
    }

private val PublishStep.label: Int
    @StringRes get() = when (this) {
        PublishStep.CheckingAccess -> R.string.publish_step_access
        PublishStep.AddingChecks -> R.string.publish_step_checks
        PublishStep.Uploading -> R.string.publish_step_uploading
        PublishStep.OpeningRequest -> R.string.publish_step_request
        PublishStep.WaitingForChecks -> R.string.publish_step_waiting
        PublishStep.Merging -> R.string.publish_step_merging
        PublishStep.FixingChecks -> R.string.publish_step_fixing
    }

/** Fixing a red check is part of waiting for the checks, so it keeps that step's number. */
private val PublishStep.number: Int
    get() = if (this == PublishStep.FixingChecks) PublishStep.WaitingForChecks.ordinal + 1 else ordinal + 1

private val ApkStep.label: Int
    @StringRes get() = when (this) {
        ApkStep.Starting -> R.string.publish_apk_step_starting
        ApkStep.Building -> R.string.publish_apk_step_building
        ApkStep.Collecting -> R.string.publish_apk_step_collecting
    }

internal val PublishProblem.message: Int
    @StringRes get() = when (this) {
        PublishProblem.NotSignedIn -> R.string.publish_problem_not_signed_in
        PublishProblem.InvalidLink -> R.string.publish_problem_invalid_link
        PublishProblem.RepoNotFound -> R.string.publish_problem_not_found
        PublishProblem.AppNotInstalled -> R.string.publish_problem_not_installed
        PublishProblem.NoWriteAccess -> R.string.publish_problem_no_write_access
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
