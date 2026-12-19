package com.shroudlabs.shroud.core.domain

import kotlinx.coroutines.flow.Flow

/** Turns a [ChangeRequest] into validated edits in the project's checkout. */
interface CodeAgent {
    /** [previousFailure] is set when the user taps "Fix it" or CI went red. */
    fun run(
        request: ChangeRequest,
        previousFailure: FailureReason? = null,
    ): Flow<AgentEvent>
}

sealed interface AgentEvent {
    data class Progress(val message: String) : AgentEvent

    data class FileChanged(val change: FileChange) : AgentEvent

    data class Validated(val diagnostics: List<Diagnostic>) : AgentEvent

    data class FixAttempt(val attempt: Int) : AgentEvent

    data class Completed(val changeSet: ChangeSet) : AgentEvent

    data class Failed(val reason: FailureReason) : AgentEvent
}
