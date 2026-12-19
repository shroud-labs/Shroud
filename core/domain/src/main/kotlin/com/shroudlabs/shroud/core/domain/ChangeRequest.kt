package com.shroudlabs.shroud.core.domain

import kotlin.time.Instant

data class ChangeRequest(
    val id: ChangeRequestId,
    val projectId: ProjectId,
    val instruction: String,
    val inputMode: InputMode,
    val selection: NodeSelection?,
    val requestedAt: Instant,
)

enum class InputMode { Voice, Typed }

/** The component the user pointed at, which resolves "here" in the instruction. */
data class NodeSelection(
    val nodeId: NodeId,
    val range: SourceRange?,
)

/** Lines and columns are 1-based, end inclusive. */
data class SourceRange(
    val path: String,
    val startLine: Int,
    val startColumn: Int,
    val endLine: Int,
    val endColumn: Int,
)
