package com.shroudlabs.shroud.engine.libraries

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

data class Coordinate(val group: String, val module: String) {
    override fun toString(): String = "$group:$module"
}

sealed interface PlatformMatch {
    /** Shroud bundles this library; compiled code runs against [platformVersion]. */
    data class Provided(val platformVersion: String) : PlatformMatch

    /** The app asks for a newer version than Shroud bundles, so it may call code that isn't there. */
    data class NewerThanPlatform(val requested: String, val platformVersion: String) : PlatformMatch

    /** Not bundled: the library has to be downloaded (C5). */
    data object NotInPlatform : PlatformMatch
}

/**
 * The libraries Shroud bundles for wrapped apps: the resolved closure of `gradle/platform.versions.toml`
 * for Android, written by the build as `toolchain/platform.json`. KMP root coordinates
 * (`io.ktor:ktor-client-core`) and their Android variants (`ktor-client-core-jvm`) are both listed.
 */
class PlatformManifest(val kotlinVersion: String, val libraries: Map<Coordinate, String>) {
    fun match(group: String, module: String, version: String?): PlatformMatch {
        val platform = libraries[Coordinate(group, module)]
            ?: kotlinVersion.takeIf { group == KOTLIN_GROUP && module in MERGED_INTO_STDLIB }
            ?: return PlatformMatch.NotInPlatform
        return if (version != null && MavenVersion.compare(version, platform) > 0) {
            PlatformMatch.NewerThanPlatform(version, platform)
        } else {
            PlatformMatch.Provided(platform)
        }
    }

    companion object {
        private const val KOTLIN_GROUP = "org.jetbrains.kotlin"

        // Merged into kotlin-stdlib since Kotlin 1.8; older apps still declare them.
        private val MERGED_INTO_STDLIB = setOf("kotlin-stdlib-jdk7", "kotlin-stdlib-jdk8", "kotlin-stdlib-common")

        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): PlatformManifest {
            val file = json.decodeFromString<ManifestFile>(text)
            val libraries = file.libraries.associate { line ->
                val parts = line.split(':')
                require(parts.size == 3 && parts.none { it.isEmpty() }) { "Bad platform coordinate: $line" }
                Coordinate(parts[0], parts[1]) to parts[2]
            }
            return PlatformManifest(file.kotlin, libraries)
        }
    }
}

@Serializable
private class ManifestFile(val kotlin: String, val libraries: List<String>)
