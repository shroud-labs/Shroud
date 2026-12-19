package com.shroudlabs.shroud.feature.projects.create

import co.touchlab.kermit.Logger
import com.shroudlabs.shroud.core.data.ProjectRepository
import com.shroudlabs.shroud.core.domain.CommitResult
import com.shroudlabs.shroud.core.domain.GitHubTokenSource
import com.shroudlabs.shroud.core.domain.GitRepository
import com.shroudlabs.shroud.core.domain.Project
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.ProjectOrigin
import com.shroudlabs.shroud.core.domain.ProjectStatus
import com.shroudlabs.shroud.core.domain.PushResult
import com.shroudlabs.shroud.core.domain.RemoteFailure
import com.shroudlabs.shroud.core.domain.RepoRef
import com.shroudlabs.shroud.engine.github.CreateRepoResult
import com.shroudlabs.shroud.engine.github.GitHubAuth
import com.shroudlabs.shroud.engine.github.GitHubError
import com.shroudlabs.shroud.engine.github.GitHubRepos
import com.shroudlabs.shroud.engine.github.GitHubResult
import com.shroudlabs.shroud.engine.github.UserState
import com.shroudlabs.shroud.engine.workspace.BootstrapResult
import com.shroudlabs.shroud.engine.workspace.NewProjectSpec
import com.shroudlabs.shroud.engine.workspace.SpecProblem
import com.shroudlabs.shroud.engine.workspace.Workspace
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock

enum class CreateStep { CheckingName, DownloadingTemplate, PreparingApp, CreatingRepo, Uploading, Protecting }

sealed interface CreateFailure {
    data object Offline : CreateFailure
    data object GitHubNotConnected : CreateFailure
    data object NameTaken : CreateFailure
    data class InvalidSpec(val problems: Set<SpecProblem>) : CreateFailure
    data object TemplateProblem : CreateFailure
    data object GitHubRefused : CreateFailure
    data object Unexpected : CreateFailure
}

sealed interface CreateOutcome {
    data class Created(val project: Project) : CreateOutcome

    /** [project] is set once the app exists on the device, so the screen can offer "Try again". */
    data class Failed(val failure: CreateFailure, val project: Project?) : CreateOutcome
}

/**
 * Creates an app from the template: the local checkout and first commit, then a public repo in
 * the Shroud org with a protected `main`, and an invitation for the signed-in user (Q3). The
 * project is saved as [ProjectStatus.SettingUp] after the first commit, so a failed GitHub step
 * can be retried with [finish] even after the app restarts.
 */
