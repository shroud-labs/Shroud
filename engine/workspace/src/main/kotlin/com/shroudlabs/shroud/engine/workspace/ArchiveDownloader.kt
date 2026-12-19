package com.shroudlabs.shroud.engine.workspace

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

internal class HttpStatusException(val status: Int) : IOException("HTTP $status")

/** Downloads a public archive over HTTPS. No credentials: templates are public repos. */
internal class ArchiveDownloader(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 30_000,
) {
    fun download(url: String, target: File) {
        require(url.startsWith("https://")) { "Archive URL must use HTTPS" }
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", "Shroud")
            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) throw HttpStatusException(status)
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > TemplateArchive.MAX_TOTAL_BYTES) throw ArchiveException("Archive is too large")
                        output.write(buffer, 0, read)
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
    }
}
