package com.shroudlabs.shroud.engine.github

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.contentLength
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A `major.minor.patch` version, as in Shroud's `versionName` and its `vX.Y.Z` release tags. */
data class AppVersion(val major: Int, val minor: Int, val patch: Int) : Comparable<AppVersion> {
    override fun compareTo(other: AppVersion): Int =
        compareValuesBy(this, other, AppVersion::major, AppVersion::minor, AppVersion::patch)

    override fun toString(): String = "$major.$minor.$patch"

    companion object {
        private val pattern = Regex("""v?(\d{1,4})\.(\d{1,4})\.(\d{1,4})""")

        fun parse(text: String): AppVersion? {
            val match = pattern.matchEntire(text.trim()) ?: return null
            val (major, minor, patch) = match.destructured
            return AppVersion(major.toInt(), minor.toInt(), patch.toInt())
        }
    }
}

data class ShroudRelease(
    val version: AppVersion,
    val notes: String,
    val apkUrl: String,
    val apkSize: Long,
    /** Lowercase hex; null when GitHub didn't report a digest for the asset. */
    val sha256: String?,
)

sealed interface DownloadResult {
    data object Done : DownloadResult

    data object Offline : DownloadResult

    /** Size or SHA-256 differs from what the release says. */
    data object Corrupt : DownloadResult

    data object Failed : DownloadResult
}

/**
 * Shroud's own releases on GitHub. Always anonymous: the repo is public, and no user or bot token
 * may follow the asset download's redirect to GitHub's storage host.
 */
class ShroudReleases(
    private val api: GitHubApi,
    downloadEngine: HttpClientEngine,
    private val ioDispatcher: CoroutineDispatcher,
    private val owner: String = OWNER,
    private val name: String = NAME,
) {
    private val downloads = HttpClient(downloadEngine) {
        expectSuccess = false
        install(HttpTimeout) {
            connectTimeoutMillis = 15_000
            socketTimeoutMillis = 30_000
        }
    }

    /** The latest published release with an APK, or Ok(null) when there is none. */
    suspend fun latest(): GitHubResult<ShroudRelease?> {
        val url = api.api("repos", owner, name, "releases", "latest")
        return when (val result = api.callFor<ReleaseDto>(url, token = null)) {
            is GitHubResult.Ok -> GitHubResult.Ok(result.value.toRelease())
            is GitHubResult.Failed ->
                if (result.error == GitHubError.NotFound) GitHubResult.Ok(null) else result
        }
    }

    suspend fun download(
        release: ShroudRelease,
        target: File,
        onProgress: (Float) -> Unit,
    ): DownloadResult = withContext(ioDispatcher) {
        target.parentFile?.mkdirs()
        val result = try {
            downloads.prepareGet(release.apkUrl).execute { response ->
                if (!response.status.isSuccess()) return@execute DownloadResult.Failed
                val total = response.contentLength()?.takeIf { it > 0 } ?: release.apkSize
                val digest = MessageDigest.getInstance("SHA-256")
                val channel = response.bodyAsChannel()
                val buffer = ByteArray(BUFFER_SIZE)
                var written = 0L
                target.outputStream().use { out ->
                    while (true) {
                        val read = channel.readAvailable(buffer, 0, buffer.size)
                        if (read == -1) break
                        if (read == 0) continue
                        out.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        written += read
                        if (total > 0) onProgress((written.toFloat() / total).coerceAtMost(1f))
                    }
                }
                val hex = digest.digest().joinToString("") { "%02x".format(it) }
                when {
                    written != release.apkSize -> DownloadResult.Corrupt
                    release.sha256 != null && release.sha256 != hex -> DownloadResult.Corrupt
                    else -> DownloadResult.Done
                }
            }
        } catch (e: CancellationException) {
            target.delete()
            throw e
        } catch (_: IOException) {
            DownloadResult.Offline
        }
        if (result != DownloadResult.Done) target.delete()
        result
    }

    private fun ReleaseDto.toRelease(): ShroudRelease? {
        if (draft || prerelease) return null
        val version = AppVersion.parse(tagName) ?: return null
        val apk = assets.firstOrNull { it.name.endsWith(".apk") && it.url.startsWith(downloadPrefix()) } ?: return null
        return ShroudRelease(
            version = version,
            notes = body.orEmpty().trim(),
            apkUrl = apk.url,
            apkSize = apk.size,
            sha256 = apk.digest?.removePrefix("sha256:")?.lowercase()?.takeIf { it.length == 64 },
        )
    }

    private fun downloadPrefix() = "${api.webUrl}/$owner/$name/releases/download/"

    private companion object {
        const val OWNER = "shroud-labs"
        const val NAME = "Shroud"
        const val BUFFER_SIZE = 64 * 1024
    }
}

@Serializable
internal data class ReleaseDto(
    @SerialName("tag_name") val tagName: String,
    val body: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<ReleaseAssetDto> = emptyList(),
)

@Serializable
internal data class ReleaseAssetDto(
    val name: String,
    val size: Long,
    @SerialName("browser_download_url") val url: String,
    val digest: String? = null,
)
