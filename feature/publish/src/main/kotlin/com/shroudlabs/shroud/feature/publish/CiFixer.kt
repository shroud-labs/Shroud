package com.shroudlabs.shroud.feature.publish

import co.touchlab.kermit.Logger
import com.shroudlabs.shroud.core.domain.AgentEvent
import com.shroudlabs.shroud.core.domain.BuildRun
import com.shroudlabs.shroud.core.domain.BuildStatus
import com.shroudlabs.shroud.core.domain.ChangeRequest
import com.shroudlabs.shroud.core.domain.ChangeRequestId
import com.shroudlabs.shroud.core.domain.CodeAgent
import com.shroudlabs.shroud.core.domain.CommitResult
import com.shroudlabs.shroud.core.domain.FailureReason
import com.shroudlabs.shroud.core.domain.GitRepository
import com.shroudlabs.shroud.core.domain.InputMode
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.RepoRef
import com.shroudlabs.shroud.engine.github.GitHubActions
import com.shroudlabs.shroud.engine.github.GitHubResult
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock

/**
 * Fixes a red CI run on a published change (R4, ARCHITECTURE §1b gate 4): reads the failed jobs'
 * logs, lets the agent repair the code with them, and commits the repair on the session branch.
 * The caller pushes it and waits for the checks again.
 */
class CiFixer(
    private val actions: GitHubActions,
    private val agent: CodeAgent,
    private val git: GitRepository,
    private val clock: Clock,
) {
    private val log = Logger.withTag("CiFixer")

    sealed interface Outcome {
        /** The repair is committed; push it. */
        data class Fixed(val summary: String) : Outcome

        data object CannotFix : Outcome
    }

    suspend fun fix(projectId: ProjectId, repo: RepoRef, run: BuildRun): Outcome {
        // An unsaved change from Studio would end up in the repair's commit.
        if (git.diff(projectId, 1).isNotEmpty()) {
            log.i { "Not fixing run ${run.id}: a change is being reviewed in Studio" }
            return Outcome.CannotFix
        }
        val excerpt = failureLog(repo, run) ?: return Outcome.CannotFix
        val request = ChangeRequest(
            id = ChangeRequestId(UUID.randomUUID().toString()),
            projectId = projectId,
            instruction = FIX_INSTRUCTION,
            inputMode = InputMode.Typed,
            selection = null,
            requestedAt = clock.now(),
        )
        var outcome: AgentEvent? = null
        try {
            agent.run(request, FailureReason.BuildFailed(run, excerpt)).collect { event ->
                if (event is AgentEvent.Completed || event is AgentEvent.Failed) outcome = event
            }
        } catch (e: CancellationException) {
            git.discardChanges(projectId)
            throw e
        }
        val done = outcome
        if (done !is AgentEvent.Completed || done.changeSet.files.isEmpty()) {
            log.i { "Agent did not fix run ${run.id}: $done" }
            git.discardChanges(projectId)
            return Outcome.CannotFix
        }
        return when (val committed = git.commit(projectId, done.changeSet.commitMessage)) {
            is CommitResult.Committed -> {
                log.i { "Committed a fix for run ${run.id}: ${committed.commit.value}" }
                Outcome.Fixed(done.changeSet.summary)
            }
            CommitResult.NothingToCommit -> Outcome.CannotFix
            is CommitResult.BlockedBySecrets -> {
                git.discardChanges(projectId)
                Outcome.CannotFix
            }
        }
    }

    /** The failed jobs' log excerpts, or null when GitHub has none to give. */
    private suspend fun failureLog(repo: RepoRef, run: BuildRun): String? {
        val jobs = when (val listed = actions.jobs(repo, run.id)) {
            is GitHubResult.Ok -> listed.value.filter { it.status == BuildStatus.Failed }
            is GitHubResult.Failed -> {
                log.w { "Jobs of run ${run.id} unavailable: ${listed.error}" }
                return null
            }
        }
        // The aggregator only says that another job failed.
        val causes = jobs.filter { it.name != GitHubActions.CHECKS_JOB }.ifEmpty { jobs }.take(MAX_JOBS)
        if (causes.isEmpty()) return null
        val perJob = MAX_LOG_CHARS / causes.size
        val excerpts = causes.mapNotNull { job ->
            when (val text = actions.jobLog(repo, job.id, RAW_LOG_CHARS)) {
                is GitHubResult.Ok -> CiLogExcerpt.of(job.name, job.failedSteps, text.value, perJob)
                is GitHubResult.Failed -> {
                    log.w { "Log of job ${job.id} unavailable: ${text.error}" }
                    null
                }
            }
        }
        return excerpts.joinToString("\n\n").ifEmpty { null }
    }

    companion object {
        private const val MAX_JOBS = 3

        /** Fits the agent prompt's failure detail (8,000 characters). */
        private const val MAX_LOG_CHARS = 7_500
        private const val RAW_LOG_CHARS = 200_000

        internal val FIX_INSTRUCTION = """
            The app's build checks on GitHub (CI) failed for the changes this phone just published, so they can't
            be added to the app yet. The CI log is below. Find the cause and fix it with the smallest change that
            keeps what the person asked for in their recent changes.
            - Shroud's validate tool compiles only the shared and Android code. CI also builds the iOS app
              (iosMain, iosApp) and may run lint and a secret scan, so read every file the log names and check
              code validate can't see with extra care.
            - Don't change versions, build settings or the CI workflow to make the checks pass.
            - If the failure isn't caused by the app's code (for example a GitHub outage or a missing secret),
              change nothing and call finish with a summary that says so.
            - Write the summary for the person in one plain sentence: what was wrong and that it is fixed.
        """.trimIndent()
    }
}
