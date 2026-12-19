package com.shroud.spike.s4

import android.content.Context
import android.os.Debug
import android.os.SystemClock
import com.android.tools.r8.CompilationMode
import com.android.tools.r8.D8
import com.android.tools.r8.D8Command
import com.android.tools.r8.OutputMode
import org.jetbrains.kotlin.cli.common.ExitCode
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream

/**
 * Spike: Kotlin source -> (kotlinc + Compose plugin) -> .class -> (D8) -> dex bytes, all on device.
 * Runs in the host process for the spike. B3 should move it to its own non-isolated process.
 */
class OnDeviceCompiler(private val context: Context) {

    class Result(val dex: ByteArray?, val log: List<String>)

    private val root = File(context.filesDir, "toolchain")
    private val androidJar = File(root, "android.jar")
    private val pluginJar = File(root, "compose-plugin.jar")
    private val cpDir = File(root, "cp")

    /** Copies the toolchain assets to disk once per APK install. */
    fun prepare(log: (String) -> Unit) {
        val stamp = File(root, "stamp")
        val apkTime = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()
        if (stamp.isFile && stamp.readText() == apkTime) return
        val t0 = SystemClock.elapsedRealtime()
        root.deleteRecursively()
        cpDir.mkdirs()
        val assets = context.assets
        var bytes = 0L
        fun copy(asset: String, to: File) {
            assets.open(asset).use { input -> to.outputStream().use { bytes += input.copyTo(it) } }
        }
        copy("toolchain/android.jar", androidJar)
        copy("toolchain/compose-plugin.jar", pluginJar)
        assets.list("toolchain/cp").orEmpty().forEach { copy("toolchain/cp/$it", File(cpDir, it)) }
        stamp.writeText(apkTime)
        log("assets extracted: ${bytes / 1_000_000} MB in ${SystemClock.elapsedRealtime() - t0} ms")
    }

    fun compile(source: String): Result {
        val log = mutableListOf<String>()
        val work = File(context.cacheDir, "build").apply { deleteRecursively(); mkdirs() }
        val srcFile = File(work, "Preview.kt").apply { writeText(source) }
        val classesDir = File(work, "classes").apply { mkdirs() }
        val dexDir = File(work, "dex").apply { mkdirs() }
        val cpJars = cpDir.listFiles().orEmpty().filter { it.extension == "jar" }.sortedBy { it.name }

        System.setProperty("idea.io.use.nio2", "true")
        System.setProperty("idea.home.path", work.path)
        System.setProperty("java.awt.headless", "true")

        // 1. kotlinc (K2) + Compose compiler plugin.
        val t0 = SystemClock.elapsedRealtime()
        val errBytes = ByteArrayOutputStream()
        val args = arrayOf(
            srcFile.path,
            "-d", classesDir.path,
            "-classpath", (listOf(androidJar) + cpJars).joinToString(File.pathSeparator) { it.path },
            "-no-jdk", "-no-reflect", "-no-stdlib",
            "-jvm-target", "17",
            "-module-name", "preview",
            "-kotlin-home", root.path,
            "-Xplugin=${pluginJar.path}",
            "-Xdisable-default-scripting-plugin",
        )
        val exit = try {
            K2JVMCompiler().exec(PrintStream(errBytes, true), *args)
        } catch (t: Throwable) {
            log += "kotlinc threw: ${android.util.Log.getStackTraceString(t).lines().take(25).joinToString("\n")}"
            return Result(null, log)
        }
        val tKotlinc = SystemClock.elapsedRealtime() - t0
        val messages = errBytes.toString().trim()
        if (messages.isNotEmpty()) log += "kotlinc output:\n${messages.lines().take(30).joinToString("\n")}"
        val classFiles = classesDir.walkTopDown().filter { it.extension == "class" }.toList()
        log += "kotlinc: $exit in $tKotlinc ms, ${classFiles.size} classes, heap ${heapMb()} MB"
        if (exit != ExitCode.OK) return Result(null, log)

        // 2. D8 to a single classes.dex.
        val t1 = SystemClock.elapsedRealtime()
        try {
            D8.run(
                D8Command.builder()
                    .addProgramFiles(classFiles.map { it.toPath() })
                    .addLibraryFiles(androidJar.toPath())
                    .addClasspathFiles(cpJars.map { it.toPath() })
                    .setMinApiLevel(30)
                    .setMode(CompilationMode.DEBUG)
                    .setOutput(dexDir.toPath(), OutputMode.DexIndexed)
                    .build(),
            )
        } catch (t: Throwable) {
            log += "D8 threw: ${android.util.Log.getStackTraceString(t).lines().take(25).joinToString("\n")}"
            return Result(null, log)
        }
        val dexFile = File(dexDir, "classes.dex")
        log += "D8: ${dexFile.length()} bytes in ${SystemClock.elapsedRealtime() - t1} ms, heap ${heapMb()} MB, " +
            "pss ${Debug.getPss() / 1024} MB"
        return Result(dexFile.readBytes(), log)
    }

    private fun heapMb(): Long = Runtime.getRuntime().let { (it.totalMemory() - it.freeMemory()) / 1_000_000 }
}
