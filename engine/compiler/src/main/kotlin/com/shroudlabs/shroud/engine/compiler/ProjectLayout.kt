package com.shroudlabs.shroud.engine.compiler

import java.io.File

/**
 * One Gradle module of the wrapped app, as far as an Android compile needs it. [commonRoots] are
 * `commonMain` source dirs, [platformRoots] the Android ones (`androidMain`, or `main` for a plain
 * Android library). [dependsOn] holds other compiled modules' names.
 */
data class SourceModule(
    val name: String,
    val dir: File,
    val commonRoots: List<File>,
    val platformRoots: List<File>,
    val dependsOn: List<String>,
) {
    val isMultiplatform: Boolean get() = commonRoots.isNotEmpty()

    /** Adds generated sources (the `Res` accessors) to the shared code, or to the only source set. */
    fun withGenerated(root: File): SourceModule =
        if (isMultiplatform) copy(commonRoots = commonRoots + root) else copy(platformRoots = platformRoots + root)

    fun sources(roots: List<File>): List<File> = roots.flatMap { root ->
        root.walkTopDown().filter { it.isFile && it.extension == "kt" }.sortedBy { it.path }.toList()
    }
}

sealed interface LayoutResult {
    /** Modules in compile order: every module comes after the modules it depends on. */
    data class Ok(val modules: List<SourceModule>) : LayoutResult

    data class Invalid(val problem: String) : LayoutResult
}

/**
 * Reads the module graph from build-file text, without Gradle. Android application modules are
 * skipped: Shroud embeds the root composable, and their `MainActivity`, `R` and `BuildConfig`
 * only exist in a real build.
 */
object ProjectLayout {
    fun read(checkout: File): LayoutResult {
        val settings = File(checkout, "settings.gradle.kts")
        if (!settings.isFile) return LayoutResult.Invalid("settings.gradle.kts is missing")
        val included = includes(settings.readText())
        val candidates = included.mapNotNull { path -> module(checkout, path) }
        if (candidates.isEmpty()) return LayoutResult.Invalid("No module with Kotlin sources for Android")
        val names = candidates.map { it.name }.toSet()
        val modules = candidates.map { m -> m.copy(dependsOn = m.dependsOn.filter { it in names && it != m.name }) }
        return order(modules)
    }

    internal fun includes(settings: String): List<String> {
        val text = settings.lineSequence().map { it.substringBefore("//") }.joinToString("\n")
        return INCLUDE.findAll(text).flatMap { call -> QUOTED.findAll(call.groupValues[1]).map { it.groupValues[1] } }
            .map { if (it.startsWith(":")) it else ":$it" }
            .distinct()
            .toList()
    }

    private fun module(checkout: File, path: String): SourceModule? {
        val dir = File(checkout, path.removePrefix(":").replace(':', '/'))
        val build = File(dir, "build.gradle.kts").takeIf { it.isFile }?.readText() ?: return null
        val multiplatform = MULTIPLATFORM.any { it in build }
        if (!multiplatform && APPLICATION.any { it in build }) return null
        val common = if (multiplatform) roots(dir, "commonMain") else emptyList()
        val platform = if (multiplatform) roots(dir, "androidMain") else roots(dir, "main")
        if (common.isEmpty() && platform.isEmpty()) return null
        return SourceModule(path, dir, common, platform, projectDependencies(build))
    }

    private fun roots(dir: File, sourceSet: String): List<File> =
        listOf("kotlin", "java").map { File(dir, "src/$sourceSet/$it") }.filter { root ->
            root.isDirectory && root.walkTopDown().any { it.isFile && it.extension == "kt" }
        }

    /** `project(":a:b")` and type-safe `projects.a.bC` (accessors are camelCase of kebab-case names). */
    internal fun projectDependencies(build: String): List<String> {
        val explicit = PROJECT_CALL.findAll(build).map { it.groupValues[1] }
        val accessors = PROJECT_ACCESSOR.findAll(build).map { match ->
            ":" + match.groupValues[1].split('.').joinToString(":") { segment ->
                segment.replace(Regex("([a-z0-9])([A-Z])")) { "${it.groupValues[1]}-${it.groupValues[2].lowercase()}" }
            }
        }
        return (explicit + accessors).distinct().toList()
    }

    private fun order(modules: List<SourceModule>): LayoutResult {
        val byName = modules.associateBy { it.name }
        val done = linkedMapOf<String, SourceModule>()
        val visiting = mutableSetOf<String>()
        fun visit(m: SourceModule): String? {
            if (m.name in done) return null
            if (!visiting.add(m.name)) return "Modules depend on each other in a cycle through ${m.name}"
            for (dep in m.dependsOn) visit(byName.getValue(dep))?.let { return it }
            visiting -= m.name
            done[m.name] = m
            return null
        }
        modules.forEach { m -> visit(m)?.let { return LayoutResult.Invalid(it) } }
        return LayoutResult.Ok(done.values.toList())
    }

    private val INCLUDE = Regex("""\binclude\s*\(([^)]*)\)""")
    private val QUOTED = Regex(""""([^"]+)"""")
    private val PROJECT_CALL = Regex("""\bproject\(\s*"(:[^"]+)"\s*\)""")
    private val PROJECT_ACCESSOR = Regex("""\bprojects\.([A-Za-z][A-Za-z0-9]*(?:\.[A-Za-z][A-Za-z0-9]*)*)""")
    private val MULTIPLATFORM = listOf("kotlin.multiplatform", "kotlin(\"multiplatform\")", "kotlinMultiplatform")
    private val APPLICATION = listOf("com.android.application", "android.application", "androidApplication")
}
