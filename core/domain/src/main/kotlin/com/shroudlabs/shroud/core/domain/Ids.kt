package com.shroudlabs.shroud.core.domain

@JvmInline
value class ProjectId(val value: String)

@JvmInline
value class ChangeRequestId(val value: String)

@JvmInline
value class CommitId(val value: String)

/** Stable id the template writes with `Modifier.shroudId(...)`, e.g. `home/title`. */
@JvmInline
value class NodeId(val value: String)
