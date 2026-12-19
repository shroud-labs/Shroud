package com.shroudlabs.shroud.engine.github

import com.shroudlabs.shroud.core.domain.CommitId
import com.shroudlabs.shroud.core.domain.RepoRef
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class PullRequest(
    val number: Int,
    val url: String,
    val title: String,
    val isOpen: Boolean,
    /** The authority for "published"; content-based detection in engine:git is the offline fallback. */
    val merged: Boolean,
    val headBranch: String,
    val headSha: CommitId,
    val baseBranch: String,
)

sealed interface MergeResult {
    data class Merged(val commit: CommitId) : MergeResult

    /** Required checks are not green yet, or the PR has conflicts. */
    data object NotMergeable : MergeResult

    /** Someone pushed to the branch after Shroud last looked; re-read the PR first. */
    data object HeadChanged : MergeResult

    data class Failed(val error: GitHubError) : MergeResult
}

class GitHubPullRequests(private val api: GitHubApi) {
    suspend fun create(
        repo: RepoRef,
        head: String,
        base: String,
        title: String,
        body: String,
    ): GitHubResult<PullRequest> = api.callFor<PullDto>(pulls(repo), api.repoToken(repo)) {
        method = HttpMethod.Post
        contentType(ContentType.Application.Json)
        setBody(CreatePullRequest(title = title, head = head, base = base, body = body))
    }.map(PullDto::toPullRequest)

    suspend fun update(
        repo: RepoRef,
        number: Int,
        title: String,
        body: String,
    ): GitHubResult<PullRequest> = api.callFor<PullDto>(pulls(repo, number), api.repoToken(repo)) {
        method = HttpMethod.Patch
        contentType(ContentType.Application.Json)
        setBody(UpdatePullRequest(title = title, body = body))
    }.map(PullDto::toPullRequest)

    suspend fun get(repo: RepoRef, number: Int): GitHubResult<PullRequest> =
        api.callFor<PullDto>(pulls(repo, number), api.repoToken(repo)).map(PullDto::toPullRequest)

    /** The open PR from [branch] of the same repo, if any. */
    suspend fun findOpen(repo: RepoRef, branch: String): GitHubResult<PullRequest?> {
        val url = api.api(
            "repos", repo.owner, repo.name, "pulls",
            query = mapOf("head" to "${repo.owner}:$branch", "state" to "open"),
        )
        return api.callFor<List<PullDto>>(url, api.repoToken(repo)).map { it.firstOrNull()?.toPullRequest() }
    }

    /** Squash-merges [number] only if its head is still [expectedHead]. */
    suspend fun merge(repo: RepoRef, number: Int, expectedHead: CommitId): MergeResult {
        val url = api.api("repos", repo.owner, repo.name, "pulls", "$number", "merge")
        val result = api.callFor<MergeDto>(url, api.repoToken(repo)) {
            method = HttpMethod.Put
            contentType(ContentType.Application.Json)
            setBody(MergeRequest(sha = expectedHead.value))
        }
        return when (result) {
            is GitHubResult.Ok -> MergeResult.Merged(CommitId(result.value.sha))
            is GitHubResult.Failed -> when (result.error) {
                GitHubError.Refused -> MergeResult.NotMergeable
                GitHubError.Conflict -> MergeResult.HeadChanged
                else -> MergeResult.Failed(result.error)
            }
        }
    }

    private fun pulls(repo: RepoRef, number: Int? = null): String =
        if (number == null) {
            api.api("repos", repo.owner, repo.name, "pulls")
        } else {
            api.api("repos", repo.owner, repo.name, "pulls", "$number")
        }
}

@Serializable
private data class CreatePullRequest(
    val title: String,
    val head: String,
    val base: String,
    val body: String,
    @SerialName("maintainer_can_modify") val maintainerCanModify: Boolean = true,
)

@Serializable
private data class UpdatePullRequest(
    val title: String,
    val body: String,
)

@Serializable
private data class MergeRequest(
    val sha: String,
    @SerialName("merge_method") val mergeMethod: String = "squash",
)

@Serializable
private data class MergeDto(val sha: String)

@Serializable
private data class BranchDto(
    val ref: String,
    val sha: String,
)

@Serializable
private data class PullDto(
    val number: Int,
    @SerialName("html_url") val htmlUrl: String,
    val title: String,
    val state: String,
    val merged: Boolean = false,
    @SerialName("merged_at") val mergedAt: String? = null,
    val head: BranchDto,
    val base: BranchDto,
) {
    // The list endpoint omits `merged`; `merged_at` is present on both.
    fun toPullRequest() = PullRequest(
        number = number,
        url = htmlUrl,
        title = title,
        isOpen = state == "open",
        merged = merged || mergedAt != null,
        headBranch = head.ref,
        headSha = CommitId(head.sha),
        baseBranch = base.ref,
    )
}
