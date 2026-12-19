package com.shroudlabs.shroud.engine.libraries

import java.io.File

/** A library an app declares; [version] is null when a BOM or plugin decides it. */
data class DeclaredLibrary(val group: String, val module: String, val version: String?) {
    val coordinate: Coordinate get() = Coordinate(group, module)
}

/** What an app's build files and sources say about running it on the phone. Read as text, not by Gradle. */
data class AppBuild(
    /** Libraries the app's Android and shared code use, without test, debug-only and other-platform ones. */
    val libraries: List<DeclaredLibrary>,
    val kotlinVersion: String?,
    val usesKsp: Boolean,
    val usesKapt: Boolean,
    val hasNativeCode: Boolean,
    /** `startKoin` in shared or Android code: Koin then starts with the Activity, which Shroud doesn't run. */
    val startsKoinOutsideComposables: Boolean,
)

internal object AppBuildReader {
    private const val MAX_FILE_BYTES = 512L * 1024
    private val KOTLIN_PLUGINS = listOf("org.jetbrains.kotlin.multiplatform", "org.jetbrains.kotlin.android")
    private const val COMPOSE_PLUGIN = "org.jetbrains.compose"

    private val COMMENTS = Regex("""/\*[\s\S]*?\*/|(?m)(?:^|\s)//.*$""")
    // Source sets that never reach Android: tests and the other platforms' targets.
    private val SKIPPED_BLOCK = Regex(
        """\b(?:val\s+)?(\w*Test\w*|(?:ios|apple|native|macos|watchos|tvos|linux|mingw|js|wasm|desktop|jvm)\w*Main)\b""" +
            """(?:\.dependencies|\s+by\s+getting|\s+by\s+creating)?\s*\{""",
    )
    private val DEPENDENCY = Regex(
        """\b(\w*(?:[Ii]mplementation|[Aa]pi|[Cc]ompileOnly|[Rr]untimeOnly))\s*\(\s*""" +
            """((?:enforcedPlatform|platform)\s*\()?\s*(libs\.[\w.]+|compose\.[\w.]+|"[^"]+")""",
    )
    private val SKIPPED_CONFIGURATION = Regex(
        """(?i)test|^debug|^(?:ios|apple|native|macos|watchos|tvos|linux|mingw|js|wasm|desktop|jvm)\w*Main""",
    )
    private val KSP = Regex("""com\.google\.devtools\.ksp|libs\.plugins\.[\w.]*\bksp\b|\bksp\w*\s*\(|"ksp\w*"""")
    private val KAPT = Regex("""kotlin\(\s*"kapt"\s*\)|kotlin-kapt|libs\.plugins\.[\w.]*\bkapt\b|\bkapt\w*\s*\(|"kapt\w*"""")
    private val NATIVE_BUILD = Regex("""\bexternalNativeBuild\b""")
    private val KOTLIN_PLUGIN_INLINE = Regex("""kotlin\(\s*"(?:multiplatform|android)"\s*\)\s*\.?\s*version\s*\(?\s*"([^"]+)"""")
    private val COMPOSE_PLUGIN_INLINE = Regex("""id\(\s*"org\.jetbrains\.compose"\s*\)\s*\.?\s*version\s*\(?\s*"([^"]+)"""")
    // Older templates keep versions in gradle.properties and read them with `extra["compose.version"]`.
    private val COMPOSE_VERSION_PROPERTIES = listOf("compose.version", "compose_version", "composeVersion")
    private val KOTLIN_VERSION_PROPERTIES = listOf("kotlin.version", "kotlin_version", "kotlinVersion")
    private val START_KOIN = Regex("""\bstartKoin\s*[({]""")
    private val ANDROID_OR_SHARED_SOURCE = Regex("""(?:^|/)src/(?:commonMain|androidMain|main)/""")

    /** CMP Gradle plugin accessors (`compose.material3`) → Maven modules, versioned by the plugin. */
    private val COMPOSE_ACCESSORS = mapOf(
        "runtime" to "org.jetbrains.compose.runtime:runtime",
        "foundation" to "org.jetbrains.compose.foundation:foundation",
        "material" to "org.jetbrains.compose.material:material",
        "material3" to "org.jetbrains.compose.material3:material3",
        "ui" to "org.jetbrains.compose.ui:ui",
        "animation" to "org.jetbrains.compose.animation:animation",
        "materialIconsExtended" to "org.jetbrains.compose.material:material-icons-extended",
        "components.resources" to "org.jetbrains.compose.components:components-resources",
        "components.uiToolingPreview" to "org.jetbrains.compose.components:components-ui-tooling-preview",
        "preview" to "org.jetbrains.compose.ui:ui-tooling-preview",
    )

    fun read(root: File, paths: List<String>): AppBuild {
        fun text(path: String): String? = File(root, path).takeIf { it.isFile && it.length() <= MAX_FILE_BYTES }?.readText()
        val catalog = paths.firstOrNull { it == "gradle/libs.versions.toml" }?.let(::text)
            ?.let(VersionCatalog::parse) ?: VersionCatalog.EMPTY
        val scripts = paths.filter { it.endsWith(".gradle.kts") || it.endsWith(".gradle") }
        val buildText = scripts.filterNot { it.substringAfterLast('/').startsWith("settings.") }
            .mapNotNull(::text)
            .joinToString("\n") { COMMENTS.replace(it, "") }
        val pluginText = scripts.mapNotNull(::text).joinToString("\n") { COMMENTS.replace(it, "") }
        val properties = paths.firstOrNull { it == "gradle.properties" }?.let(::text)?.let(::properties).orEmpty()
        val composeVersion = catalog.plugins[COMPOSE_PLUGIN]
            ?: COMPOSE_PLUGIN_INLINE.find(pluginText)?.groupValues?.get(1)
            ?: COMPOSE_VERSION_PROPERTIES.firstNotNullOfOrNull { properties[it] }

        val libraries = linkedMapOf<Coordinate, DeclaredLibrary>()
        DEPENDENCY.findAll(withoutSkippedBlocks(buildText)).forEach { match ->
            val (configuration, platformCall, notation) = match.destructured
            if (platformCall.isNotEmpty() || SKIPPED_CONFIGURATION.containsMatchIn(configuration)) return@forEach
            resolve(notation, catalog, composeVersion).forEach { libraries.putIfAbsent(it.coordinate, it) }
        }
        val kotlinVersion = KOTLIN_PLUGINS.firstNotNullOfOrNull { catalog.plugins[it] }
            ?: KOTLIN_PLUGIN_INLINE.find(pluginText)?.groupValues?.get(1)
            ?: KOTLIN_VERSION_PROPERTIES.firstNotNullOfOrNull { properties[it] }
        val startsKoin = paths.asSequence()
            .filter { it.endsWith(".kt") && ANDROID_OR_SHARED_SOURCE.containsMatchIn(it) }
            .any { path -> text(path)?.let(START_KOIN::containsMatchIn) == true }
        return AppBuild(
            libraries = libraries.values.toList(),
            kotlinVersion = kotlinVersion,
            usesKsp = KSP.containsMatchIn(buildText),
            usesKapt = KAPT.containsMatchIn(buildText),
            hasNativeCode = NATIVE_BUILD.containsMatchIn(buildText) ||
                paths.any { it.endsWith(".so") || it.endsWith("/CMakeLists.txt") || it.endsWith("/Android.mk") },
            startsKoinOutsideComposables = startsKoin,
        )
    }

    private fun properties(text: String): Map<String, String> = text.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("!") }
        .mapNotNull { line ->
            val split = line.indexOfFirst { it == '=' || it == ':' }.takeIf { it > 0 } ?: return@mapNotNull null
            line.substring(0, split).trim() to line.substring(split + 1).trim()
        }
        .toMap()

    private fun resolve(notation: String, catalog: VersionCatalog, composeVersion: String?): List<DeclaredLibrary> = when {
        notation.startsWith("\"") -> {
            val parts = notation.trim('"').split(':')
            if (parts.size >= 2) listOf(DeclaredLibrary(parts[0], parts[1], parts.getOrNull(2))) else emptyList()
        }
        notation.startsWith("compose.") -> COMPOSE_ACCESSORS[notation.removePrefix("compose.")]
            ?.split(':')?.let { listOf(DeclaredLibrary(it[0], it[1], composeVersion)) }.orEmpty()
        notation.startsWith("libs.bundles.") -> catalog.bundles[notation.removePrefix("libs.bundles.").lowercase()]
            .orEmpty().mapNotNull { catalog.libraries[it] }
        notation.startsWith("libs.plugins.") || notation.startsWith("libs.versions.") -> emptyList()
        else -> listOfNotNull(catalog.libraries[notation.removePrefix("libs.").lowercase()])
    }

    /** Drops test and non-Android source set blocks (brace-matched) so their dependencies don't count. */
    internal fun withoutSkippedBlocks(text: String): String {
        val out = StringBuilder()
        var from = 0
        while (true) {
            val match = SKIPPED_BLOCK.find(text, from) ?: break
            out.append(text, from, match.range.first)
            var depth = 0
            var end = match.range.last
            while (end < text.length) {
                when (text[end]) {
                    '{' -> depth++
                    '}' -> if (--depth == 0) break
                }
                end++
            }
            from = minOf(end + 1, text.length)
        }
        return out.append(text, from, text.length).toString()
    }
}
