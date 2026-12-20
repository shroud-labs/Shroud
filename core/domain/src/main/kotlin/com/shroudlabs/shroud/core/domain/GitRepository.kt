package com.shroudlabs.shroud.core.domain

import kotlin.time.Instant

/**
 * Git operations on a project's checkout. Never force-pushes. Expected outcomes are typed
 * results; anything else throws, and the caller maps it to [FailureReason.GitFailed].
 */
interface GitRepository {
    /** Clones the project's repo into its empty checkout (imports). */
    suspend fun clone(project: Project): CloneResult

    /**
     * Turns a freshly bootstrapped checkout (no `.git`) into a repo with one commit on the default
     * branch. A project without a repo gets no remote until [connect].
     */
    suspend fun initialize(project: Project, message: String): CommitResult

    /** Points the checkout at [repo] on GitHub, e.g. when a phone-only app is published for the first time. */
    suspend fun connect(projectId: ProjectId, repo: RepoRef, defaultBranch: String)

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

    /**
     * Pushes [branch], or the current branch when null. Fetches first; a moved remote branch is
     * [PushResult.Rejected], not an overwrite.
     */
    suspend fun push(projectId: ProjectId, branch: String? = null): PushResult

    /** Adds a commit that undoes [commit]. The working tree must be clean. */
    suspend fun revert(projectId: ProjectId, commit: CommitId): RevertResult

    /**
     * Whether [branch] reached the remote default branch, by ancestry (merge, fast-forward) or by
     * content (squash, rebase). Uses the last fetch; call [fetch] first.
     */
    suspend fun mergeState(projectId: ProjectId, branch: String): MergeState

    /** Compares the current branch with the remote default branch, i.e. what others published. Uses the last fetch. */
    suspend fun defaultBranchStatus(projectId: ProjectId): RemoteStatus

    /**
     * Brings the remote default branch into the current branch. Fast-forwards (and commits) when
     * the branch has no own commits; otherwise leaves the merge in the working tree for review and
     * [commit] finishes it, [discardChanges] abandons it. The working tree must be clean.
     */
    suspend fun mergeDefaultBranch(projectId: ProjectId, resolution: MergeResolution): MergeResult

    /** Moves the current branch back to [commit], dropping later local commits. Only for commits never pushed. */
    suspend fun resetTo(projectId: ProjectId, commit: CommitId)

    /**
     * Subjects of the non-merge commits on each side since the current branch and the remote
     * default branch split, newest first, at most [limit] per side. Uses the last fetch.
     */
    suspend fun divergence(projectId: ProjectId, limit: Int): Divergence

    /** Commits reachable from HEAD, newest first. */
    suspend fun history(projectId: ProjectId, limit: Int): List<HistoryEntry>

    /** Uncommitted edits against HEAD as a unified diff, cut at [maxChars]. For developer mode. */
    suspend fun diff(projectId: ProjectId, maxChars: Int): String
}

/** Slug of Shroud's working branches, `shroud/<yyyyMMdd>-changes`. */
const val SESSION_SLUG = "changes"

/** How to combine the user's version with the one others published. */
enum class MergeResolution {
    /** A normal merge; conflicting parts keep both sides between conflict markers. */
    Combine,

    /** Records their commits as merged but keeps the user's files as they are. */
    KeepMine,

    /** Replaces the user's files with theirs. */
    KeepTheirs,
}

sealed interface MergeResult {
    data object UpToDate : MergeResult

    data class FastForwarded(val head: CommitId) : MergeResult

    /** Merged into the working tree, not committed. [conflicts] have conflict markers (only for [MergeResolution.Combine]). */
    data class Merged(val conflicts: List<String>) : MergeResult
}

/** What each side changed since they split: [mine] on this phone, [theirs] published by others. */
data class Divergence(
    val mine: List<String>,
    val theirs: List<String>,
)

data class HistoryEntry(
    val commit: CommitId,
    val subject: String,
    val committedAt: Instant,
    /** On the remote default branch, i.e. published or made by someone else. */
    val published: Boolean,
    /** Set when this commit is a "go back" of an earlier one. */
    val undoes: CommitId?,
    val isMerge: Boolean,
    val isRoot: Boolean,
)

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
