package com.shroudlabs.shroud.engine.github

import com.shroudlabs.shroud.core.domain.RepoRef
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

sealed interface CreateRepoResult {
    data object Created : CreateRepoResult

    /** The name is taken in that org. The caller decides whether it is the project's own repo. */
    data object AlreadyExists : CreateRepoResult

    data class Failed(val error: GitHubError) : CreateRepoResult
}

/** Creates a new project's public repo and protects its default branch like the template's. */
class GitHubRepos(private val api: GitHubApi) {
    /**
     * Creates an empty public repo in the org `repo.owner` (Q3 may move repos to user accounts).
     * Squash merges only, so `main` stays linear as its protection requires.
     */
    suspend fun createInOrg(repo: RepoRef, description: String): CreateRepoResult {
        val result = api.call(api.api("orgs", repo.owner, "repos"), api.repoToken(repo)) {
            method = HttpMethod.Post
            contentType(ContentType.Application.Json)
            setBody(
                CreateRepoRequest(
                    name = repo.name,
                    description = description,
                ),
            )
        }
        return when {
            result is GitHubResult.Ok -> CreateRepoResult.Created
            result is GitHubResult.Failed && result.error == GitHubError.Invalid -> {
                if (exists(repo)) CreateRepoResult.AlreadyExists else CreateRepoResult.Failed(GitHubError.Invalid)
            }
            else -> CreateRepoResult.Failed((result as GitHubResult.Failed).error)
        }
    }

    /**
     * Same rules as the template's `scripts/protect-main.sh`: PRs only, [requiredCheck] green and
     * up to date, linear history, admins included. The branch must already exist on GitHub.
     */
    suspend fun protectBranch(
        repo: RepoRef,
        branch: String,
        requiredCheck: String = REQUIRED_CHECK,
    ): GitHubResult<Unit> = api.call(
        api.api("repos", repo.owner, repo.name, "branches", branch, "protection"),
        api.repoToken(repo),
    ) {
        method = HttpMethod.Put
        contentType(ContentType.Application.Json)
        setBody(ProtectionRequest(RequiredChecks(strict = true, contexts = listOf(requiredCheck))))
    }.map { }

    private suspend fun exists(repo: RepoRef): Boolean =
        api.call(api.api("repos", repo.owner, repo.name), api.repoToken(repo)) is GitHubResult.Ok

    companion object {
        /** Aggregator job of the template's CI (`topics/template.md`). */
        const val REQUIRED_CHECK = "CI passed"
    }
}

@Serializable
private data class CreateRepoRequest(
    val name: String,
    val description: String,
    val visibility: String = "public",
    @SerialName("auto_init") val autoInit: Boolean = false,
    @SerialName("has_wiki") val hasWiki: Boolean = false,
    @SerialName("has_projects") val hasProjects: Boolean = false,
    @SerialName("allow_squash_merge") val allowSquashMerge: Boolean = true,
    @SerialName("allow_merge_commit") val allowMergeCommit: Boolean = false,
    @SerialName("allow_rebase_merge") val allowRebaseMerge: Boolean = false,
    @SerialName("delete_branch_on_merge") val deleteBranchOnMerge: Boolean = true,
)

@Serializable
private data class RequiredChecks(
    val strict: Boolean,
    val contexts: List<String>,
)

@Serializable
private data class PullRequestReviews(
    @SerialName("required_approving_review_count") val requiredApprovingReviewCount: Int = 0,
    @SerialName("dismiss_stale_reviews") val dismissStaleReviews: Boolean = false,
    @SerialName("require_code_owner_reviews") val requireCodeOwnerReviews: Boolean = false,
)

@Serializable
private data class ProtectionRequest(
    @SerialName("required_status_checks") val requiredStatusChecks: RequiredChecks,
    @SerialName("enforce_admins") val enforceAdmins: Boolean = true,
    @SerialName("required_pull_request_reviews") val reviews: PullRequestReviews = PullRequestReviews(),
    val restrictions: Restrictions? = null,
    @SerialName("required_linear_history") val requiredLinearHistory: Boolean = true,
    @SerialName("allow_force_pushes") val allowForcePushes: Boolean = false,
    @SerialName("allow_deletions") val allowDeletions: Boolean = false,
    @SerialName("required_conversation_resolution") val requiredConversationResolution: Boolean = false,
)

@Serializable
private data class Restrictions(
    val users: List<String>,
    val teams: List<String>,
)
