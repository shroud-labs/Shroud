package com.shroudlabs.shroud.engine.workspace

import java.io.File

/** What a checkout's Gradle files say about it. Heuristic: it reads build scripts as text. */
data class ProjectShape(
    val isKotlinMultiplatform: Boolean,
    val usesComposeMultiplatform: Boolean,
    val targetsAndroid: Boolean,
    val targetsIos: Boolean,
    val hasShroudConfig: Boolean,
    /** Kotlin files in `commonMain` source sets: the UI Shroud could preview. */
    val sharedKotlinFiles: List<IndexedFile>,
)

internal object ProjectShapeReader {
    private const val MAX_BUILD_FILE_BYTES = 256 * 1024

    private val KMP = listOf("org.jetbrains.kotlin.multiplatform", "kotlin(\"multiplatform\")")
    private val COMPOSE_MP = listOf("org.jetbrains.compose", "compose.multiplatform", "composeMultiplatform")
    private val ANDROID = listOf(
        "androidTarget",
        "com.android.kotlin.multiplatform.library",
        "androidLibrary {",
        "com.android.application",
        "androidApplication",
    )
    private val IOS = Regex("\\bios(?:X64|Arm64|SimulatorArm64)\\b|\\bios\\(\\)")
    private val COMMON_MAIN_KOTLIN = Regex("(?:^|/)src/commonMain/kotlin/.+\\.kt$")

    fun read(root: File, index: FileIndex): ProjectShape {
        val buildText = index.files
            .filter { it.isBuildFile() && it.sizeBytes <= MAX_BUILD_FILE_BYTES }
            .joinToString("\n") { File(root, it.path).readText() }
        return ProjectShape(
            isKotlinMultiplatform = KMP.any { it in buildText },
            usesComposeMultiplatform = COMPOSE_MP.any { it in buildText },
            targetsAndroid = ANDROID.any { it in buildText },
            targetsIos = IOS.containsMatchIn(buildText),
            hasShroudConfig = index.files.any { it.path == ShroudConfig.FILE_NAME },
            sharedKotlinFiles = index.files.filter { COMMON_MAIN_KOTLIN.containsMatchIn(it.path) },
        )
    }

    private fun IndexedFile.isBuildFile(): Boolean {
        val name = path.substringAfterLast('/')
        return name.endsWith(".gradle.kts") || name.endsWith(".gradle") || name == "libs.versions.toml"
    }
}
