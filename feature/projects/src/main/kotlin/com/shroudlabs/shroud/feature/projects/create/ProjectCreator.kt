package com.shroudlabs.shroud.feature.projects.create

import co.touchlab.kermit.Logger
import com.shroudlabs.shroud.core.data.ProjectRepository
import com.shroudlabs.shroud.core.domain.CommitResult
import com.shroudlabs.shroud.core.domain.GitRepository
import com.shroudlabs.shroud.core.domain.Project
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.ProjectOrigin
import com.shroudlabs.shroud.engine.workspace.BootstrapResult
import com.shroudlabs.shroud.engine.workspace.NewProjectSpec
import com.shroudlabs.shroud.engine.workspace.SpecProblem
import com.shroudlabs.shroud.engine.workspace.Workspace
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock

enum class CreateStep { DownloadingTemplate, PreparingApp }

sealed interface CreateFailure {
    data object Offline : CreateFailure
    data class InvalidSpec(val problems: Set<SpecProblem>) : CreateFailure
    data object TemplateProblem : CreateFailure
    data object Unexpected : CreateFailure
}

sealed interface CreateOutcome {
    data class Created(val project: Project) : CreateOutcome

    data class Failed(val failure: CreateFailure) : CreateOutcome
}

/**
 * Creates an app from the template on this phone only: the checkout and its first commit. No
 * GitHub repo exists until the user publishes (P5, ARCHITECTURE §5).
 */
class ProjectCreator(
    private val projects: ProjectRepository,
    private val workspace: Workspace,
    private val git: GitRepository,
    private val clock: Clock,
) {
    private val log = Logger.withTag("ProjectCreator")

    suspend fun create(spec: NewProjectSpec, onStep: (CreateStep) -> Unit): CreateOutcome {
        spec.problems().takeIf { it.isNotEmpty() }?.let { return CreateOutcome.Failed(CreateFailure.InvalidSpec(it)) }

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
            repo = null,
            origin = ProjectOrigin.Template,
            defaultBranch = DEFAULT_BRANCH,
            createdAt = clock.now(),
            lastGoodCommit = null,
        )
        val message = "Create ${project.name} from Shroud template ${templateCommit ?: "main"}"
        val commit = guarded(id) { git.initialize(project, message) } ?: return discard(id, CreateFailure.Unexpected)
        if (commit !is CommitResult.Committed) {
            log.w { "First commit failed: $commit" }
            return discard(id, CreateFailure.TemplateProblem)
        }
        val saved = project.copy(lastGoodCommit = commit.commit)
        projects.save(saved)
        return CreateOutcome.Created(saved)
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
        return CreateOutcome.Failed(failure)
    }

    companion object {
        const val DEFAULT_BRANCH = "main"
    }
}
