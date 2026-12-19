package com.shroudlabs.shroud.core.domain

/** Git operations on a project's checkout. Never force-pushes. */
interface GitRepository {
    suspend fun clone(project: Project)

    /** Creates and checks out `shroud/<date>-<slug>` and returns its name. */
    suspend fun startSession(projectId: ProjectId, slug: String): String

    suspend fun head(projectId: ProjectId): CommitId?

    /** Stages everything and commits after the secret scan passes. */
    suspend fun commit(projectId: ProjectId, message: String): CommitResult

    suspend fun fetch(projectId: ProjectId): RemoteStatus

    /** Fetches first; a moved remote branch is [PushResult.Rejected], not an overwrite. */
    suspend fun push(projectId: ProjectId): PushResult

    suspend fun revert(projectId: ProjectId, commit: CommitId): CommitId
}

sealed interface CommitResult {
    data class Committed(val commit: CommitId) : CommitResult

    data object NothingToCommit : CommitResult

    data class BlockedBySecrets(val paths: List<String>) : CommitResult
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

    data object Offline : PushResult
}
