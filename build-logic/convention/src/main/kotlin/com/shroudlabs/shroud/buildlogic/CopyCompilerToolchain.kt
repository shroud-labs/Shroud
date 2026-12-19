package com.shroudlabs.shroud.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.util.zip.ZipFile

/**
 * Writes `toolchain/` assets: the compile classpath jars, `android.jar` and the Compose plugin jar.
 * AARs contribute their `classes.jar` as is. AGP's `android-classes-jar` transform on the runtime
 * classpath drops the `.kotlin_module` files in `META-INF`, without which kotlinc can't see top-level functions.
 */
@CacheableTask
abstract class CopyCompilerToolchain : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val aars: ConfigurableFileCollection

    @get:Input
    abstract val aarNames: ListProperty<String>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val jars: ConfigurableFileCollection

    @get:Input
    abstract val jarNames: ListProperty<String>

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val androidJar: RegularFileProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val composePluginJar: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = outputDir.get().asFile.apply { deleteRecursively() }
        val cp = File(out, "toolchain/cp").apply { mkdirs() }
        val aarNames = aarNames.get()
        aars.files.forEachIndexed { i, aar -> extractClassesJar(aar, File(cp, aarNames[i])) }
        val jarNames = jarNames.get()
        jars.files.forEachIndexed { i, jar -> jar.copyTo(File(cp, jarNames[i]), overwrite = true) }
        androidJar.get().asFile.copyTo(File(out, "toolchain/android.jar"), overwrite = true)
        composePluginJar.singleFile.copyTo(File(out, "toolchain/compose-plugin.jar"), overwrite = true)
    }

    private fun extractClassesJar(aar: File, to: File) {
        ZipFile(aar).use { zip ->
            val entry = zip.getEntry("classes.jar") ?: return
            zip.getInputStream(entry).use { input -> to.outputStream().use { input.copyTo(it) } }
        }
    }
}
