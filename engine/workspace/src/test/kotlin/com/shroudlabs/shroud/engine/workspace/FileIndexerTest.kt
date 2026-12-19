package com.shroudlabs.shroud.engine.workspace

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class FileIndexerTest {
    @Test
    fun listsSourceFilesSortedAndSkipsBuildOutput() {
        val root = Files.createTempDirectory("index").toFile()
        try {
            listOf("b/HomeContent.kt", "a/App.kt", "build/x.class", ".git/HEAD", "c/build/y", ".gradle/z", "shroud.yaml").forEach {
                File(root, it).apply { parentFile.mkdirs() }.writeText("12345")
            }
            val index = FileIndexer.index(root)
            assertEquals(listOf("a/App.kt", "b/HomeContent.kt", "shroud.yaml"), index.files.map { it.path })
            assertEquals(listOf("a/App.kt", "b/HomeContent.kt"), index.kotlinSources.map { it.path })
            assertEquals(5L, index.files.first().sizeBytes)
            assertFalse(index.truncated)
        } finally {
            root.deleteRecursively()
        }
    }
}
