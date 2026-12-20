package com.shroudlabs.shroud.engine.apk

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import java.util.zip.CRC32
import kotlin.test.Test
import kotlin.test.assertEquals

class ApkPackagerTest {
    private val dir: File = Files.createTempDirectory("apk").toFile()

    private fun zip(name: String, entries: Map<String, String>, stored: Set<String> = emptySet()) = File(dir, name).also { file ->
        ZipOutputStream(file.outputStream()).use { out ->
            entries.forEach { (path, text) ->
                val bytes = text.toByteArray()
                out.putNextEntry(
                    ZipEntry(path).apply {
                        if (path in stored) {
                            method = ZipEntry.STORED
                            size = bytes.size.toLong()
                            crc = CRC32().apply { update(bytes) }.value
                        }
                    },
                )
                out.write(bytes)
                out.closeEntry()
            }
        }
    }

    @Test
    fun writesResourcesDexAssetsAndMergedServices() {
        val resources = zip("res.apk", mapOf("AndroidManifest.xml" to "m", "resources.arsc" to "arsc"), stored = setOf("resources.arsc"))
        val service = "META-INF/services/kotlinx.coroutines.internal.MainDispatcherFactory"
        val a = zip("a.jar", mapOf(service to "# c\nkotlinx.coroutines.android.AndroidDispatcherFactory\n", "a/A.class" to "x"))
        val b = zip("b.jar", mapOf(service to "kotlinx.coroutines.android.AndroidDispatcherFactory\nother.Factory"))
        val dex = listOf(File(dir, "1.dex").apply { writeText("d1") }, File(dir, "2.dex").apply { writeText("d2") })
        val assets = File(dir, "assets").apply { File(this, "composeResources/x/font.ttf").apply { parentFile.mkdirs() }.writeText("f") }
        val out = File(dir, "out.apk")

        ApkPackager.write(resources, dex, assets, listOf(a, b), out)

        ZipFile(out).use { apk ->
            val names = apk.entries().asSequence().map { it.name }.toSet()
            assertEquals(
                setOf("AndroidManifest.xml", "resources.arsc", "classes.dex", "classes2.dex", "assets/composeResources/x/font.ttf", service),
                names,
            )
            assertEquals(ZipEntry.STORED, apk.getEntry("resources.arsc").method)
            val lines = apk.getInputStream(apk.getEntry(service)).bufferedReader().readLines()
            assertEquals(listOf("kotlinx.coroutines.android.AndroidDispatcherFactory", "other.Factory"), lines)
        }
    }
}
