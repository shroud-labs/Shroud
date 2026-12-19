package com.shroudlabs.shroud.engine.workspace

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProjectShapeReaderTest {
    private fun shapeOf(files: Map<String, String>): ProjectShape {
        val root = Files.createTempDirectory("shape").toFile()
        try {
            files.forEach { (path, text) -> File(root, path).apply { parentFile.mkdirs() }.writeText(text) }
            return ProjectShapeReader.read(root, FileIndexer.index(root))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun composeMultiplatformAppViaVersionCatalog() {
        val shape = shapeOf(
            mapOf(
                "gradle/libs.versions.toml" to """
                    [plugins]
                    kotlinMultiplatform = { id = "org.jetbrains.kotlin.multiplatform", version.ref = "kotlin" }
                    composeMultiplatform = { id = "org.jetbrains.compose", version.ref = "compose" }
                """.trimIndent(),
                "composeApp/build.gradle.kts" to """
                    kotlin {
                        androidTarget()
                        listOf(iosArm64(), iosSimulatorArm64()).forEach { }
                    }
                """.trimIndent(),
                "composeApp/src/commonMain/kotlin/app/App.kt" to "",
                "composeApp/src/androidMain/kotlin/app/Main.kt" to "",
                "shroud.yaml" to "version: 1",
            ),
        )
        assertTrue(shape.isKotlinMultiplatform)
        assertTrue(shape.usesComposeMultiplatform)
        assertTrue(shape.targetsAndroid)
        assertTrue(shape.targetsIos)
        assertTrue(shape.hasShroudConfig)
        assertEquals(listOf("composeApp/src/commonMain/kotlin/app/App.kt"), shape.sharedKotlinFiles.map { it.path })
    }

    @Test
    fun plainAndroidAppIsNotMultiplatform() {
        val shape = shapeOf(
            mapOf(
                "app/build.gradle.kts" to "plugins { id(\"com.android.application\"); id(\"org.jetbrains.kotlin.android\") }",
                "app/src/main/kotlin/app/Main.kt" to "",
            ),
        )
        assertFalse(shape.isKotlinMultiplatform)
        assertFalse(shape.usesComposeMultiplatform)
        assertTrue(shape.targetsAndroid)
        assertFalse(shape.targetsIos)
        assertFalse(shape.hasShroudConfig)
        assertTrue(shape.sharedKotlinFiles.isEmpty())
    }
}
