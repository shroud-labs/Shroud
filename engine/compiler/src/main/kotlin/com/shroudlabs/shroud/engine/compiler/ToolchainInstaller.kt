package com.shroudlabs.shroud.engine.compiler

import android.content.Context
import android.os.SystemClock
import java.io.File

/**
 * Copies the `toolchain/` assets to disk once per APK install: kotlinc and D8 need real files for
 * the classpath, `android.jar` and the Compose plugin jar. Runs in the `:compiler` process.
 */
internal class ToolchainInstaller(private val context: Context) {
    class Installed(val toolchain: Toolchain, val stamp: String, val millis: Long)

    fun install(): Installed {
        val t0 = SystemClock.elapsedRealtime()
        val root = File(context.noBackupFilesDir, "toolchain")
        val stamp = apkStamp()
        val stampFile = File(root, STAMP)
        if (!(stampFile.isFile && stampFile.readText() == stamp)) extract(root, stamp)
        val toolchain = Toolchain(
            kotlinHome = root,
            libraries = File(root, "cp").listFiles().orEmpty().filter { it.extension == "jar" }.sortedBy { it.name },
            composePlugin = File(root, "compose-plugin.jar"),
            androidJar = File(root, "android.jar"),
        )
        return Installed(toolchain, stamp, SystemClock.elapsedRealtime() - t0)
    }

    private fun extract(root: File, stamp: String) {
        val assets = context.assets
        val jars = assets.list("$ASSETS/cp").orEmpty()
        check(jars.isNotEmpty()) { "toolchain assets are missing from this build" }
        val staging = File(root.parentFile, "toolchain.staging").apply { deleteRecursively() }
        File(staging, "cp").mkdirs()
        fun copy(asset: String, to: String) = assets.open("$ASSETS/$asset").use { input ->
            File(staging, to).outputStream().use { input.copyTo(it) }
        }
        copy("android.jar", "android.jar")
        copy("compose-plugin.jar", "compose-plugin.jar")
        jars.forEach { copy("cp/$it", "cp/$it") }
        File(staging, STAMP).writeText(stamp)
        root.deleteRecursively()
        check(staging.renameTo(root)) { "could not move the toolchain into place" }
    }

    private fun apkStamp(): String {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        return "${info.lastUpdateTime}-${info.versionName}"
    }

    private companion object {
        const val ASSETS = "toolchain"
        const val STAMP = "stamp"
    }
}
