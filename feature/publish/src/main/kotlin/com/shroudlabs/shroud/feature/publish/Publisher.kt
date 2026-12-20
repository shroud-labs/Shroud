package com.shroudlabs.shroud.feature.publish

import co.touchlab.kermit.Logger
import com.shroudlabs.shroud.core.data.ProjectRepository
import com.shroudlabs.shroud.core.domain.BuildRun
import com.shroudlabs.shroud.core.domain.BuildStatus
import com.shroudlabs.shroud.core.domain.CommitId
import com.shroudlabs.shroud.core.domain.CommitResult
import com.shroudlabs.shroud.core.domain.FetchResult
import com.shroudlabs.shroud.core.domain.GitRepository
import com.shroudlabs.shroud.core.domain.MergeState
import com.shroudlabs.shroud.core.domain.Project
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.PushResult
import com.shroudlabs.shroud.core.domain.RemoteFailure
import com.shroudlabs.shroud.core.domain.RemoteStatus
import com.shroudlabs.shroud.core.domain.RepoRef
import com.shroudlabs.shroud.core.domain.SESSION_SLUG
import com.shroudlabs.shroud.engine.github.GitHubActions
import com.shroudlabs.shroud.engine.github.GitHubError
import com.shroudlabs.shroud.engine.github.GitHubPullRequests
import com.shroudlabs.shroud.engine.github.GitHubRepos
import com.shroudlabs.shroud.engine.github.GitHubResult
import com.shroudlabs.shroud.engine.github.MergeResult
import com.shroudlabs.shroud.engine.github.PullRequest
import com.shroudlabs.shroud.engine.workspace.Workspace
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PublishTimings(
    val pollInterval: Duration = 15.seconds,
    /** How long GitHub may take to list the check run for a pushed commit. */
    val checksStartTimeout: Duration = 3.minutes,
    val mergeRetryDelay: Duration = 3.seconds,
    val mergeAttempts: Int = 5,
    /** Red check runs Shroud tries to fix by itself per publish before giving up (R4). */
    val ciFixAttempts: Int = 2,
)

/**
 * Publishes the session branch: adds build checks if the repo has none, pushes, opens or reuses
 * the pull request, waits for CI and squash-merges once it is green (ARCHITECTURE §3, §5).
 * Runs in [scope], which outlives the Publish screen, so leaving it doesn't stop a publish.
 * Offline or with GitHub busy, the publish goes into [queue] and runs again once the phone is
 * online, even after a process death (R2). Running again resumes: the push is a no-op and the
 * open pull request is found again. A red check run goes to [fixer], whose repair is pushed and
 * checked again, up to [PublishTimings.ciFixAttempts] times (R4).
 */
