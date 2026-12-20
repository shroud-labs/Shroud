package com.shroudlabs.shroud.engine.apk

import com.shroudlabs.shroud.core.domain.Diagnostic
import com.shroudlabs.shroud.core.domain.Severity
import com.shroudlabs.shroud.engine.compiler.DexBuilder
import com.shroudlabs.shroud.engine.compiler.KotlinCompilation
import com.shroudlabs.shroud.engine.compiler.ProjectCompiler
import com.shroudlabs.shroud.engine.compiler.SourceModule
import com.shroudlabs.shroud.engine.compiler.Toolchain
import java.io.File

enum class ApkBuildStep { Preparing, Compiling, Resources, PlatformLibraries, Packaging, Signing }

sealed interface ApkReport {
    data class Built(val unsignedApk: File, val packageName: String, val minSdk: Int) : ApkReport

    data class Errors(val diagnostics: List<Diagnostic>) : ApkReport
}

/**
 * Builds an unsigned APK of a checkout in the `:compiler` process: the library modules through the
 * preview's [ProjectCompiler] (same cache), resources with aapt2 against the platform AARs,
 * `R`/`BuildConfig`, the app module with kotlinc, dex for everything, then the zip.
 */
class ApkAssembler(
    private val toolchain: Toolchain,
    private val toolchainStamp: String,
    private val aapt2Binary: File,
    private val platformDex: PlatformDex,
) {
    fun build(
        checkout: File,
        outDir: File,
        libraries: List<File>,
        onProgress: (step: ApkBuildStep, done: Int, total: Int) -> Unit,
    ): ApkReport {
        val app = when (val found = AppModuleReader.read(checkout)) {
            is AppModuleResult.Found -> found.app
            is AppModuleResult.Unsupported -> return errors(found.problem)
        }
        onProgress(ApkBuildStep.Compiling, 0, 0)
        val report = ProjectCompiler(toolchain, toolchainStamp).compile(checkout, outDir, libraries)
        if (!report.ok) return ApkReport.Errors(report.diagnostics)

        val work = File(outDir, "apk").apply { deleteRecursively(); mkdirs() }
        onProgress(ApkBuildStep.Resources, 0, 0)
        val aapt2 = Aapt2(aapt2Binary, checkout)
        val linked = linkResources(app, aapt2, work)
        if (linked != null) return ApkReport.Errors(linked)

        val generated = File(work, "generated").apply { mkdirs() }
        writeRClasses(app, SymbolTable.parse(File(work, "R.txt").readText()), generated)
        RClasses.writeBuildConfig(app.resources.namespace, app.applicationId, app.versionCode, app.versionName, generated)

        onProgress(ApkBuildStep.Compiling, 0, 0)
        val moduleClasses = report.modules.mapNotNull { it.classesDir }
        val classes = File(work, "classes").apply { mkdirs() }
        val module = SourceModule(app.path, app.dir, emptyList(), app.sourceRoots, emptyList())
        if (module.sources(module.platformRoots).isNotEmpty()) {
            val compiled = KotlinCompilation.run(module, checkout, moduleClasses + libraries + generated, toolchain, classes)
            if (!compiled.ok) return ApkReport.Errors(compiled.diagnostics)
        }
        // One D8 run over all app classes: separate DEBUG runs each emit the same synthetic
        // annotation class, which then clashes when their dex is merged.
        moduleClasses.forEach { it.copyRecursively(classes, overwrite = true) }
        generated.copyRecursively(classes, overwrite = true)
        val appDex = DexBuilder.run(classes, libraries, toolchain, File(work, "dex-app"))

        val platform = platformDex.dexFiles { done, total -> onProgress(ApkBuildStep.PlatformLibraries, done, total) }
        onProgress(ApkBuildStep.Packaging, 0, 0)
        val libraryDex = report.modules.filter { it.classesDir == null }.flatMap { it.dexFiles }
        val ownDex = DexBuilder.merge(libraryDex + appDex, File(work, "dex"))
        val unsigned = File(work, "unsigned.apk")
        ApkPackager.write(File(work, "resources.apk"), platform + ownDex, report.resources, toolchain.libraries + libraries, unsigned)
        return ApkReport.Built(unsigned, app.applicationId, app.minSdk)
    }

    /** Returns diagnostics when linking failed, null when `resources.apk` and `R.txt` were written. */
    private fun linkResources(app: AppModule, aapt2: Aapt2, work: File): List<Diagnostic>? {
        val platformRes = toolchain.libraryResources?.listFiles().orEmpty().sortedBy { it.name }
        val flats = mutableListOf<File>()
        (app.libraryResources + app.resources).forEachIndexed { index, module ->
            module.resDirs.forEach { res ->
                val out = File(work, "res-$index-${flats.size}.flata")
                val result = aapt2.compile(res, out)
                if (!result.ok) return result.diagnostics
                flats += out
            }
        }
        val manifest = File(work, "AndroidManifest.xml")
        val libraryManifests = app.libraryResources.mapNotNull { it.manifest?.readText() } + platformRes.filter { it.extension == "xml" }.map { it.readText() }
        try {
            manifest.writeText(ManifestMerger.merge(app.resources.manifest!!.readText(), libraryManifests, app.manifestValues()))
        } catch (e: org.xml.sax.SAXException) {
            return listOf(Diagnostic(Severity.Error, "AndroidManifest.xml can't be read: ${e.message}", null))
        }
        val args = buildList {
            add("-I"); add(toolchain.androidResources!!.path)
            add("--manifest"); add(manifest.path)
            platformRes.filter { it.extension == "flata" }.forEach { add("-R"); add(it.path) }
            flats.forEach { add("-R"); add(it.path) }
            add("--auto-add-overlay")
            add("--rename-manifest-package"); add(app.applicationId)
            add("--output-text-symbols"); add(File(work, "R.txt").path)
            add("-o"); add(File(work, "resources.apk").path)
        }
        val result = aapt2.link(args)
        return if (result.ok) null else result.diagnostics
    }

    /** The app's and modules' `R` get every symbol; each platform library gets its own `R.txt` names. */
    private fun writeRClasses(app: AppModule, table: SymbolTable, out: File) {
        (listOf(app.resources.namespace) + app.libraryResources.map { it.namespace }).distinct().forEach { RClasses.writeR(table, it, out) }
        val platformRes = toolchain.libraryResources?.listFiles().orEmpty()
        platformRes.filter { it.extension == "txt" }.forEach { symbols ->
            val manifest = File(symbols.parentFile, symbols.nameWithoutExtension + ".xml").takeIf { it.isFile } ?: return@forEach
            val pkg = PACKAGE.find(manifest.readText())?.groupValues?.get(1) ?: return@forEach
            RClasses.writeR(table.restrictTo(SymbolTable.parse(symbols.readText())), pkg, out)
        }
    }

    private fun AppModule.manifestValues() =
        ManifestValues(resources.namespace, applicationId, minSdk, targetSdk, versionCode, versionName)

    private fun errors(problem: String) = ApkReport.Errors(listOf(Diagnostic(Severity.Error, problem, null)))

    private companion object {
        val PACKAGE = Regex("""\bpackage\s*=\s*"([^"]+)"""")
    }
}