class ProjectCreator(
    private val projects: ProjectRepository,
    private val workspace: Workspace,
    private val git: GitRepository,
    private val repos: GitHubRepos,
    private val auth: GitHubAuth,
    private val tokens: GitHubTokenSource,
    private val clock: Clock,
) {
    private val log = Logger.withTag("ProjectCreator")

    suspend fun create(spec: NewProjectSpec, onStep: (CreateStep) -> Unit): CreateOutcome {
        spec.problems().takeIf { it.isNotEmpty() }?.let { return failed(CreateFailure.InvalidSpec(it)) }
        val repo = RepoRef(GENERATED_REPO_OWNER, spec.repoName)
        if (tokens.token(repo) == null) return failed(CreateFailure.GitHubNotConnected)

        onStep(CreateStep.CheckingName)
        when (val found = repos.find(repo)) {
            is GitHubResult.Ok -> return failed(CreateFailure.NameTaken)
            is GitHubResult.Failed -> if (found.error != GitHubError.NotFound) return failed(found.error.toFailure())
        }

        val id = projects.newId()
        onStep(CreateStep.DownloadingTemplate)
        val templateCommit = when (val result = workspace.createFromTemplate(id, spec)) {
            is BootstrapResult.Created -> result.templateCommit
            is BootstrapResult.InvalidSpec -> return discard(id, CreateFailure.InvalidSpec(result.problems))
            BootstrapResult.Offline -> return discard(id, CreateFailure.Offline)
            BootstrapResult.AlreadyExists, is BootstrapResult.TemplateUnusable -> {
                log.w { "Template bootstrap failed: $result" }
                return discard(id, CreateFailure.TemplateProblem)
            }
        }

        onStep(CreateStep.PreparingApp)
        val project = Project(
            id = id,
            name = spec.appName.trim(),
            repo = repo,
            origin = ProjectOrigin.Template,
            defaultBranch = DEFAULT_BRANCH,
            createdAt = clock.now(),
            lastGoodCommit = null,
            status = ProjectStatus.SettingUp,
        )
        val message = "Create ${project.name} from Shroud template ${templateCommit ?: "main"}"
        val commit = guarded(id) { git.initialize(project, message) } ?: return discard(id, CreateFailure.Unexpected)
        if (commit !is CommitResult.Committed) {
            log.w { "First commit failed: $commit" }
            return discard(id, CreateFailure.TemplateProblem)
        }
        val saved = project.copy(lastGoodCommit = commit.commit)
        projects.save(saved)
        return finish(saved, onStep)
    }

    /** Runs the GitHub steps; safe to repeat after a failure, each step tolerates having run before. */
    suspend fun finish(project: Project, onStep: (CreateStep) -> Unit): CreateOutcome {
        if (tokens.token(project.repo) == null) return CreateOutcome.Failed(CreateFailure.GitHubNotConnected, project)

        onStep(CreateStep.CreatingRepo)
        when (val created = repos.createInOrg(project.repo, "${project.name}, made with Shroud")) {
            CreateRepoResult.Created, CreateRepoResult.AlreadyExists -> Unit
            is CreateRepoResult.Failed -> return CreateOutcome.Failed(created.error.toFailure(), project)
        }

        onStep(CreateStep.Uploading)
        when (val pushed = guarded(project.id) { git.push(project.id) }) {
            is PushResult.Pushed -> Unit
            // The name was free when we checked, so someone else's commits are in the repo now.
            is PushResult.Rejected -> return CreateOutcome.Failed(CreateFailure.NameTaken, project)
            is PushResult.Failed -> return CreateOutcome.Failed(pushed.reason.toFailure(), project)
            null -> return CreateOutcome.Failed(CreateFailure.Unexpected, project)
        }

        onStep(CreateStep.Protecting)
        val protected = repos.protectBranch(project.repo, project.defaultBranch)
        if (protected is GitHubResult.Failed) return CreateOutcome.Failed(protected.error.toFailure(), project)

        inviteSignedInUser(project.repo)
        val ready = project.copy(status = ProjectStatus.Ready)
        projects.save(ready)
        return CreateOutcome.Created(ready)
    }

    // Not fatal: the app works without it, and the user can be invited again after signing in (P4).
    private suspend fun inviteSignedInUser(repo: RepoRef) {
        val user = (auth.currentUser() as? UserState.SignedIn)?.user ?: return
        val result = repos.addCollaborator(repo, user.login)
        if (result is GitHubResult.Failed) log.w { "Inviting the user to ${repo.fullName} failed: ${result.error}" }
    }

    private suspend fun <T> guarded(id: ProjectId, block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.e(e) { "Git step failed for ${id.value}" }
        null
    }

    private suspend fun discard(id: ProjectId, failure: CreateFailure): CreateOutcome {
        projects.delete(id)
        return failed(failure)
    }

    private fun failed(failure: CreateFailure) = CreateOutcome.Failed(failure, project = null)

    companion object {
        /** Q3: generated repos live in the Shroud org until the GitHub App can create them for users (B2). */
        const val GENERATED_REPO_OWNER = "shroud-labs"
        const val DEFAULT_BRANCH = "main"
    }
}

internal fun GitHubError.toFailure(): CreateFailure = when (this) {
    GitHubError.Offline -> CreateFailure.Offline
    GitHubError.Unauthorized -> CreateFailure.GitHubNotConnected
    GitHubError.Forbidden, GitHubError.Refused, GitHubError.RateLimited -> CreateFailure.GitHubRefused
    GitHubError.Invalid, GitHubError.Conflict, GitHubError.NotFound, GitHubError.ServerError,
    GitHubError.Unexpected,
    -> CreateFailure.Unexpected
}

internal fun RemoteFailure.toFailure(): CreateFailure = when (this) {
    RemoteFailure.Offline -> CreateFailure.Offline
    RemoteFailure.Unauthorized -> CreateFailure.GitHubNotConnected
    RemoteFailure.NotFound -> CreateFailure.Unexpected
}
