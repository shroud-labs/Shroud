package com.shroudlabs.shroud.engine.compiler

import android.content.Context
import android.os.SystemClock
import java.io.File

/**
 * Copies the `toolchain/` assets to disk once per APK install: kotlinc and D8 need real files for
 * the classpath, `android.jar` and the kotlinc plugin jars. Runs in the `:compiler` process, and
 * also sets the system properties kotlinc needs there.
 */
class ToolchainInstaller(private val context: Context) {
    class Installed(val toolchain: Toolchain, val stamp: String, val millis: Long)

    fun install(): Installed {
        val t0 = SystemClock.elapsedRealtime()
        System.setProperty("idea.io.use.nio2", "true")
        System.setProperty("idea.home.path", context.cacheDir.path)
        System.setProperty("java.awt.headless", "true")
        val root = File(context.noBackupFilesDir, "toolchain")
        val stamp = apkStamp()
        val stampFile = File(root, STAMP)
        if (!(stampFile.isFile && stampFile.readText() == stamp)) extract(root, stamp)
        val toolchain = Toolchain(
            kotlinHome = root,
            libraries = jars(File(root, CLASSPATH)),
            androidJar = File(root, "android.jar"),
            plugins = jars(File(root, PLUGINS)),
            androidResources = File(root, ANDROID_RES),
            libraryResources = File(root, AAR),
        )
        return Installed(toolchain, stamp, SystemClock.elapsedRealtime() - t0)
    }

    private fun extract(root: File, stamp: String) {
        val assets = context.assets
        val dirs = listOf(CLASSPATH, PLUGINS, AAR).associateWith { assets.list("$ASSETS/$it").orEmpty() }
        check(dirs.values.all { it.isNotEmpty() }) { "toolchain assets are missing from this build" }
        val staging = File(root.parentFile, "toolchain.staging").apply { deleteRecursively() }
        fun copy(asset: String) = assets.open("$ASSETS/$asset").use { input ->
            File(staging, asset).apply { parentFile?.mkdirs() }.outputStream().use { input.copyTo(it) }
        }
        copy("android.jar")
        copy(ANDROID_RES)
        dirs.forEach { (dir, files) -> files.forEach { copy("$dir/$it") } }
        File(staging, STAMP).writeText(stamp)
        root.deleteRecursively()
        check(staging.renameTo(root)) { "could not move the toolchain into place" }
    }

    private fun jars(dir: File): List<File> = dir.listFiles().orEmpty().filter { it.extension == "jar" }.sortedBy { it.name }

    private fun apkStamp(): String {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        return "${info.lastUpdateTime}-${info.versionName}"
    }

    private companion object {
        const val ASSETS = "toolchain"
        const val STAMP = "stamp"
        const val CLASSPATH = "cp"
        const val PLUGINS = "plugins"
        const val AAR = "aar"
        const val ANDROID_RES = "android-res.jar"
    }
}
