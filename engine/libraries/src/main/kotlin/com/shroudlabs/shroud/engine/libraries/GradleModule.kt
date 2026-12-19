package com.shroudlabs.shroud.engine.libraries

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

/** A dependency as metadata states it; [version] is null when a BOM or the platform decides it. */
internal data class Requested(val coordinate: Coordinate, val version: String?)

/**
 * What one library version contributes to an Android app: the files to put on the classpath and
 * what it depends on. A KMP root module publishes its Android variant as another module
 * (`coil-compose` → `coil-compose-android`): its node has no files and depends on that module.
 */
internal data class LibraryNode(
    val dependencies: List<Requested>,
    val files: List<String>,
)

/** Gradle module metadata (`.module` files, format 1.1). */
internal object GradleModule {
    private val json = Json { ignoreUnknownKeys = true }

    /** The node for the best Android runtime variant, or null when the library has none. */
    fun androidNode(text: String): LibraryNode? {
        val variant = json.decodeFromString<ModuleFile>(text).variants
            .filter { it.isAndroidCandidate() }
            .maxByOrNull { it.score() } ?: return null
        variant.availableAt?.let { at ->
            return LibraryNode(listOf(Requested(Coordinate(at.group, at.module), at.version)), files = emptyList())
        }
        val dependencies = variant.dependencies
            .filterNot { it.attributes[CATEGORY]?.content in BOM_CATEGORIES }
            .map { Requested(Coordinate(it.group, it.module), it.version?.let { v -> v.strictly ?: v.requires ?: v.prefers }) }
        return LibraryNode(dependencies, variant.files.map { it.url })
    }

    private fun Variant.attribute(name: String): String? = attributes[name]?.content

    private fun Variant.isAndroidCandidate(): Boolean =
        attribute(CATEGORY) in setOf(null, "library") &&
            attribute(USAGE) in setOf("java-runtime", "java-api") &&
            attribute(PLATFORM) in setOf(null, "androidJvm", "jvm") &&
            attribute(ENVIRONMENT) in setOf(null, "android", "standard-jvm")

    private fun Variant.score(): Int {
        var score = 0
        if (attribute(USAGE) == "java-runtime") score += 1
        score += when {
            attribute(PLATFORM) == "androidJvm" || attribute(ENVIRONMENT) == "android" -> 8
            attribute(PLATFORM) == null -> 4
            else -> 2
        }
        when (attribute(BUILD_TYPE)) {
            "release" -> score += 16
            null -> {}
            else -> score -= 32
        }
        return score
    }

    private const val CATEGORY = "org.gradle.category"
    private const val USAGE = "org.gradle.usage"
    private const val PLATFORM = "org.jetbrains.kotlin.platform.type"
    private const val ENVIRONMENT = "org.gradle.jvm.environment"
    private const val BUILD_TYPE = "com.android.build.api.attributes.BuildTypeAttr"
    private val BOM_CATEGORIES = setOf("platform", "enforced-platform")
}

@Serializable
private class ModuleFile(val variants: List<Variant> = emptyList())

@Serializable
private class Variant(
    val name: String,
    val attributes: Map<String, JsonPrimitive> = emptyMap(),
    @SerialName("available-at") val availableAt: AvailableAt? = null,
    val dependencies: List<Dependency> = emptyList(),
    val files: List<VariantFile> = emptyList(),
)

@Serializable
private class AvailableAt(val group: String, val module: String, val version: String)

@Serializable
private class Dependency(
    val group: String,
    val module: String,
    val version: VersionConstraint? = null,
    val attributes: Map<String, JsonPrimitive> = emptyMap(),
)

@Serializable
private class VersionConstraint(val requires: String? = null, val strictly: String? = null, val prefers: String? = null)

@Serializable
private class VariantFile(val name: String, val url: String)
