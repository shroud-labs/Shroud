package com.shroudlabs.shroud.core.domain

import kotlinx.coroutines.flow.Flow

/** Runs the compiled app in a separate process. The render surface is engine-owned. */
interface PreviewEngine {
    suspend fun load(projectId: ProjectId): PreviewLoadResult

    /** Runs the last build that started cleanly again in a fresh process, e.g. after a crash. */
    suspend fun restart(): PreviewLoadResult

    /** A small JPEG of what the running app shows, or null when nothing runs or it can't be drawn. */
    suspend fun snapshot(): ByteArray?

    /** Crashes and hangs of the wrapped app while it runs, already contained by the engine. */
    val runtimeFailures: Flow<FailureReason>
}

sealed interface PreviewLoadResult {
    data object Ready : PreviewLoadResult

    data class Invalid(val diagnostics: List<Diagnostic>) : PreviewLoadResult

    /** The code compiles but couldn't be run: compiler broke, no entry found, crashed or hung on start. */
    data class Failed(val reason: FailureReason) : PreviewLoadResult
}
