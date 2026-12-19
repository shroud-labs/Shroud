package com.shroudlabs.shroud.engine.workspace

import java.io.File

/** The files of a checkout, sorted by path, without build output or VCS/IDE folders. */
data class FileIndex(
    val files: List<IndexedFile>,
    val truncated: Boolean,
) {
    val kotlinSources: List<IndexedFile> get() = files.filter { it.isKotlinSource }
}

data class IndexedFile(
    val path: String,
    val sizeBytes: Long,
) {
    val isKotlinSource: Boolean get() = path.endsWith(".kt")
}

internal object FileIndexer {
    const val MAX_FILES = 10_000

    private val SKIPPED_DIRS = setOf(
        ".git", ".gradle", ".idea", ".kotlin", "build", "xcuserdata", "DerivedData", "Pods", "node_modules",
    )

    fun index(root: File): FileIndex {
        val files = root.walkTopDown()
            .onEnter { it == root || it.name !in SKIPPED_DIRS }
            .filter { it.isFile }
            .take(MAX_FILES + 1)
            .map { IndexedFile(it.relativeTo(root).invariantSeparatorsPath, it.length()) }
            .toList()
        return FileIndex(
            files = files.take(MAX_FILES).sortedBy { it.path },
            truncated = files.size > MAX_FILES,
        )
    }
}
