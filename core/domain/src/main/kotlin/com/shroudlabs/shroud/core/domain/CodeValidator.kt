package com.shroudlabs.shroud.core.domain

/** The agent's `validate` gate: the on-device compiler. Kept apart from [PreviewEngine] so the agent never runs the app. */
fun interface CodeValidator {
    /** Throws [ValidatorUnavailableException] when the check itself could not run. */
    suspend fun validate(projectId: ProjectId): List<Diagnostic>
}

/** The validator broke (compiler process died, timed out), as opposed to the code having errors. */
class ValidatorUnavailableException(val reason: FailureReason) : Exception(reason.toString())
