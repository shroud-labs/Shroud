package com.shroudlabs.shroud.engine.apk

import com.shroudlabs.shroud.engine.compiler.ProjectLayout
import java.io.File

/** Android resources and manifest of one Gradle module, under the module's namespace (its `R` package). */
data class ModuleResources(
    val namespace: String,
    val resDirs: List<File>,
    val manifest: File?,
)

/** The Android application module of a wrapped app: what an APK build needs from its build file. */
data class AppModule(
    val path: String,
    val dir: File,
    val applicationId: String,
    val minSdk: Int,
    val targetSdk: Int,
    val versionCode: Int,
    val versionName: String,
    val sourceRoots: List<File>,
    val resources: ModuleResources,
    /** Other modules' resources (KMP `androidMain/res`, Android library `main/res`). */
    val libraryResources: List<ModuleResources>,
)

sealed interface AppModuleResult {
    data class Found(val app: AppModule) : AppModuleResult

    data class Unsupported(val problem: String) : AppModuleResult
}

/**
 * Reads the application module from build-file text, like `ProjectLayout` does for libraries.
 * Values may be literals or `libs.versions.x` references; anything else falls back to defaults.
 */
object AppModuleReader {
    /** Module code is dexed for API 26 (DexBuilder.MIN_API), so the APK can't promise less. */
    const val MIN_SDK_FLOOR = 26
    private const val DEFAULT_TARGET_SDK = 36

    fun read(checkout: File): AppModuleResult {
        val settings = File(checkout, "settings.gradle.kts").takeIf { it.isFile }
            ?: return AppModuleResult.Unsupported("settings.gradle.kts is missing")
        val versions = File(checkout, "gradle/libs.versions.toml").takeIf { it.isFile }?.readText()?.let(::catalogVersions).orEmpty()
        val modules = ProjectLayout.includes(settings.readText()).mapNotNull { path ->
            val dir = File(checkout, path.removePrefix(":").replace(':', '/'))
            File(dir, "build.gradle.kts").takeIf { it.isFile }?.let { Triple(path, dir, strip(it.readText())) }
        }
        val apps = modules.filter { (_, _, build) -> APPLICATION.any { it in build } }
        val (path, dir, build) = apps.singleOrNull()
            ?: return AppModuleResult.Unsupported(if (apps.isEmpty()) "No Android app module" else "More than one Android app module")
        if (MULTIPLATFORM.any { it in build }) {
            return AppModuleResult.Unsupported("The Android app module is a multiplatform module; only a separate Android app module is supported")
        }
        val manifest = File(dir, "src/main/AndroidManifest.xml").takeIf { it.isFile }
            ?: return AppModuleResult.Unsupported("$path has no src/main/AndroidManifest.xml")
        val namespace = string(build, "namespace", versions) ?: MANIFEST_PACKAGE.find(manifest.readText())?.groupValues?.get(1)
            ?: return AppModuleResult.Unsupported("$path has no namespace")
        val libraries = modules.filter { it.first != path }.mapNotNull { (_, libDir, libBuild) ->
            val sourceSet = if (MULTIPLATFORM.any { it in libBuild }) "androidMain" else "main"
            val res = File(libDir, "src/$sourceSet/res").takeIf { it.isDirectory }
            val libManifest = File(libDir, "src/$sourceSet/AndroidManifest.xml").takeIf { it.isFile }
            val libNamespace = string(libBuild, "namespace", versions)
            if (libNamespace == null || (res == null && libManifest == null)) null else ModuleResources(libNamespace, listOfNotNull(res), libManifest)
        }
        val app = AppModule(
            path = path,
            dir = dir,
            applicationId = string(build, "applicationId", versions) ?: namespace,
            minSdk = maxOf(int(build, "minSdk", versions) ?: MIN_SDK_FLOOR, MIN_SDK_FLOOR),
            targetSdk = int(build, "targetSdk", versions) ?: DEFAULT_TARGET_SDK,
            versionCode = int(build, "versionCode", versions) ?: 1,
            versionName = string(build, "versionName", versions) ?: "1.0",
            sourceRoots = listOf("kotlin", "java").map { File(dir, "src/main/$it") }.filter { it.isDirectory },
            resources = ModuleResources(namespace, listOfNotNull(File(dir, "src/main/res").takeIf { it.isDirectory }), manifest),
            libraryResources = libraries,
        )
        return AppModuleResult.Found(app)
    }

    private fun expression(build: String, name: String): String? =
        Regex("""(?<![\w.])$name\s*=\s*([^\n]+)""").find(build)?.groupValues?.get(1)?.trim()

    private fun string(build: String, name: String, versions: Map<String, String>): String? {
        val expr = expression(build, name) ?: return null
        return QUOTED.find(expr)?.groupValues?.get(1) ?: catalogValue(expr, versions)
    }

    private fun int(build: String, name: String, versions: Map<String, String>): Int? {
        val expr = expression(build, name) ?: return null
        catalogValue(expr, versions)?.toIntOrNull()?.let { return it }
        // `System.getenv("BUILD_NUMBER")?.toIntOrNull() ?: 1` → the literal fallback.
        return INT.findAll(expr.replace(QUOTED, "")).lastOrNull()?.value?.toIntOrNull()
    }

    private fun catalogValue(expr: String, versions: Map<String, String>): String? =
        CATALOG_REF.find(expr)?.groupValues?.get(1)?.let { versions[accessor(it)] }

    internal fun catalogVersions(toml: String): Map<String, String> {
        var inVersions = false
        val found = mutableMapOf<String, String>()
        toml.lineSequence().map { it.substringBefore('#').trim() }.forEach { line ->
            if (line.startsWith("[")) inVersions = line == "[versions]"
            else if (inVersions) VERSION_ENTRY.find(line)?.let { found[accessor(it.groupValues[1])] = it.groupValues[2] }
        }
        return found
    }

    private fun accessor(key: String) = key.replace('-', '.').replace('_', '.').lowercase()

    private fun strip(build: String) = build.lineSequence().map { it.substringBefore("//") }.joinToString("\n")

    private val QUOTED = Regex(""""([^"]*)"""")
    private val INT = Regex("""\b\d+\b""")
    private val CATALOG_REF = Regex("""\blibs\.versions\.([\w.]+?)\.get\(\)""")
    private val VERSION_ENTRY = Regex("""^([\w.-]+)\s*=\s*"([^"]*)"""")
    private val MANIFEST_PACKAGE = Regex("""\bpackage\s*=\s*"([^"]+)"""")
    private val MULTIPLATFORM = listOf("kotlin.multiplatform", "kotlin(\"multiplatform\")", "kotlinMultiplatform")
    private val APPLICATION = listOf("com.android.application", "android.application", "androidApplication")
}
