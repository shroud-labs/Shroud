package com.shroudlabs.shroud.engine.github

import com.shroudlabs.shroud.core.domain.BuildRun
import com.shroudlabs.shroud.core.domain.BuildStatus
import com.shroudlabs.shroud.core.domain.CommitId
import com.shroudlabs.shroud.core.domain.RepoRef
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.http.isSuccess
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class BuildJob(
    val id: Long,
    val name: String,
    val status: BuildStatus,
    val failedSteps: List<String>,
)

/** CI runs of the wrapped app's workflow (the template's `ci.yml` by default). */
class GitHubActions(private val api: GitHubApi) {
    /** The newest run of [workflow] for [commit], or null while GitHub hasn't queued one yet. */
    suspend fun latestRun(
        repo: RepoRef,
        commit: CommitId,
        workflow: String = CI_WORKFLOW,
    ): GitHubResult<BuildRun?> {
        val url = api.api(
            "repos", repo.owner, repo.name, "actions", "workflows", workflow, "runs",
            query = mapOf("head_sha" to commit.value, "per_page" to "1"),
        )
        return api.callFor<RunsDto>(url, api.repoToken(repo)).map { it.runs.firstOrNull()?.toBuildRun() }
    }

    /**
     * Emits the run for [commit] every [interval] until it finishes. Offline and rate-limited
     * polls are emitted and retried; other failures end the flow after being emitted.
     */
    fun watch(
        repo: RepoRef,
        commit: CommitId,
        workflow: String = CI_WORKFLOW,
        interval: Duration = POLL_INTERVAL,
    ): Flow<GitHubResult<BuildRun?>> = flow {
        while (true) {
            val result = latestRun(repo, commit, workflow)
            emit(result)
            when (result) {
                is GitHubResult.Ok -> if (result.value?.status?.isFinished == true) return@flow
                is GitHubResult.Failed -> if (result.error !in RETRYABLE) return@flow
            }
            delay(interval)
        }
    }

    suspend fun jobs(repo: RepoRef, runId: Long): GitHubResult<List<BuildJob>> {
        val url = api.api("repos", repo.owner, repo.name, "actions", "runs", "$runId", "jobs")
        return api.callFor<JobsDto>(url, api.repoToken(repo)).map { dto -> dto.jobs.map { it.toBuildJob() } }
    }

    /**
     * The last [maxChars] of a job's log, for the CI fix loop (R4). GitHub answers with a
     * redirect to a short-lived signed URL, which is fetched without the token.
     */
    suspend fun jobLog(repo: RepoRef, jobId: Long, maxChars: Int = 20_000): GitHubResult<String> {
        val url = api.api("repos", repo.owner, repo.name, "actions", "jobs", "$jobId", "logs")
        val redirect = when (val result = api.call(url, api.repoToken(repo))) {
            is GitHubResult.Failed -> return result
            is GitHubResult.Ok -> result.value
        }
        val location = redirect.headers[HttpHeaders.Location]
            ?: return GitHubResult.Failed(GitHubError.Unexpected)
        if (Url(location).protocol.name != "https") return GitHubResult.Failed(GitHubError.Unexpected)
        return api.guarded {
            val response = api.client.get(location)
            if (!response.status.isSuccess()) {
                // An expired signed URL; the caller may ask again.
                GitHubResult.Failed(GitHubApi.errorOf(response) ?: GitHubError.Unexpected)
            } else {
                GitHubResult.Ok(response.bodyAsText().takeLast(maxChars))
            }
        }
    }

    companion object {
        const val CI_WORKFLOW = "ci.yml"
        val POLL_INTERVAL: Duration = 15.seconds
        private val RETRYABLE = setOf(GitHubError.Offline, GitHubError.RateLimited, GitHubError.ServerError)

        internal fun statusOf(status: String?, conclusion: String?): BuildStatus = when (status) {
            "completed" -> when (conclusion) {
                "success", "neutral", "skipped" -> BuildStatus.Succeeded
                "cancelled" -> BuildStatus.Cancelled
                else -> BuildStatus.Failed
            }
            "in_progress" -> BuildStatus.Running
            else -> BuildStatus.Queued
        }
    }
}

@Serializable
private data class RunsDto(
    @SerialName("workflow_runs") val runs: List<RunDto>,
)

@Serializable
private data class RunDto(
    val id: Long,
    @SerialName("head_sha") val headSha: String,
    val status: String? = null,
    val conclusion: String? = null,
    @SerialName("html_url") val htmlUrl: String,
    @SerialName("run_started_at") val runStartedAt: String? = null,
) {
    fun toBuildRun() = BuildRun(
        id = id,
        commit = CommitId(headSha),
        status = GitHubActions.statusOf(status, conclusion),
        url = htmlUrl,
        startedAt = runStartedAt?.let(Instant::parse),
    )
}

@Serializable
private data class JobsDto(val jobs: List<JobDto>)

@Serializable
private data class StepDto(
    val name: String,
    val conclusion: String? = null,
)

@Serializable
private data class JobDto(
    val id: Long,
    val name: String,
    val status: String? = null,
    val conclusion: String? = null,
    val steps: List<StepDto> = emptyList(),
) {
    fun toBuildJob() = BuildJob(
        id = id,
        name = name,
        status = GitHubActions.statusOf(status, conclusion),
        failedSteps = steps.filter { it.conclusion == "failure" || it.conclusion == "timed_out" }.map { it.name },
    )
}
