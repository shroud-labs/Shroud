package com.shroudlabs.shroud.engine.compiler

import com.shroudlabs.shroud.core.domain.Diagnostic
import com.shroudlabs.shroud.core.domain.Severity
import java.io.File
import java.security.MessageDigest

/** What one project compile produced. [modules] lists dex in compile order; empty when anything failed. */
data class CompileReport(
    val diagnostics: List<Diagnostic>,
    val modules: List<ModuleOutput>,
    val kotlincMillis: Long,
    val d8Millis: Long,
) {
    val ok: Boolean get() = diagnostics.none { it.severity == Severity.Error }
}

data class ModuleOutput(val name: String, val dexFiles: List<File>, val fromCache: Boolean)

/**
 * Compiles every module of a checkout in dependency order and dexes it. A module whose sources,
 * dependencies and toolchain are unchanged reuses its classes and dex from [outDir].
 */
class ProjectCompiler(private val toolchain: Toolchain, private val toolchainStamp: String) {
    fun compile(checkout: File, outDir: File): CompileReport {
        val modules = when (val layout = ProjectLayout.read(checkout)) {
            is LayoutResult.Invalid -> return CompileReport(listOf(Diagnostic(Severity.Error, layout.problem, null)), emptyList(), 0, 0)
            is LayoutResult.Ok -> layout.modules
        }
        val diagnostics = mutableListOf<Diagnostic>()
        val outputs = mutableListOf<ModuleOutput>()
        val built = mutableMapOf<String, Built>()
        var kotlincMillis = 0L
        var d8Millis = 0L
        for (module in modules) {
            val deps = module.dependsOn.mapNotNull { built[it] }
            if (deps.size != module.dependsOn.size) continue
            val key = key(module, checkout, deps)
            val dir = File(outDir, "modules/${module.name.removePrefix(":").replace(':', '_')}")
            val cached = File(dir, key)
            val classes = File(cached, "classes")
            val dex = File(cached, "dex")
            val depClasses = deps.map { it.classes }
            if (File(cached, DONE).isFile) {
                outputs += ModuleOutput(module.name, dexFiles(dex), fromCache = true)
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
            outputs += ModuleOutput(module.name, files, fromCache = false)
            built[module.name] = Built(key, classes)
        }
        val report = CompileReport(diagnostics, outputs, kotlincMillis, d8Millis)
        return if (report.ok) report else report.copy(modules = emptyList())
    }

    private fun key(module: SourceModule, checkout: File, deps: List<Built>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fun add(text: String) = digest.update((text + "\u0000").toByteArray())
        add(toolchainStamp)
        add(module.name)
        for (file in module.sources(module.commonRoots) + module.sources(module.platformRoots)) {
            add(file.relativeTo(checkout).invariantSeparatorsPath)
            digest.update(file.readBytes())
        }
        deps.forEach { add(it.key) }
        return digest.digest().joinToString("") { "%02x".format(it) }.take(KEY_LENGTH)
    }

    private fun dexFiles(dir: File): List<File> =
        dir.listFiles().orEmpty().filter { it.extension == "dex" }.sortedWith(compareBy({ it.name.length }, { it.name }))

    private class Built(val key: String, val classes: File)

    private companion object {
        const val DONE = "done"
        const val KEY_LENGTH = 24
    }
}
