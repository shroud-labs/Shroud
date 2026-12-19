package com.shroudlabs.shroud.engine.compiler

import com.shroudlabs.shroud.core.domain.CodeValidator
import com.shroudlabs.shroud.core.domain.Diagnostic
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.Severity
import com.shroudlabs.shroud.core.domain.ValidatorUnavailableException
import com.shroudlabs.shroud.engine.workspace.Workspace

/**
 * The agent's `validate` gate in the dev build: `shroud.yaml` checks plus a real compile. Only
 * errors go back; warnings would tempt the agent into edits nobody asked for.
 */
class CompilerValidator(
    private val workspace: Workspace,
    private val compiler: CompilerClient,
) : CodeValidator {
    override suspend fun validate(projectId: ProjectId): List<Diagnostic> {
        val config = workspace.validate(projectId)
        val compile = when (val outcome = compiler.compile(projectId)) {
            is CompileOutcome.Compiled -> emptyList()
            is CompileOutcome.Errors -> outcome.diagnostics.filter { it.severity == Severity.Error }.take(MAX_ERRORS)
            is CompileOutcome.Failed -> throw ValidatorUnavailableException(outcome.reason)
        }
        return config + compile
    }

    private companion object {
        const val MAX_ERRORS = 50
    }
}
