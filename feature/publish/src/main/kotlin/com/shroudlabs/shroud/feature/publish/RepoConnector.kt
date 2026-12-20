package com.shroudlabs.shroud.feature.publish

import co.touchlab.kermit.Logger
import com.shroudlabs.shroud.core.data.ProjectRepository
import com.shroudlabs.shroud.core.domain.GitRepository
import com.shroudlabs.shroud.core.domain.Project
import com.shroudlabs.shroud.engine.github.GitHubRepoLink
import com.shroudlabs.shroud.engine.github.GitHubRepos
import com.shroudlabs.shroud.engine.github.GitHubResult
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.first

/**
 * Connects a phone-only app to an empty repo the user made and installed the Shroud GitHub App on. Nothing is
 * pushed here; [Publisher] uploads on the first publish.
 */
class RepoConnector(
    private val projects: ProjectRepository,
    private val git: GitRepository,
    private val repos: GitHubRepos,
    private val access: RepoAccess,
) {
    private val log = Logger.withTag("RepoConnector")

    sealed interface Result {
        data class Connected(val project: Project) : Result

        data class Failed(val problem: PublishProblem) : Result
    }

    suspend fun connect(project: Project, link: String): Result {
        val ref = GitHubRepoLink.parse(link) ?: return Result.Failed(PublishProblem.InvalidLink)
        val info = when (val checked = access.check(ref)) {
            is RepoAccess.Result.Granted -> checked.info
            is RepoAccess.Result.Denied -> return Result.Failed(checked.problem)
        }
        val taken = projects.projects.first().any { it.id != project.id && it.repo?.fullName.equals(info.ref.fullName, ignoreCase = true) }
        if (taken) return Result.Failed(PublishProblem.RepoAlreadyUsed)
        when (val commits = repos.hasCommits(info.ref)) {
            is GitHubResult.Ok -> if (commits.value) return Result.Failed(PublishProblem.RepoNotEmpty)
            is GitHubResult.Failed -> return Result.Failed(commits.error.toProblem())
        }
        // An empty repo takes the phone's branch name as its default on the first push.
        val connected = project.copy(repo = info.ref)
        try {
            git.connect(project.id, info.ref, project.defaultBranch)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.e(e) { "Connecting the checkout failed" }
            return Result.Failed(PublishProblem.Unexpected)
        }
        projects.save(connected)
        return Result.Connected(connected)
    }
}
