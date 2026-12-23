package com.shroudlabs.shroud.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentSelector
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Writes the `toolchain/` assets: `cp/` (compile jars of the platform closure), `android.jar`,
 * `plugins/` (kotlinc plugins), `platform.json` (the platform manifest engine:libraries reads: the closure plus the catalog entries),
 * and for the on-phone APK build (P6) `android-res.jar` (the framework resource table aapt2 links
 * against) plus `aar/<library>.{flata,xml,txt}`: each platform AAR's resources compiled by the host
 * aapt2, its manifest and its `R.txt`.
 *
 * The closure is every module reachable in the variant's resolved runtime graph from the platform
 * catalog's libraries, at the versions the variant actually resolved. Jars keep only what kotlinc
 * reads: classes, the `.kotlin_module` files in `META-INF` (from raw AARs; AGP's `android-classes-jar` transform
 * drops them, and without them top-level functions don't resolve), builtins, and `MANIFEST.MF`
 * (the serialization plugin reads the runtime's version from it). `META-INF/services` stays too: an
 * installed app needs it (Dispatchers.Main is found through ServiceLoader).
 */
@CacheableTask
abstract class CopyCompilerToolchain : DefaultTask() {
    @get:Input
    abstract val resolvedGraph: Property<ResolvedComponentResult>

    @get:Input
    abstract val platformRoots: ListProperty<String>

    /** `alias=group:module:version` as the catalog declares them: what an app adds to use the platform. */
    @get:Input
    abstract val platformCatalog: ListProperty<String>

    @get:Input
    abstract val kotlinVersion: Property<String>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val aars: ConfigurableFileCollection

    @get:Input
    abstract val aarIds: ListProperty<String>

    /** Same order as [aarIds]; [aars] alone is an unordered set (pairing it with ids mixed them up). */
    @get:Internal
    abstract val aarPaths: ListProperty<String>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val jars: ConfigurableFileCollection

    @get:Input
    abstract val jarIds: ListProperty<String>

    @get:Internal
    abstract val jarPaths: ListProperty<String>

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val androidJar: RegularFileProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val compilerPlugins: ConfigurableFileCollection

    /** The host aapt2 of the SDK build tools; its `.flat` output links with the device aapt2. */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val hostAapt2: RegularFileProperty

    /** The R8 rules that keep the platform in release builds; every closure class must be covered. */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val keepRules: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = File(outputDir.get().asFile.apply { deleteRecursively() }, "toolchain")
        val closure = closure()
        val cp = File(out, "cp").apply { mkdirs() }
        aarPaths.get().map(::File).zip(aarIds.get()).filter { (_, id) -> id in closure }.forEach { (aar, id) ->
            ZipFile(aar).use { zip ->
                zip.getEntry("classes.jar")?.let { classes ->
                    zip.getInputStream(classes).use { strip(it, File(cp, jarName(id)), ::isCompileEntry) }
                }
                androidResources(zip, File(out, "aar"), jarName(id).removeSuffix(".jar"))
            }
        }
        jarPaths.get().map(::File).zip(jarIds.get()).filter { (_, id) -> id in closure }.forEach { (jar, id) ->
            jar.inputStream().use { strip(it, File(cp, jarName(id)), ::isCompileEntry) }
        }
        androidJar.get().asFile.inputStream().use { strip(it, File(out, "android.jar")) { name -> name.endsWith(".class") } }
        androidJar.get().asFile.inputStream().use {
            strip(it, File(out, "android-res.jar")) { name -> name == "resources.arsc" || name == "AndroidManifest.xml" }
        }
        val plugins = File(out, "plugins").apply { mkdirs() }
        compilerPlugins.files.forEach { it.copyTo(File(plugins, it.name), overwrite = true) }
        File(out, "platform.json").writeText(manifest(closure))
        checkKeepRules(cp)
    }

    private fun androidResources(aar: ZipFile, dir: File, name: String) {
        dir.mkdirs()
        aar.getEntry("AndroidManifest.xml")?.let { entry ->
            aar.getInputStream(entry).use { input -> File(dir, "$name.xml").outputStream().use { input.copyTo(it) } }
        }
        aar.getEntry("R.txt")?.let { entry ->
            val symbols = aar.getInputStream(entry).use { it.readBytes() }
            if (symbols.isNotEmpty()) File(dir, "$name.txt").writeBytes(symbols)
        }
        val res = aar.entries().asSequence().filter { !it.isDirectory && it.name.startsWith("res/") }.toList()
        if (res.isEmpty()) return
        val tmp = File(temporaryDir, name).apply { deleteRecursively() }
        res.forEach { entry ->
            aar.getInputStream(entry).use { input -> File(tmp, entry.name).apply { parentFile.mkdirs() }.outputStream().use { input.copyTo(it) } }
        }
        val process = ProcessBuilder(hostAapt2.get().asFile.path, "compile", "--dir", File(tmp, "res").path, "-o", File(dir, "$name.flata").path)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "aapt2 could not compile the resources of $name: $output" }
        tmp.deleteRecursively()
    }

    private fun checkKeepRules(cp: File) {
        val kept = KEEP_PACKAGE.findAll(keepRules.get().asFile.readText()).map { it.groupValues[1].replace('.', '/') }.toList()
        val uncovered = cp.listFiles().orEmpty().flatMap { jar ->
            ZipFile(jar).use { zip -> zip.entries().asSequence().map { it.name }.filter { it.endsWith(".class") }.toList() }
        }.map { it.substringBeforeLast('/', "") }.toSortedSet().filter { pkg ->
            kept.none { pkg == it || pkg.startsWith("$it/") }
        }
        check(uncovered.isEmpty()) {
            "Platform packages without a -keep rule in ${keepRules.get().asFile.name}: ${uncovered.joinToString { it.replace('/', '.') }}"
        }
    }

    private fun closure(): Set<String> {
        val roots = platformRoots.get().toSet()
        val queue = ArrayDeque(
            resolvedGraph.get().dependencies.filterIsInstance<ResolvedDependencyResult>()
                .filter { dep -> (dep.requested as? ModuleComponentSelector)?.let { "${it.group}:${it.module}" in roots } == true }
                .map { it.selected },
        )
        val found = mutableSetOf<String>()
        while (queue.isNotEmpty()) {
            val component = queue.removeFirst()
            val id = component.id as? ModuleComponentIdentifier ?: continue
            if (!found.add("${id.group}:${id.module}:${id.version}")) continue
            component.dependencies.filterIsInstance<ResolvedDependencyResult>().filterNot { it.isConstraint }.forEach { queue += it.selected }
        }
        val missing = roots - found.map { it.substringBeforeLast(':') }.toSet()
        check(missing.isEmpty()) { "Platform libraries missing from the resolved graph: $missing" }
        return found
    }

    private fun manifest(closure: Set<String>): String = buildString {
        append("{\n  \"kotlin\": \"").append(kotlinVersion.get()).append("\",\n  \"libraries\": [\n")
        append(closure.sorted().joinToString(",\n") { "    \"$it\"" })
        append("\n  ],\n  \"catalog\": [\n")
        append(
            platformCatalog.get().sorted().joinToString(",\n") { entry ->
                val (alias, coordinate) = entry.split('=', limit = 2)
                "    { \"alias\": \"$alias\", \"library\": \"$coordinate\" }"
            },
        )
        append("\n  ]\n}\n")
    }

    private fun isCompileEntry(name: String): Boolean = when {
        name == "META-INF/MANIFEST.MF" -> true
        name.startsWith("META-INF/services/") -> true
        name.startsWith("META-INF/") -> name.endsWith(".kotlin_module") && name.count { it == '/' } == 1
        name == "module-info.class" -> false
        else -> name.endsWith(".class") || name.endsWith(".kotlin_builtins")
    }

    private fun strip(input: InputStream, to: File, keep: (String) -> Boolean) {
        ZipInputStream(input).use { zip ->
            ZipOutputStream(to.outputStream().buffered()).use { out ->
                generateSequence { zip.nextEntry }.filter { !it.isDirectory && keep(it.name) }.forEach { entry ->
                    out.putNextEntry(ZipEntry(entry.name))
                    zip.copyTo(out)
                    out.closeEntry()
                }
            }
        }
    }

    private fun jarName(id: String) = id.replace(':', '_') + ".jar"

    private companion object {
        val KEEP_PACKAGE = Regex("""^-keep class ([\w.]+)\.\*\* \{ \*; }""", RegexOption.MULTILINE)
    }
}
