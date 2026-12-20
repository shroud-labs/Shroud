package com.shroudlabs.shroud.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * Puts aapt2 for Android into the app's native libraries as `lib/<abi>/libaapt2.so`: only files in
 * the native library dir may be executed by an app (W^X since API 29). The binaries are static
 * builds from AOSP sources (lzhiyong/android-sdk-tools, Apache-2.0); each release zip is pinned by
 * SHA-256 and the build fails on a mismatch.
 */
@CacheableTask
abstract class DownloadAapt2 : DefaultTask() {
    @get:Input
    abstract val releaseUrl: Property<String>

    /** ABI → `zip name|sha256`. */
    @get:Input
    abstract val archives: MapProperty<String, String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun download() {
        val out = outputDir.get().asFile.apply { deleteRecursively(); mkdirs() }
        archives.get().forEach { (abi, archive) ->
            val (zipName, sha256) = archive.split('|')
            val bytes = URI("${releaseUrl.get()}/$zipName").toURL().openStream().use { it.readBytes() }
            val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            check(actual == sha256) { "$zipName has SHA-256 $actual, expected $sha256" }
            val target = File(out, "$abi/libaapt2.so").apply { parentFile.mkdirs() }
            ZipInputStream(bytes.inputStream()).use { zip ->
                generateSequence { zip.nextEntry }.firstOrNull { it.name == AAPT2_ENTRY } ?: error("$zipName has no $AAPT2_ENTRY")
                target.outputStream().use { zip.copyTo(it) }
            }
        }
    }

    private companion object {
        const val AAPT2_ENTRY = "build-tools/aapt2"
    }
}
