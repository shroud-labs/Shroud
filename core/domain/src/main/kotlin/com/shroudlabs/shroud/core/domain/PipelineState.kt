package com.shroudlabs.shroud.core.domain

/** What Shroud is doing for the open project. Only `StudioCoordinator` changes it. */
sealed interface PipelineState {
    data object Idle : PipelineState

    data class Listening(val transcript: String) : PipelineState

    data class Understanding(val request: ChangeRequest) : PipelineState

    data class Editing(val request: ChangeRequest) : PipelineState

    data class Validating(val request: ChangeRequest) : PipelineState

    data class FixLoop(
        val request: ChangeRequest,
        val attempt: Int,
        val diagnostics: List<Diagnostic>,
    ) : PipelineState {
        companion object {
            const val MAX_ATTEMPTS = 3
        }
    }

    data class Previewing(val changeSet: ChangeSet) : PipelineState

    data class AwaitingApproval(val changeSet: ChangeSet) : PipelineState

    data class Committing(val changeSet: ChangeSet) : PipelineState

    data class Pushing(val commit: CommitId) : PipelineState

    data class Synced(
        val commit: CommitId,
        val build: BuildRun?,
    ) : PipelineState

    data class Conflict(
        val local: CommitId,
        val remote: CommitId,
    ) : PipelineState

    data class OfflineQueued(val pendingCommits: Int) : PipelineState

    /** Fix is always offered; Undo only when there is a [lastGoodCommit] to go back to. */
    data class Failed(
        val reason: FailureReason,
        val lastGoodCommit: CommitId?,
    ) : PipelineState {
        val canUndo: Boolean get() = lastGoodCommit != null
    }
}

/**
 * Why the pipeline failed. Features map the type to user-facing copy; `detail` is technical
 * context for the agent's fix attempt and developer mode, never shown to users as is.
 */
sealed interface FailureReason {
    data class AgentFailed(val detail: String) : FailureReason

    data class ValidationFailed(val diagnostics: List<Diagnostic>) : FailureReason

    data class PreviewCrashed(val detail: String) : FailureReason

    data class PreviewHung(val detail: String) : FailureReason

    data class SecretsDetected(val paths: List<String>) : FailureReason

    data class GitFailed(val detail: String) : FailureReason

    data class BuildFailed(
        val run: BuildRun,
        val log: String?,
    ) : FailureReason

    data class Unexpected(val detail: String) : FailureReason

    /** The user's Anthropic API key is missing, or Anthropic [rejected] it. Settings fixes it, not the agent. */
    data class ApiKeyNeeded(val rejected: Boolean) : FailureReason
}
