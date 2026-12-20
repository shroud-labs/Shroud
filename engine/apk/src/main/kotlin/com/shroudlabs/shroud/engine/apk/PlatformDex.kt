package com.shroudlabs.shroud.engine.apk

import com.shroudlabs.shroud.engine.compiler.DexBuilder
import com.shroudlabs.shroud.engine.compiler.Toolchain
import java.io.File
import java.security.MessageDigest

/**
 * The platform libraries as dex for installed apps (the preview uses Shroud's own copies instead).
 * Each toolchain jar is dexed once, then all are merged; both are cached under [root] per toolchain
 * stamp, and caches of older Shroud installs are deleted. The first build pays a few minutes.
 */
class PlatformDex(private val root: File, private val toolchain: Toolchain, stamp: String) {
    private val dir = File(root, hash(stamp))

    fun dexFiles(onProgress: (done: Int, total: Int) -> Unit): List<File> {
        val merged = File(dir, "merged")
        if (File(merged, DONE).isFile) return DexBuilder.dexFiles(merged)
        root.listFiles().orEmpty().filter { it != dir }.forEach { it.deleteRecursively() }
        val jars = toolchain.libraries
        val dexed = jars.flatMapIndexed { index, jar ->
            onProgress(index, jars.size)
            dexJar(jar, jars - jar)
        }
        onProgress(jars.size, jars.size)
        val tmp = File(dir, "merged.tmp")
        DexBuilder.merge(dexed, tmp)
        File(tmp, DONE).writeText("ok")
        merged.deleteRecursively()
        check(tmp.renameTo(merged)) { "could not move the platform dex into place" }
        File(dir, "jars").deleteRecursively()
        return DexBuilder.dexFiles(merged)
    }

    private fun dexJar(jar: File, classpath: List<File>): List<File> {
        val out = File(dir, "jars/${jar.nameWithoutExtension}")
        if (File(out, DONE).isFile) return DexBuilder.dexFiles(out)
        DexBuilder.runJar(jar, classpath, toolchain, out, withToolchainClasspath = false)
        File(out, DONE).writeText("ok")
        return DexBuilder.dexFiles(out)
    }

    private fun hash(text: String) =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }.take(HASH_LENGTH)

    private companion object {
        const val DONE = "done"
        const val HASH_LENGTH = 16
    }
}
