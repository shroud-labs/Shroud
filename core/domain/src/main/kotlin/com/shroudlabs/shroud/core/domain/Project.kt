package com.shroudlabs.shroud.core.domain

import kotlin.time.Instant

data class Project(
    val id: ProjectId,
    val name: String,
    val repo: RepoRef,
    val origin: ProjectOrigin,
    val defaultBranch: String,
    val createdAt: Instant,
    val lastGoodCommit: CommitId?,
    val status: ProjectStatus = ProjectStatus.Ready,
)

data class RepoRef(
    val owner: String,
    val name: String,
) {
    val fullName: String get() = "$owner/$name"
}

enum class ProjectOrigin { Template, Imported }

enum class ProjectStatus {
    /** Created on the device, but its GitHub repo isn't created, pushed or protected yet. */
    SettingUp,
    Ready,
}
