package com.shroudlabs.shroud.feature.publish

import com.shroudlabs.shroud.core.domain.GitHubTokenSource
import com.shroudlabs.shroud.core.domain.RepoRef
import com.shroudlabs.shroud.engine.github.GitHubError
import com.shroudlabs.shroud.engine.github.GitHubRepos
import com.shroudlabs.shroud.engine.github.GitHubResult
import com.shroudlabs.shroud.engine.github.InvitationResult
import com.shroudlabs.shroud.engine.github.RepoInfo

/** Checks that `shroud-bot` may push to a repo, accepting its pending invitation on the way (ARCHITECTURE §5). */
class RepoAccess(
    private val repos: GitHubRepos,
    private val tokens: GitHubTokenSource,
) {
    sealed interface Result {
        data class Granted(val info: RepoInfo) : Result

        data class Denied(val problem: PublishProblem) : Result
    }

    suspend fun isAvailable(repo: RepoRef? = null): Boolean = tokens.token(repo ?: PROBE) != null

    suspend fun check(repo: RepoRef): Result {
        if (!isAvailable(repo)) return Result.Denied(PublishProblem.NotAvailable)
        val first = repos.find(repo)
        if (first is GitHubResult.Ok && first.value.canPush) return Result.Granted(first.value)
        if (first is GitHubResult.Failed && first.error != GitHubError.NotFound) return Result.Denied(first.error.toProblem())

        // Private repos stay hidden and public ones read-only until the invitation is accepted.
        val invitation = when (val accepted = repos.acceptInvitation(repo)) {
            is GitHubResult.Ok -> accepted.value
            is GitHubResult.Failed -> return Result.Denied(accepted.error.toProblem())
        }
        if (invitation == InvitationResult.NoneFound) {
            return Result.Denied(if (first is GitHubResult.Ok) PublishProblem.BotNotInvited else PublishProblem.RepoNotFound)
        }
        return when (val again = repos.find(repo)) {
            is GitHubResult.Ok -> if (again.value.canPush) Result.Granted(again.value) else Result.Denied(PublishProblem.BotCannotPush)
            is GitHubResult.Failed -> Result.Denied(again.error.toProblem())
        }
    }

    private companion object {
        // The dev token source ignores the repo; B2's backend will mint per repo.
        val PROBE = RepoRef("shroud-labs", "probe")
    }
}

internal fun GitHubError.toProblem(): PublishProblem = when (this) {
    GitHubError.Offline -> PublishProblem.Offline
    GitHubError.RateLimited, GitHubError.ServerError -> PublishProblem.GitHubBusy
    GitHubError.NotFound -> PublishProblem.RepoNotFound
    GitHubError.Unauthorized -> PublishProblem.NotAvailable
    GitHubError.Forbidden -> PublishProblem.BotCannotPush
    GitHubError.Conflict, GitHubError.Refused, GitHubError.Invalid, GitHubError.Unexpected -> PublishProblem.Unexpected
}
