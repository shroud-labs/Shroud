package com.shroudlabs.shroud.feature.publish

import com.shroudlabs.shroud.core.domain.RepoRef
import com.shroudlabs.shroud.engine.github.GitHubError
import com.shroudlabs.shroud.engine.github.GitHubRepos
import com.shroudlabs.shroud.engine.github.GitHubResult
import com.shroudlabs.shroud.engine.github.RepoAuthorizer
import com.shroudlabs.shroud.engine.github.RepoInfo
import com.shroudlabs.shroud.engine.github.RepoTokenResult

/**
 * Checks that Shroud may publish to a repo: the Shroud GitHub App is installed on it and the
 * signed-in user can write to it (the backend decides, B2). ARCHITECTURE §5.
 */
class RepoAccess(
    private val repos: GitHubRepos,
    private val authorizer: RepoAuthorizer,
) {
    sealed interface Result {
        data class Granted(val info: RepoInfo) : Result

        data class Denied(val problem: PublishProblem) : Result
    }

    suspend fun isAvailable(): Boolean = authorizer.isAvailable()

    suspend fun check(repo: RepoRef): Result {
        when (val authorized = authorizer.authorize(repo)) {
            is RepoTokenResult.Granted -> Unit
            RepoTokenResult.SignedOut -> return Result.Denied(PublishProblem.NotSignedIn)
            RepoTokenResult.NotInstalled -> return Result.Denied(PublishProblem.AppNotInstalled)
            RepoTokenResult.NoWriteAccess -> return Result.Denied(PublishProblem.NoWriteAccess)
            RepoTokenResult.Offline -> return Result.Denied(PublishProblem.Offline)
            RepoTokenResult.Unavailable -> return Result.Denied(PublishProblem.GitHubBusy)
        }
        // The token was minted for this repo, so it can push. App tokens carry no `permissions`
        // on the repo, which is why canPush isn't read from the lookup.
        return when (val found = repos.find(repo)) {
            is GitHubResult.Ok -> Result.Granted(found.value.copy(canPush = true))
            is GitHubResult.Failed -> Result.Denied(found.error.toProblem())
        }
    }
}

internal fun GitHubError.toProblem(): PublishProblem = when (this) {
    GitHubError.Offline -> PublishProblem.Offline
    GitHubError.RateLimited, GitHubError.ServerError -> PublishProblem.GitHubBusy
    GitHubError.NotFound -> PublishProblem.RepoNotFound
    GitHubError.Unauthorized -> PublishProblem.NotSignedIn
    GitHubError.Forbidden -> PublishProblem.NoWriteAccess
    GitHubError.Conflict, GitHubError.Refused, GitHubError.Invalid, GitHubError.Unexpected -> PublishProblem.Unexpected
}
