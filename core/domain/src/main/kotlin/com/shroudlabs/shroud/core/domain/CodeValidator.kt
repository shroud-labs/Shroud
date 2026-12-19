package com.shroudlabs.shroud.core.domain

/** The agent's `validate` gate: the interpreter (play) or the on-device compiler (dev). */
fun interface CodeValidator {
    /** Throws [ValidatorUnavailableException] when the check itself could not run. */
    suspend fun validate(projectId: ProjectId): List<Diagnostic>
}

/** The validator broke (compiler process died, timed out), as opposed to the code having errors. */
class ValidatorUnavailableException(val reason: FailureReason) : Exception(reason.toString())
