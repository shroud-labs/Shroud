package com.shroudlabs.shroud.engine.github

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import java.security.MessageDigest
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest

class ShroudReleasesTest {
    private val apk = ByteArray(200_000) { (it % 251).toByte() }
    private val apkSha = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
    private var latestBody = release()
    private var latestStatus = HttpStatusCode.OK
    private var served = apk
    private val github = FakeGitHub { json(latestBody, latestStatus) }
    private val downloadRequests = mutableListOf<String>()
    private val releases = ShroudReleases(
        api = github.api,
        downloadEngine = MockEngine { request ->
            downloadRequests += request.url.toString()
            assertNull(request.headers[HttpHeaders.Authorization])
            respond(served, HttpStatusCode.OK)
        },
        ioDispatcher = Dispatchers.Unconfined,
    )

    private fun release(
        tag: String = "v1.4.2",
        prerelease: Boolean = false,
        assetUrl: String = "https://web.test/shroud-labs/Shroud/releases/download/v1.4.2/shroud-1.4.2.apk",
        digest: String? = "sha256:$apkSha",
    ) = """
        {"tag_name":"$tag","body":" Faster previews \n","draft":false,"prerelease":$prerelease,
         "assets":[{"name":"notes.txt","size":3,"browser_download_url":"https://web.test/x/notes.txt"},
                   {"name":"shroud-1.4.2.apk","size":${apk.size},"browser_download_url":"$assetUrl"
                    ${digest?.let { ""","digest":"$it"""" } ?: ""}}]}
    """.trimIndent()

    @Test
    fun `reads the latest release anonymously`() = runTest {
        val release = assertIs<GitHubResult.Ok<ShroudRelease?>>(releases.latest()).value!!

        assertEquals(AppVersion(1, 4, 2), release.version)
        assertEquals("Faster previews", release.notes)
        assertEquals(apk.size.toLong(), release.apkSize)
        assertEquals(apkSha, release.sha256)
        val request = github.requests.single()
        assertEquals("https://api.test/repos/shroud-labs/Shroud/releases/latest", request.url.toString())
        assertNull(request.headers[HttpHeaders.Authorization])
    }

    @Test
    fun `no release, a prerelease or an APK hosted elsewhere count as no update`() = runTest {
        latestStatus = HttpStatusCode.NotFound
        latestBody = """{"message":"Not Found"}"""
        assertNull(assertIs<GitHubResult.Ok<ShroudRelease?>>(releases.latest()).value)

        latestStatus = HttpStatusCode.OK
        latestBody = release(prerelease = true)
        assertNull(assertIs<GitHubResult.Ok<ShroudRelease?>>(releases.latest()).value)

        latestBody = release(assetUrl = "https://evil.test/shroud.apk")
        assertNull(assertIs<GitHubResult.Ok<ShroudRelease?>>(releases.latest()).value)
    }

    @Test
    fun `downloads and checks size and digest`() = runTest {
        val release = assertIs<GitHubResult.Ok<ShroudRelease?>>(releases.latest()).value!!
        val target = createTempDirectory().resolve("u/shroud.apk").toFile()
        val progress = mutableListOf<Float>()

        assertEquals(DownloadResult.Done, releases.download(release, target, progress::add))
        assertTrue(target.readBytes().contentEquals(apk))
        assertEquals(1f, progress.last())
        assertEquals(release.apkUrl, downloadRequests.single())
    }

    @Test
    fun `a tampered download is deleted`() = runTest {
        val release = assertIs<GitHubResult.Ok<ShroudRelease?>>(releases.latest()).value!!
        val target = createTempDirectory().resolve("shroud.apk").toFile()
        served = apk.copyOf().also { it[10] = 99 }

        assertEquals(DownloadResult.Corrupt, releases.download(release, target) {})
        assertFalse(target.exists())
    }

    @Test
    fun `parses versions and orders them numerically`() {
        assertEquals(AppVersion(0, 10, 0), AppVersion.parse("v0.10.0"))
        assertNull(AppVersion.parse("1.2"))
        assertNull(AppVersion.parse("1.2.3-beta"))
        assertTrue(AppVersion.parse("0.10.0")!! > AppVersion.parse("0.9.9")!!)
    }
}
