package com.shroudlabs.shroud.feature.publish

import co.touchlab.kermit.Logger
import com.shroudlabs.shroud.core.data.ProjectRepository
import com.shroudlabs.shroud.core.domain.BuildRun
import com.shroudlabs.shroud.core.domain.BuildStatus
import com.shroudlabs.shroud.core.domain.Project
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.RepoRef
import com.shroudlabs.shroud.engine.github.GitHubActions
import com.shroudlabs.shroud.engine.github.GitHubError
import com.shroudlabs.shroud.engine.github.GitHubResult
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Create APK for apps connected to GitHub: starts the repo's `ci.yml` by hand on the default
 * branch (the published version) and links its `android-apk` artifact. The on-phone builder is P6.
 */
class CiApkBuilder(
    private val projects: ProjectRepository,
    private val access: RepoAccess,
    private val actions: GitHubActions,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val timings: PublishTimings = PublishTimings(),
) {
    private val log = Logger.withTag("CiApkBuilder")
    private val runs = MutableStateFlow<Map<ProjectId, ApkRun>>(emptyMap())
    private val jobs = mutableMapOf<ProjectId, Job>()

    fun run(id: ProjectId): Flow<ApkRun> = runs.map { it[id] ?: ApkRun.Idle }.distinctUntilChanged()

    fun build(id: ProjectId) {
        if (jobs[id]?.isActive == true) return
        set(id, ApkRun.Working(ApkStep.Starting))
        jobs[id] = scope.launch {
            val result = try {
                val project = projects.get(id)
                if (project == null) ApkRun.Failed(PublishProblem.Unexpected) else build(project)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.e(e) { "APK build failed" }
                ApkRun.Failed(PublishProblem.Unexpected)
            }
            set(id, result)
        }
    }

    private suspend fun build(project: Project): ApkRun {
        val repo = project.repo ?: return ApkRun.Failed(PublishProblem.NotConnected)
        (access.check(repo) as? RepoAccess.Result.Denied)?.let { return ApkRun.Failed(it.problem) }
        // GitHub's clock and the phone's differ a little; a run started just before is still ours.
        val since = clock.now() - CLOCK_SKEW
        when (val dispatched = actions.dispatch(repo, project.defaultBranch)) {
            is GitHubResult.Ok -> Unit
            is GitHubResult.Failed -> return ApkRun.Failed(
                // 404: no ci.yml on the default branch; 422: it has no workflow_dispatch trigger.
                if (dispatched.error == GitHubError.NotFound || dispatched.error == GitHubError.Invalid) {
                    PublishProblem.NoApkBuild
                } else {
                    dispatched.error.toProblem()
                },
            )
        }
        val started = findRun(repo, project.defaultBranch, since) ?: return ApkRun.Failed(PublishProblem.NoChecks)
        set(project.id, ApkRun.Working(ApkStep.Building, started.url))

        var finished: BuildRun? = null
        actions.watchRun(repo, started.id, timings.pollInterval).collect { result ->
            when (result) {
                is GitHubResult.Ok -> if (result.value.status.isFinished) finished = result.value
                is GitHubResult.Failed -> log.w { "Polling the APK run: ${result.error}" }
            }
        }
        val run = finished ?: return ApkRun.Failed(PublishProblem.GitHubBusy, started.url)
        if (run.status != BuildStatus.Succeeded) return ApkRun.Failed(PublishProblem.ChecksFailed, run.url)

        set(project.id, ApkRun.Working(ApkStep.Collecting, run.url))
        return when (val artifacts = actions.artifacts(repo, run.id)) {
            is GitHubResult.Failed -> ApkRun.Failed(artifacts.error.toProblem(), run.url)
            is GitHubResult.Ok -> {
                val apk = artifacts.value.firstOrNull { it.name == GitHubActions.APK_ARTIFACT && !it.expired }
                if (apk == null) ApkRun.Failed(PublishProblem.NoApkBuild, run.url) else ApkRun.Ready(apk.url)
            }
        }
    }

    private suspend fun findRun(repo: RepoRef, branch: String, since: Instant): BuildRun? {
        val deadline = clock.now() + timings.checksStartTimeout
        while (clock.now() < deadline) {
            val found = actions.dispatchedRun(repo, branch, since)
            if (found is GitHubResult.Ok && found.value != null) return found.value
            delay(FIND_INTERVAL)
        }
        return null
    }

    private fun set(id: ProjectId, run: ApkRun) {
        runs.update { it + (id to run) }
    }

    private companion object {
        val CLOCK_SKEW = 30.seconds
        val FIND_INTERVAL = 5.seconds
    }
}
