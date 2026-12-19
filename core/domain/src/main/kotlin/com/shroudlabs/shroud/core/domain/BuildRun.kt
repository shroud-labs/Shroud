package com.shroudlabs.shroud.core.domain

import kotlin.time.Instant

/** A CI run on the wrapped app's repo, e.g. a GitHub Actions workflow run. */
data class BuildRun(
    val id: Long,
    val commit: CommitId,
    val status: BuildStatus,
    val url: String,
    val startedAt: Instant?,
)

enum class BuildStatus {
    Queued,
    Running,
    Succeeded,
    Failed,
    Cancelled,
    ;

    val isFinished: Boolean get() = this == Succeeded || this == Failed || this == Cancelled
}
