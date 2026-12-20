package com.shroudlabs.shroud.engine.apk

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Writes the unsigned APK: aapt2's linked resources (manifest, `resources.arsc` stored as aapt2
 * left it), `classes*.dex`, the app's assets, and the merged `META-INF/services` of all jars.
 * apksig aligns stored entries when it signs.
 */
object ApkPackager {
    fun write(resourcesApk: File, dexFiles: List<File>, assetsDir: File?, jars: List<File>, out: File) {
        out.parentFile?.mkdirs()
        val written = mutableSetOf<String>()
        ZipOutputStream(out.outputStream().buffered()).use { zip ->
            ZipFile(resourcesApk).use { resources ->
                resources.entries().asSequence().filter { !it.isDirectory }.forEach { entry ->
                    val copy = ZipEntry(entry.name).apply {
                        method = entry.method
                        if (entry.method == ZipEntry.STORED) {
                            size = entry.size
                            compressedSize = entry.size
                            crc = entry.crc
                        }
                    }
                    zip.putNextEntry(copy)
                    resources.getInputStream(entry).use { it.copyTo(zip) }
                    zip.closeEntry()
                    written += entry.name
                }
            }
            dexFiles.forEachIndexed { index, dex ->
                val name = if (index == 0) "classes.dex" else "classes${index + 1}.dex"
                put(zip, name, dex.readBytes(), written)
            }
            assetsDir?.takeIf { it.isDirectory }?.walkTopDown()?.filter { it.isFile }?.sortedBy { it.path }?.forEach { file ->
                put(zip, "assets/" + file.relativeTo(assetsDir).invariantSeparatorsPath, file.readBytes(), written)
            }
            services(jars).forEach { (name, lines) -> put(zip, name, lines.joinToString("\n", postfix = "\n").toByteArray(), written) }
        }
    }

    /** `META-INF/services/<interface>` → implementation lines, merged across jars. */
    internal fun services(jars: List<File>): Map<String, List<String>> {
        val merged = sortedMapOf<String, LinkedHashSet<String>>()
        jars.filter { it.isFile }.forEach { jar ->
            ZipFile(jar).use { zip ->
                zip.entries().asSequence()
                    .filter { !it.isDirectory && it.name.startsWith(SERVICES) && it.name.length > SERVICES.length }
                    .forEach { entry ->
                        val lines = zip.getInputStream(entry).bufferedReader().readLines()
                            .map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }
                        merged.getOrPut(entry.name) { linkedSetOf() } += lines
                    }
            }
        }
        return merged.mapValues { it.value.toList() }.filterValues { it.isNotEmpty() }
    }

    private fun put(zip: ZipOutputStream, name: String, bytes: ByteArray, written: MutableSet<String>) {
        if (!written.add(name)) return
        zip.putNextEntry(ZipEntry(name))
        zip.write(bytes)
        zip.closeEntry()
    }

    private const val SERVICES = "META-INF/services/"
}
