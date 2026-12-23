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

/** A library of `gradle/platform.versions.toml` as an app declares it, under the catalog's [alias]. */
data class PlatformLibrary(val alias: String, val coordinate: Coordinate, val version: String)

/**
 * The libraries Shroud bundles for wrapped apps: the resolved closure of `gradle/platform.versions.toml`
 * for Android, written by the build as `toolchain/platform.json`. KMP root coordinates
 * (`io.ktor:ktor-client-core`) and their Android variants (`ktor-client-core-jvm`) are both listed.
 * [catalog] holds only the catalog's own entries, the ones an app adds to its build.
 */
class PlatformManifest(
    val kotlinVersion: String,
    val libraries: Map<Coordinate, String>,
    val catalog: List<PlatformLibrary> = emptyList(),
) {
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
                val (group, module, version) = coordinate(line)
                Coordinate(group, module) to version
            }
            val catalog = file.catalog.map { entry ->
                val (group, module, version) = coordinate(entry.library)
                PlatformLibrary(entry.alias, Coordinate(group, module), version)
            }
            return PlatformManifest(file.kotlin, libraries, catalog)
        }

        private fun coordinate(line: String): List<String> = line.split(':').also { parts ->
            require(parts.size == 3 && parts.none { it.isEmpty() }) { "Bad platform coordinate: $line" }
        }
    }
}

@Serializable
private class ManifestFile(val kotlin: String, val libraries: List<String>, val catalog: List<CatalogEntry> = emptyList())

@Serializable
private class CatalogEntry(val alias: String, val library: String)
