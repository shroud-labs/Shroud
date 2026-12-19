package com.shroudlabs.shroud.engine.runtime

import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.engine.workspace.ProjectShape
import com.shroudlabs.shroud.engine.workspace.Workspace
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

data class CompatibilityReport(
    val shape: ProjectShape,
    val coverage: PreviewCoverage,
    /** True when only part of the shared code was read (very large apps). */
    val partial: Boolean,
) {
    /** v1 edits only Compose Multiplatform apps with an Android target; anything else is refused. */
    val isSupported: Boolean
        get() = shape.isKotlinMultiplatform && shape.usesComposeMultiplatform && shape.targetsAndroid
}

/** Answers "can Shroud work on this app, and how much of it can it preview?" for a checkout. */
class CompatibilityChecker(
    private val workspace: Workspace,
    private val ioDispatcher: CoroutineDispatcher,
) {
    suspend fun check(projectId: ProjectId): CompatibilityReport = withContext(ioDispatcher) {
        val shape = workspace.inspect(projectId)
        val root = workspace.checkoutDir(projectId)
        var budget = MAX_TOTAL_BYTES
        val readable = shape.sharedKotlinFiles
            .filter { it.sizeBytes <= MAX_FILE_BYTES }
            .take(MAX_FILES)
            .takeWhile { file -> (budget - file.sizeBytes).also { budget = it } >= 0 }
        val sources = readable.map { SourceFile(it.path, File(root, it.path).readText()) }
        CompatibilityReport(
            shape = shape,
            coverage = PreviewCoverage.measure(sources),
            partial = readable.size < shape.sharedKotlinFiles.size,
        )
    }

    private companion object {
        const val MAX_FILES = 2_000
        const val MAX_FILE_BYTES = 512L * 1024
        const val MAX_TOTAL_BYTES = 16L * 1024 * 1024
    }
}