class Publisher(
    private val projects: ProjectRepository,
    private val git: GitRepository,
    private val workspace: Workspace,
    private val access: RepoAccess,
    private val repos: GitHubRepos,
    private val pulls: GitHubPullRequests,
    private val actions: GitHubActions,
    private val fixer: CiFixer,
    private val queue: PublishQueue,
    /** The user's GitHub login when signed in (P4), credited in the pull request. */
    private val signedInLogin: suspend () -> String?,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val timings: PublishTimings = PublishTimings(),
) {
    private val log = Logger.withTag("Publisher")
    private val runs = MutableStateFlow<Map<ProjectId, PublishRun>>(emptyMap())
    private val jobs = mutableMapOf<ProjectId, Job>()

    enum class QueuedOutcome { Done, TryLater }

    fun run(id: ProjectId): Flow<PublishRun> = combine(runs, queue.queued) { all, queued ->
        val run = all[id] ?: PublishRun.Idle
        // A running publish shows its steps; its final outcome shows once the queue lets go of it.
        val waiting = run == PublishRun.Idle || (run is PublishRun.Failed && run.problem in RETRY_FROM_QUEUE)
        if (id in queued && waiting) PublishRun.Queued else run
    }.distinctUntilChanged()

    fun publish(id: ProjectId) {
        start(id)
    }

    /** Called by the queue's worker: runs the publish (or joins the one running) and says whether to retry. */
    suspend fun publishQueued(id: ProjectId): QueuedOutcome {
        start(id).join()
        val result = runs.value[id]
        return if (result is PublishRun.Failed && result.problem in RETRY_FROM_QUEUE) QueuedOutcome.TryLater else QueuedOutcome.Done
    }

    /** Drops a waiting publish; one already running finishes. */
    fun cancelQueued(id: ProjectId) {
        queue.cancel(id)
        clear(id)
    }

    /** Forgets a finished run, e.g. after the user saw "Published". */
    fun clear(id: ProjectId) {
        if (synchronized(jobs) { jobs[id]?.isActive } == true) return
        runs.update { it - id }
    }

    // The UI calls this on the main thread, the queue's worker on its own.
    private fun start(id: ProjectId): Job = synchronized(jobs) {
        jobs[id]?.takeIf { it.isActive } ?: launchPublish(id).also { jobs[id] = it }
    }

    private fun launchPublish(id: ProjectId): Job {
        set(id, PublishRun.Working(PublishStep.CheckingAccess))
        return scope.launch {
            val result = try {
                val project = projects.get(id)
                if (project == null) PublishRun.Failed(PublishProblem.Unexpected) else publish(project)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.e(e) { "Publishing failed" }
                PublishRun.Failed(PublishProblem.Unexpected)
            }
            log.i { "Publish of ${id.value} ended: $result" }
            // Ignored while the queue's worker runs this publish: it retries by itself.
            if (result is PublishRun.Failed && result.problem in QUEUE_ON) queue.enqueue(id)
            set(id, result)
        }
    }

    private suspend fun publish(project: Project): PublishRun {
        val repo = project.repo ?: return PublishRun.Failed(PublishProblem.NotConnected)
        val id = project.id
        when (val checked = access.check(repo)) {
            is RepoAccess.Result.Granted -> Unit
            is RepoAccess.Result.Denied -> return PublishRun.Failed(checked.problem)
        }

        // Committing the checks stages everything, so an unsaved change from Studio must not be there.
        if (git.diff(id, 1).isNotEmpty()) return PublishRun.Failed(PublishProblem.ChangeInProgress)
        set(id, PublishRun.Working(PublishStep.AddingChecks))
        addChecksIfMissing(id)?.let { return it }
        val branch = git.currentBranch(id) ?: return PublishRun.Failed(PublishProblem.Unexpected)
        if (branch == project.defaultBranch) return PublishRun.Failed(PublishProblem.Unexpected)
        when (val fetched = git.fetch(id)) {
            is FetchResult.Failed -> return PublishRun.Failed(fetched.reason.toProblem())
            is FetchResult.Fetched -> Unit
        }
        val emptyRepo = when (val commits = repos.hasCommits(repo)) {
            is GitHubResult.Ok -> !commits.value
            is GitHubResult.Failed -> return PublishRun.Failed(commits.error.toProblem())
        }
        if (!emptyRepo) unpublishable(id, branch)?.let { return it }

        set(id, PublishRun.Working(PublishStep.Uploading))
        if (emptyRepo) push(id, project.defaultBranch).let { if (it !is PushResult.Pushed) return pushFailure(it) }
        var head = when (val pushed = push(id, branch)) {
            is PushResult.Pushed -> pushed.commit
            else -> return pushFailure(pushed)
        }

        set(id, PublishRun.Working(PublishStep.OpeningRequest))
        val request = when (val opened = openRequest(project, repo, branch)) {
            is GitHubResult.Ok -> opened.value
            is GitHubResult.Failed -> return PublishRun.Failed(opened.error.toProblem())
        }

        set(id, PublishRun.Working(PublishStep.WaitingForChecks))
        var fixes = 0
        val checksUrl: String
        while (true) {
            when (val checks = awaitChecks(id, repo, head)) {
                is Checks.Green -> {
                    checksUrl = checks.url
                    break
                }
                is Checks.NotGreen -> return checks.failure
                is Checks.Red -> {
                    val failed = PublishRun.Failed(PublishProblem.ChecksFailed, checks.run.url)
                    if (fixes >= timings.ciFixAttempts) return failed
                    fixes++
                    set(id, PublishRun.Working(PublishStep.FixingChecks, checks.run.url))
                    log.i { "Checks failed on ${head.value}; fix attempt $fixes" }
                    when (fixer.fix(id, repo, checks.run)) {
                        is CiFixer.Outcome.Fixed -> Unit
                        CiFixer.Outcome.CannotFix -> return failed
                    }
                    head = when (val pushed = push(id, branch)) {
                        is PushResult.Pushed -> pushed.commit
                        else -> return pushFailure(pushed)
                    }
                    set(id, PublishRun.Working(PublishStep.WaitingForChecks))
                }
            }
        }

        set(id, PublishRun.Working(PublishStep.Merging, checksUrl))
        return merge(id, repo, request, head, checksUrl)
    }

    private suspend fun addChecksIfMissing(id: ProjectId): PublishRun? {
        if (!workspace.addCiWorkflowIfMissing(id)) return null
        return when (git.commit(id, ADD_CHECKS_MESSAGE)) {
            is CommitResult.Committed, CommitResult.NothingToCommit -> null
            is CommitResult.BlockedBySecrets -> PublishRun.Failed(PublishProblem.Unexpected)
        }
    }

    /** Null when the branch has changes others haven't seen; otherwise why there is nothing to do. */
    private suspend fun unpublishable(id: ProjectId, branch: String): PublishRun? = when (git.defaultBranchStatus(id)) {
        is RemoteStatus.Ahead -> null
        RemoteStatus.UpToDate, is RemoteStatus.Behind -> PublishRun.Failed(PublishProblem.NothingToPublish)
        is RemoteStatus.Diverged -> if (git.mergeState(id, branch) == MergeState.Merged) {
            PublishRun.Failed(PublishProblem.NothingToPublish)
        } else {
            PublishRun.Failed(PublishProblem.SomeoneElseChanged)
        }
    }

    private suspend fun push(id: ProjectId, branch: String): PushResult = git.push(id, branch)

    private fun pushFailure(result: PushResult): PublishRun = when (result) {
        is PushResult.Pushed -> PublishRun.Failed(PublishProblem.Unexpected)
        is PushResult.Rejected -> PublishRun.Failed(PublishProblem.SomeoneElseChanged)
        is PushResult.Failed -> PublishRun.Failed(result.reason.toProblem())
    }

    private suspend fun openRequest(project: Project, repo: RepoRef, branch: String): GitHubResult<PullRequest> {
        when (val existing = pulls.findOpen(repo, branch)) {
            is GitHubResult.Failed -> return existing
            is GitHubResult.Ok -> existing.value?.let { return GitHubResult.Ok(it) }
        }
        val changes = git.history(project.id, HISTORY_LIMIT).filter { !it.published && !it.isMerge }.map { it.subject }.reversed()
        val title = changes.singleOrNull() ?: "Update ${project.name} (${changes.size} changes)"
        val login = signedInLogin()
        val body = buildString {
            append(if (login != null) "Requested by @$login with Shroud." else "Made with Shroud.")
            if (changes.isNotEmpty()) append(changes.joinToString(separator = "\n", prefix = "\n\n") { "- $it" })
        }
        return pulls.create(repo, head = branch, base = project.defaultBranch, title = title, body = body)
    }

    private sealed interface Checks {
        data class Green(val url: String) : Checks

        /** The checks ran and failed: the code may be fixable. */
        data class Red(val run: BuildRun) : Checks

        data class NotGreen(val failure: PublishRun) : Checks
    }

    private suspend fun awaitChecks(id: ProjectId, repo: RepoRef, head: CommitId): Checks {
        val startedWaiting = clock.now()
        while (true) {
            // A `ci.yml` the PR itself adds is unknown to GitHub (404) until its first run is registered.
            val result = actions.latestRun(repo, head).let {
                if (it is GitHubResult.Failed && it.error == GitHubError.NotFound) GitHubResult.Ok(null) else it
            }
            when (result) {
                is GitHubResult.Failed -> if (result.error.toProblem() !in RETRYABLE) {
                    return Checks.NotGreen(PublishRun.Failed(result.error.toProblem()))
                }
                is GitHubResult.Ok -> {
                    val run = result.value
                    if (run == null && clock.now() - startedWaiting > timings.checksStartTimeout) {
                        return Checks.NotGreen(PublishRun.Failed(PublishProblem.NoChecks))
                    }
                    if (run != null) {
                        set(id, PublishRun.Working(PublishStep.WaitingForChecks, run.url))
                        when (run.status) {
                            BuildStatus.Succeeded -> return Checks.Green(run.url)
                            BuildStatus.Failed -> return Checks.Red(run)
                            BuildStatus.Cancelled ->
                                return Checks.NotGreen(PublishRun.Failed(PublishProblem.ChecksFailed, run.url))
                            BuildStatus.Queued, BuildStatus.Running -> Unit
                        }
                    }
                }
            }
            delay(timings.pollInterval)
        }
    }

    private suspend fun merge(id: ProjectId, repo: RepoRef, request: PullRequest, head: CommitId, checksUrl: String): PublishRun {
        // Right after CI turns green GitHub may still report the PR as not mergeable for a moment.
        repeat(timings.mergeAttempts) { attempt ->
            when (val merged = pulls.merge(repo, request.number, head)) {
                is MergeResult.Merged -> {
                    continueOnNewSession(id)
                    return PublishRun.Published(request.url)
                }
                MergeResult.HeadChanged -> return PublishRun.Failed(PublishProblem.SomeoneElseChanged)
                is MergeResult.Failed -> return PublishRun.Failed(merged.error.toProblem(), checksUrl)
                MergeResult.NotMergeable -> {
                    // Someone may have merged it on GitHub while the checks ran (seen on the P5 test repo).
                    if ((pulls.get(repo, request.number) as? GitHubResult.Ok)?.value?.merged == true) {
                        continueOnNewSession(id)
                        return PublishRun.Published(request.url)
                    }
                    if (attempt < timings.mergeAttempts - 1) delay(timings.mergeRetryDelay)
                }
            }
        }
        return PublishRun.Failed(PublishProblem.CouldNotMerge, checksUrl)
    }

    /**
     * The merged branch is done; later changes go on a new one from the published version, or the
     * next publish would see the squash-merged branch as diverged. Studio does the same on open
     * (P3), which also covers a change still under review here (the tree isn't clean then).
     */
    private suspend fun continueOnNewSession(id: ProjectId) {
        try {
            if (git.fetch(id) is FetchResult.Fetched) git.startSession(id, SESSION_SLUG)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.w(e) { "New session after publishing deferred to Studio" }
        }
    }

    private fun set(id: ProjectId, run: PublishRun) {
        runs.update { it + (id to run) }
    }

    companion object {
        const val ADD_CHECKS_MESSAGE = "Add build checks for Shroud"
        private const val HISTORY_LIMIT = 50
        private val RETRYABLE = setOf(PublishProblem.Offline, PublishProblem.GitHubBusy)

        /** Failures that put a publish into the queue instead of ending it. */
        private val QUEUE_ON = RETRYABLE

        /** A queued publish also waits while a change is under review in Studio, rather than failing unseen. */
        private val RETRY_FROM_QUEUE = RETRYABLE + PublishProblem.ChangeInProgress
    }
}

internal fun RemoteFailure.toProblem(): PublishProblem = when (this) {
    RemoteFailure.Offline -> PublishProblem.Offline
    RemoteFailure.Unauthorized -> PublishProblem.BotCannotPush
    RemoteFailure.NotFound -> PublishProblem.RepoNotFound
}
