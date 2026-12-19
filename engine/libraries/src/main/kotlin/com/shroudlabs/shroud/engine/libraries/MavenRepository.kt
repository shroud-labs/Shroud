package com.shroudlabs.shroud.engine.libraries

import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpStatusCode
import io.ktor.utils.io.jvm.javaio.toInputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException

/** Could not reach the repositories (no internet, server error, too big) and the file isn't cached. */
class LibraryDownloadException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** A file in a Maven repository layout, e.g. `io/coil-kt/coil3/coil/3.6.3/coil-3.6.3.pom`. */
internal data class MavenFile(val group: String, val module: String, val version: String, val name: String) {
    init {
        require(listOf(group, module, version, name).all { SAFE.matches(it) && ".." !in it }) {
            "Not a Maven coordinate: $group:$module:$version/$name"
        }
    }

    val path: String get() = "${group.replace('.', '/')}/$module/$version/$name"

    companion object {
        private val SAFE = Regex("[A-Za-z0-9_.+-]+")

        fun of(coordinate: Coordinate, version: String, extension: String) =
            MavenFile(coordinate.group, coordinate.module, version, "${coordinate.module}-$version.$extension")
    }
}

/**
 * Maven Central and Google Maven over HTTPS, with every fetched file kept in [cacheDir]. A cached
 * file is never fetched again (released Maven artifacts don't change), so resolving and building
 * work offline once a project's libraries have been downloaded.
 */
internal class MavenRepository(
    private val cacheDir: File,
    private val client: HttpClient,
    private val maxBytes: Long = MAX_FILE_BYTES,
) {
    /** The cached file, downloading it first; null when no repository has it. */
    suspend fun fetch(file: MavenFile, offline: Boolean): File? {
        val target = File(cacheDir, file.path)
        if (target.isFile) return target
        if (offline) throw LibraryDownloadException("${file.path} is not downloaded yet and Shroud is offline")
        for (repository in repositoriesFor(file.group)) {
            if (download("$repository/${file.path}", target)) return target
        }
        return null
    }

    private suspend fun download(url: String, target: File): Boolean {
        val part = File(target.parentFile, "${target.name}.part")
        try {
            return client.prepareGet(url).execute { response ->
                when (response.status) {
                    HttpStatusCode.NotFound, HttpStatusCode.Forbidden -> false
                    HttpStatusCode.OK -> {
                        target.parentFile?.mkdirs()
                        response.bodyAsChannel().toInputStream().use { input -> copyLimited(input, part) }
                        if (!part.renameTo(target)) throw IOException("could not move ${part.name} into place")
                        true
                    }
                    else -> throw LibraryDownloadException("$url answered ${response.status.value}")
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: LibraryDownloadException) {
            throw e
        } catch (e: Exception) {
            throw LibraryDownloadException("could not download $url: ${e.javaClass.simpleName}", e)
        } finally {
            part.delete()
        }
    }

    private fun copyLimited(input: java.io.InputStream, to: File) {
        to.outputStream().use { output ->
            val buffer = ByteArray(BUFFER_BYTES)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes) throw LibraryDownloadException("${to.name} is bigger than ${maxBytes / MEGABYTE} MB")
                output.write(buffer, 0, read)
            }
        }
    }

    private fun repositoriesFor(group: String): List<String> =
        if (GOOGLE_GROUPS.any { group == it || group.startsWith("$it.") }) listOf(GOOGLE, CENTRAL) else listOf(CENTRAL, GOOGLE)

    companion object {
        const val CENTRAL = "https://repo.maven.apache.org/maven2"
        const val GOOGLE = "https://dl.google.com/dl/android/maven2"
        private val GOOGLE_GROUPS = listOf("androidx", "com.android", "com.google.android", "com.google.firebase")
        private const val MEGABYTE = 1024L * 1024
        private const val MAX_FILE_BYTES = 64 * MEGABYTE
        private const val BUFFER_BYTES = 64 * 1024
    }
}
