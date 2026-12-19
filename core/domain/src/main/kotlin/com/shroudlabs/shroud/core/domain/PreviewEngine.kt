package com.shroudlabs.shroud.core.domain

import kotlinx.coroutines.flow.Flow

/** Interpreted (play) or compiled in a separate process (dev). The render surface is engine-owned. */
interface PreviewEngine {
    suspend fun validate(projectId: ProjectId): List<Diagnostic>

    suspend fun load(projectId: ProjectId): PreviewLoadResult

    /** Crashes and hangs of the wrapped app while it runs, already contained by the engine. */
    val runtimeFailures: Flow<FailureReason>
}

sealed interface PreviewLoadResult {
    data object Ready : PreviewLoadResult

    data class Invalid(val diagnostics: List<Diagnostic>) : PreviewLoadResult
}
