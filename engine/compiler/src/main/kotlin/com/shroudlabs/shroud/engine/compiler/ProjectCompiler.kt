package com.shroudlabs.shroud.engine.compiler

import com.shroudlabs.shroud.core.domain.Diagnostic
import com.shroudlabs.shroud.core.domain.Severity
import java.io.File
import java.security.MessageDigest

/**
 * What one project compile produced. [modules] lists dex in compile order; empty when anything failed.
 * [resources]: the files the app reads at run time (Compose resources, Java resources, assets), or null.
 */
data class CompileReport(
    val diagnostics: List<Diagnostic>,
    val modules: List<ModuleOutput>,
    val kotlincMillis: Long,
    val d8Millis: Long,
    val resources: File? = null,
) {
    val ok: Boolean get() = diagnostics.none { it.severity == Severity.Error }
}

/** [classesDir]: the module's compiled classes (null for downloaded libraries). */
data class ModuleOutput(val name: String, val dexFiles: List<File>, val fromCache: Boolean, val classesDir: File? = null)

/**
 * Compiles every module of a checkout in dependency order and dexes it. A module whose sources,
 * dependencies and toolchain are unchanged reuses its classes and dex from [outDir]. Downloaded
 * [libraries][compile] are on the classpath and each is dexed once, next to the jar, for every project.
 */
class ProjectCompiler(private val toolchain: Toolchain, private val toolchainStamp: String) {
    fun compile(checkout: File, outDir: File, libraries: List<File> = emptyList()): CompileReport {
        val layout = when (val result = ProjectLayout.read(checkout)) {
            is LayoutResult.Invalid -> return CompileReport(listOf(Diagnostic(Severity.Error, result.problem, null)), emptyList(), 0, 0)
            is LayoutResult.Ok -> result.modules
        }
        val resources = ComposeResources.prepare(checkout, layout, File(outDir, "resources"))
        val modules = layout.map { module -> resources.kotlinRoots[module.name]?.let(module::withGenerated) ?: module }
        val diagnostics = resources.problems.toMutableList()
        val outputs = mutableListOf<ModuleOutput>()
        val built = mutableMapOf<String, Built>()
        var kotlincMillis = 0L
        var d8Millis = 0L
        for (module in modules) {
            val deps = module.dependsOn.mapNotNull { built[it] }
            if (deps.size != module.dependsOn.size) continue
            val key = key(module, checkout, deps, libraries)
            val dir = File(outDir, "modules/${module.name.removePrefix(":").replace(':', '_')}")
            val cached = File(dir, key)
            val classes = File(cached, "classes")
            val dex = File(cached, "dex")
            val depClasses = deps.map { it.classes } + libraries
            if (File(cached, DONE).isFile) {
                outputs += ModuleOutput(module.name, DexBuilder.dexFiles(dex), fromCache = true, classesDir = classes)
                built[module.name] = Built(key, classes)
                continue
            }
            dir.deleteRecursively()
            classes.mkdirs()
            val t0 = System.nanoTime()
            val result = KotlinCompilation.run(module, checkout, depClasses, toolchain, classes)
            kotlincMillis += (System.nanoTime() - t0) / 1_000_000
            diagnostics += result.diagnostics
            if (!result.ok) {
                dir.deleteRecursively()
                continue
            }
            val t1 = System.nanoTime()
            val files = DexBuilder.run(classes, depClasses, toolchain, dex)
            d8Millis += (System.nanoTime() - t1) / 1_000_000
            File(cached, DONE).writeText(key)
            outputs += ModuleOutput(module.name, files, fromCache = false, classesDir = classes)
            built[module.name] = Built(key, classes)
        }
        val app = CompileReport(diagnostics, outputs, kotlincMillis, d8Millis, resources.assetsDir)
        if (!app.ok) return app.copy(modules = emptyList())
        val t2 = System.nanoTime()
        val libraryOutputs = libraries.map { dexLibrary(it, libraries) }
        val libraryMillis = if (libraryOutputs.all { it.fromCache }) 0 else (System.nanoTime() - t2) / 1_000_000
        return app.copy(modules = libraryOutputs + outputs, d8Millis = d8Millis + libraryMillis)
    }

    /** Library dex is shared by every project, so it is written to a temp dir and moved into place. */
    private fun dexLibrary(jar: File, libraries: List<File>): ModuleOutput {
        val name = "library:${jar.parentFile?.name}/${jar.name}"
        val dir = File(jar.parentFile, "${jar.name}.dex/${stampDir()}")
        if (File(dir, DONE).isFile) return ModuleOutput(name, DexBuilder.dexFiles(dir), fromCache = true)
        val tmp = File(dir.parentFile, "${dir.name}.tmp")
        DexBuilder.runJar(jar, libraries - jar, toolchain, tmp)
        File(tmp, DONE).writeText(toolchainStamp)
        dir.deleteRecursively()
        if (!tmp.renameTo(dir)) error("could not move the dex of ${jar.name} into place")
        return ModuleOutput(name, DexBuilder.dexFiles(dir), fromCache = false)
    }

    private fun stampDir(): String = "d8-" + MessageDigest.getInstance("SHA-256")
        .digest(toolchainStamp.toByteArray()).joinToString("") { "%02x".format(it) }.take(KEY_LENGTH)

    private fun key(module: SourceModule, checkout: File, deps: List<Built>, libraries: List<File>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fun add(text: String) = digest.update((text + "\u0000").toByteArray())
        add(toolchainStamp)
        add(module.name)
        for (file in module.sources(module.commonRoots) + module.sources(module.platformRoots)) {
            add(file.relativeTo(checkout).invariantSeparatorsPath)
            digest.update(file.readBytes())
        }
        deps.forEach { add(it.key) }
        libraries.forEach { add(it.path) }
        return digest.digest().joinToString("") { "%02x".format(it) }.take(KEY_LENGTH)
    }

    private class Built(val key: String, val classes: File)

    private companion object {
        const val DONE = "done"
        const val KEY_LENGTH = 24
    }
}
