package com.shroudlabs.shroud.engine.workspace

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile

internal class ArchiveException(message: String) : IOException(message)

/**
 * Extracts a GitHub source archive (`<repo>-<ref>/...`) into a directory without its top folder.
 * The archive comes from the network, so entry paths, sizes, counts and symlinks are checked
 * before anything is written outside [destination].
 */
internal object TemplateArchive {
    const val MAX_ENTRIES = 5_000
    const val MAX_TOTAL_BYTES = 64L * 1024 * 1024

    /** Returns the commit SHA GitHub stores as the archive comment, if present. */
    fun extract(archive: File, destination: File): String? {
        val modes = readUnixModes(archive)
        ZipFile(archive).use { zip ->
            val entries = zip.entries().toList()
            if (entries.size > MAX_ENTRIES) throw ArchiveException("Archive has too many entries")
            val prefix = commonTopFolder(entries.map { it.name })
            val root = destination.canonicalFile
            var written = 0L
            for (entry in entries) {
                val relative = entry.name.removePrefix(prefix)
                if (relative.isEmpty()) continue
                val mode = modes[entry.name] ?: 0
                if (mode and S_IFMT == S_IFLNK) throw ArchiveException("Archive contains a symlink: $relative")
                val target = resolveInside(root, relative)
                if (entry.isDirectory) {
                    target.mkdirs()
                    continue
                }
                target.parentFile?.mkdirs()
                zip.getInputStream(entry).use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(BUFFER)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            written += read
                            if (written > MAX_TOTAL_BYTES) throw ArchiveException("Archive is too large")
                            output.write(buffer, 0, read)
                        }
                    }
                }
                if (mode and OWNER_EXECUTE != 0) target.setExecutable(true, false)
            }
            return zip.comment?.trim()?.takeIf { SHA.matches(it) }
        }
    }

    private fun commonTopFolder(names: List<String>): String {
        val first = names.firstOrNull() ?: throw ArchiveException("Archive is empty")
        val top = first.substringBefore('/', missingDelimiterValue = "")
        if (top.isEmpty() || names.any { !it.startsWith("$top/") }) {
            throw ArchiveException("Archive is not a single-folder source archive")
        }
        return "$top/"
    }

    private fun resolveInside(root: File, relative: String): File {
        val segments = relative.trimEnd('/').split('/')
        val unsafe = '\\' in relative || relative.startsWith("/") ||
            segments.any { it.isEmpty() || it == "." || it == ".." || '\u0000' in it }
        if (unsafe) throw ArchiveException("Unsafe path in archive: $relative")
        val target = File(root, relative).canonicalFile
        if (!target.path.startsWith(root.path + File.separator)) {
            throw ArchiveException("Unsafe path in archive: $relative")
        }
        return target
    }

    /** Unix modes by entry name, read from the central directory (java.util.zip hides them). */
    private fun readUnixModes(archive: File): Map<String, Int> {
        RandomAccessFile(archive, "r").use { file ->
            val tailSize = minOf(file.length(), (EOCD_SIZE + MAX_COMMENT).toLong()).toInt()
            val tail = ByteArray(tailSize)
            file.seek(file.length() - tailSize)
            file.readFully(tail)
            val eocd = (tailSize - EOCD_SIZE downTo 0).firstOrNull { tail.int(it) == EOCD_SIGNATURE }
                ?: throw ArchiveException("Not a zip archive")
            val count = tail.short(eocd + 10)
            val size = tail.int(eocd + 12).toLong() and 0xFFFFFFFFL
            val offset = tail.int(eocd + 16).toLong() and 0xFFFFFFFFL
            if (offset + size > file.length()) throw ArchiveException("Corrupt zip directory")
            val directory = ByteArray(size.toInt())
            file.seek(offset)
            file.readFully(directory)
            return buildMap {
                var position = 0
                repeat(count) {
                    if (position + CDH_SIZE > directory.size || directory.int(position) != CDH_SIGNATURE) {
                        throw ArchiveException("Corrupt zip directory")
                    }
                    val madeByUnix = directory[position + 5].toInt() == UNIX_HOST
                    val nameLength = directory.short(position + 28)
                    val extraLength = directory.short(position + 30)
                    val commentLength = directory.short(position + 32)
                    val external = directory.int(position + 38)
                    val name = String(directory, position + CDH_SIZE, nameLength, Charsets.UTF_8)
                    if (madeByUnix) put(name, external ushr 16)
                    position += CDH_SIZE + nameLength + extraLength + commentLength
                }
            }
        }
    }

    private fun ByteArray.int(at: Int): Int = ByteBuffer.wrap(this, at, 4).order(ByteOrder.LITTLE_ENDIAN).int

    private fun ByteArray.short(at: Int): Int =
        ByteBuffer.wrap(this, at, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF

    private const val BUFFER = 64 * 1024
    private const val EOCD_SIGNATURE = 0x06054b50
    private const val EOCD_SIZE = 22
    private const val MAX_COMMENT = 0xFFFF
    private const val CDH_SIGNATURE = 0x02014b50
    private const val CDH_SIZE = 46
    private const val UNIX_HOST = 3
    private const val S_IFMT = 0xF000
    private const val S_IFLNK = 0xA000
    private const val OWNER_EXECUTE = 0x40
    private val SHA = Regex("[0-9a-f]{40}")
}
