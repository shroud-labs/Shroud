package com.shroudlabs.shroud.core.domain

/**
 * Git operations on a project's checkout. Never force-pushes. Expected outcomes are typed
 * results; anything else throws, and the caller maps it to [FailureReason.GitFailed].
 */
interface GitRepository {
    /** Clones the project's repo into its empty checkout (imports). */
    suspend fun clone(project: Project): CloneResult

    /** Turns a freshly bootstrapped checkout (no `.git`) into a repo with one commit on the default branch. */
    suspend fun initialize(project: Project, message: String): CommitResult

    /**
     * Creates and checks out `shroud/<yyyyMMdd>-<slug>` from the last fetched default branch
     * and returns its name. The working tree must be clean.
     */
    suspend fun startSession(projectId: ProjectId, slug: String): String

    suspend fun currentBranch(projectId: ProjectId): String?

    suspend fun head(projectId: ProjectId): CommitId?

    /** Stages everything and commits after the secret scan passes. A blocked commit stages nothing. */
    suspend fun commit(projectId: ProjectId, message: String): CommitResult

    /** Throws away uncommitted edits, e.g. a rejected agent change. Ignored files stay. */
    suspend fun discardChanges(projectId: ProjectId)

    /** Compares the current branch with its remote branch, or with the default branch before the first push. */
    suspend fun fetch(projectId: ProjectId): FetchResult

    /** Pushes the current branch. Fetches first; a moved remote branch is [PushResult.Rejected], not an overwrite. */
    suspend fun push(projectId: ProjectId): PushResult

    /** Adds a commit that undoes [commit]. The working tree must be clean. */
    suspend fun revert(projectId: ProjectId, commit: CommitId): RevertResult

    /**
     * Whether [branch] reached the remote default branch, by ancestry (merge, fast-forward) or by
     * content (squash, rebase). Uses the last fetch; call [fetch] first.
     */
    suspend fun mergeState(projectId: ProjectId, branch: String): MergeState
}

/** A token for GitHub's git and REST endpoints. A debug PAT now, a backend-minted App token later (B2). */
fun interface GitHubTokenSource {
    suspend fun token(repo: RepoRef): String?
}

data class SecretFinding(
    val path: String,
    /** 1-based line of the added text, 0 when the file itself is forbidden. */
    val line: Int,
    val ruleId: String,
)

sealed interface CommitResult {
    data class Committed(val commit: CommitId) : CommitResult

    data object NothingToCommit : CommitResult

    data class BlockedBySecrets(val findings: List<SecretFinding>) : CommitResult {
        val paths: List<String> get() = findings.map { it.path }.distinct()
    }
}

enum class RemoteFailure { Offline, Unauthorized, NotFound }

sealed interface CloneResult {
    data class Cloned(val head: CommitId) : CloneResult

    data object AlreadyExists : CloneResult

    data class Failed(val reason: RemoteFailure) : CloneResult
}

sealed interface FetchResult {
    data class Fetched(val status: RemoteStatus) : FetchResult

    data class Failed(val reason: RemoteFailure) : FetchResult
}

sealed interface RemoteStatus {
    data object UpToDate : RemoteStatus

    data class Ahead(val localCommits: Int) : RemoteStatus

    data class Behind(val remoteHead: CommitId) : RemoteStatus

    data class Diverged(
        val localHead: CommitId,
        val remoteHead: CommitId,
    ) : RemoteStatus
}

sealed interface PushResult {
    data class Pushed(val commit: CommitId) : PushResult

    data class Rejected(val remoteHead: CommitId) : PushResult

    data class Failed(val reason: RemoteFailure) : PushResult
}

sealed interface RevertResult {
    data class Reverted(val commit: CommitId) : RevertResult

    data class Conflict(val paths: List<String>) : RevertResult

    data class BlockedBySecrets(val findings: List<SecretFinding>) : RevertResult
}

enum class MergeState { Merged, Open }
