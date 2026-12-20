package com.shroudlabs.shroud.core.domain

import kotlin.time.Instant

data class Project(
    val id: ProjectId,
    val name: String,
    /** Null while the app lives only on this phone; set once it is connected to GitHub (P5). */
    val repo: RepoRef?,
    val origin: ProjectOrigin,
    val defaultBranch: String,
    val createdAt: Instant,
    val lastGoodCommit: CommitId?,
)

data class RepoRef(
    val owner: String,
    val name: String,
) {
    val fullName: String get() = "$owner/$name"
}

enum class ProjectOrigin { Template, Imported }
