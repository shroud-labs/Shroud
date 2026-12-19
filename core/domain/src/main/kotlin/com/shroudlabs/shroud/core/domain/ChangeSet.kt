package com.shroudlabs.shroud.core.domain

/** What the agent produced for one [ChangeRequest]; [commit] is set once it is saved. */
data class ChangeSet(
    val requestId: ChangeRequestId,
    val summary: String,
    val commitMessage: String,
    val files: List<FileChange>,
    val commit: CommitId?,
)

data class FileChange(
    val path: String,
    val kind: FileChangeKind,
)

enum class FileChangeKind { Added, Modified, Deleted }
