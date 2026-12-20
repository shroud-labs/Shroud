package com.shroudlabs.shroud.feature.projects.importing

import co.touchlab.kermit.Logger
import com.shroudlabs.shroud.core.data.ProjectRepository
import com.shroudlabs.shroud.core.domain.CloneResult
import com.shroudlabs.shroud.core.domain.GitRepository
import com.shroudlabs.shroud.core.domain.Project
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.ProjectOrigin
import com.shroudlabs.shroud.core.domain.RepoRef
import com.shroudlabs.shroud.core.domain.RemoteFailure
import com.shroudlabs.shroud.engine.github.GitHubError
import com.shroudlabs.shroud.engine.github.GitHubRepoLink
import com.shroudlabs.shroud.engine.github.GitHubRepos
import com.shroudlabs.shroud.engine.github.GitHubResult
import com.shroudlabs.shroud.engine.github.InvitationResult
import com.shroudlabs.shroud.engine.github.RepoInfo
import com.shroudlabs.shroud.engine.libraries.CompatibilityChecker
import com.shroudlabs.shroud.engine.libraries.CompatibilityReport
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlinx.coroutines.flow.first

enum class ImportStep { FindingRepo, Downloading, Checking }

enum class ImportFailure { InvalidLink, NotFound, AlreadyAdded, Offline, GitHubRefused, Unexpected }

sealed interface ImportOutcome {
    /** The checkout exists on the device but the project isn't saved until the user calls [ProjectImporter.add]. */
    data class Checked(val project: Project, val report: CompatibilityReport) : ImportOutcome

    data class Failed(val failure: ImportFailure) : ImportOutcome
}

/** Clones a GitHub repo (public, or private with `shroud-bot` invited) and reports how much of it Shroud can work with (ARCHITECTURE §5). */
class ProjectImporter(
    private val projects: ProjectRepository,
    private val git: GitRepository,
    private val repos: GitHubRepos,
    private val compatibility: CompatibilityChecker,
    private val clock: Clock,
) {
    private val log = Logger.withTag("ProjectImporter")

    suspend fun check(link: String, onStep: (ImportStep) -> Unit): ImportOutcome {
        val ref = GitHubRepoLink.parse(link) ?: return ImportOutcome.Failed(ImportFailure.InvalidLink)

        onStep(ImportStep.FindingRepo)
        val info = when (val found = findAcceptingInvitation(ref)) {
            is GitHubResult.Ok -> found.value
            is GitHubResult.Failed -> return ImportOutcome.Failed(found.error.toImportFailure())
        }
        val known = projects.projects.first().any { it.repo?.fullName.equals(info.ref.fullName, ignoreCase = true) }
        if (known) return ImportOutcome.Failed(ImportFailure.AlreadyAdded)

        val project = Project(
            id = projects.newId(),
            name = info.ref.name,
            repo = info.ref,
            origin = ProjectOrigin.Imported,
            defaultBranch = info.defaultBranch,
            createdAt = clock.now(),
            lastGoodCommit = null,
        )
        onStep(ImportStep.Downloading)
        val head = when (val cloned = guarded(project.id) { git.clone(project) }) {
            is CloneResult.Cloned -> cloned.head
            is CloneResult.Failed -> return discard(project.id, cloned.reason.toImportFailure())
            CloneResult.AlreadyExists, null -> return discard(project.id, ImportFailure.Unexpected)
        }

        onStep(ImportStep.Checking)
        val report = guarded(project.id) { compatibility.check(project.id) }
            ?: return discard(project.id, ImportFailure.Unexpected)
        return ImportOutcome.Checked(project.copy(lastGoodCommit = head), report)
    }

    /**
     * A private repo is visible only to accounts with access, so a repo the bot was invited to but
     * hasn't joined looks missing: accept the invitation and look again.
     */
    private suspend fun findAcceptingInvitation(ref: RepoRef): GitHubResult<RepoInfo> {
        val found = repos.find(ref)
        if (found !is GitHubResult.Failed || found.error != GitHubError.NotFound) return found
        val accepted = repos.acceptInvitation(ref)
        return if (accepted == GitHubResult.Ok(InvitationResult.Accepted)) repos.find(ref) else found
    }

    suspend fun add(project: Project) {
        projects.save(project)
    }

    suspend fun discard(project: Project) {
        projects.delete(project.id)
    }

    private suspend fun discard(id: ProjectId, failure: ImportFailure): ImportOutcome {
        projects.delete(id)
        return ImportOutcome.Failed(failure)
    }

    private suspend fun <T> guarded(id: ProjectId, block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.e(e) { "Import step failed for ${id.value}" }
        null
    }
}

private fun GitHubError.toImportFailure(): ImportFailure = when (this) {
    GitHubError.NotFound -> ImportFailure.NotFound
    GitHubError.Offline -> ImportFailure.Offline
    GitHubError.Unauthorized, GitHubError.Forbidden, GitHubError.RateLimited, GitHubError.Refused -> ImportFailure.GitHubRefused
    GitHubError.Conflict, GitHubError.Invalid, GitHubError.ServerError, GitHubError.Unexpected -> ImportFailure.Unexpected
}

private fun RemoteFailure.toImportFailure(): ImportFailure = when (this) {
    RemoteFailure.Offline -> ImportFailure.Offline
    RemoteFailure.Unauthorized -> ImportFailure.GitHubRefused
    RemoteFailure.NotFound -> ImportFailure.NotFound
}
