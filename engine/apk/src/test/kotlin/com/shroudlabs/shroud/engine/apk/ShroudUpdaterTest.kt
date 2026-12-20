package com.shroudlabs.shroud.engine.apk

import com.shroudlabs.shroud.engine.github.GitHubApi
import com.shroudlabs.shroud.engine.github.ShroudReleases
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.File
import java.io.IOException
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

@OptIn(ExperimentalCoroutinesApi::class)
class ShroudUpdaterTest {
    private val apk = ByteArray(1_000) { it.toByte() }
    private var tag = "v0.3.0"
    private var offline = false
    private var installResult: InstallResult = InstallResult.Installed("com.shroudlabs.shroud")
    private val installedFiles = mutableListOf<ByteArray>()
    private val downloadDir: File = createTempDirectory().resolve("update").toFile()

    private val releases = ShroudReleases(
        api = GitHubApi(
            engine = MockEngine {
                if (offline) throw IOException("offline")
                respond(
                    """{"tag_name":"$tag","body":"Notes","assets":[{"name":"shroud.apk","size":${apk.size},
                       "browser_download_url":"https://github.com/shroud-labs/Shroud/releases/download/$tag/shroud.apk"}]}""",
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
            tokens = { error("releases must not ask for a token") },
        ),
        downloadEngine = MockEngine { if (offline) respondError(HttpStatusCode.BadGateway) else respond(apk) },
        ioDispatcher = UnconfinedTestDispatcher(),
    )

    private fun TestScope.updater(versionName: String = "0.2.0", debuggable: Boolean = false) = ShroudUpdater(
        releases = releases,
        install = { file, _ ->
            installedFiles += file.readBytes()
            installResult
        },
        installed = InstalledApp("com.shroudlabs.shroud", versionName, debuggable),
        downloadDir = downloadDir,
        scope = TestScope(UnconfinedTestDispatcher(testScheduler)),
    )

    // Ktor's MockEngine answers on its own threads, so wait for the state rather than the scheduler.
    private suspend fun ShroudUpdater.settle() = withContext(Dispatchers.Default) {
        withTimeout(5_000) {
            state.first { it !is UpdateState.Checking && it !is UpdateState.Downloading && it !is UpdateState.Installing }
        }
    }

    @Test
    fun `offers a newer release and installs the downloaded APK`() = runTest {
        val updater = updater()
        updater.check()
        updater.settle()
        assertEquals(UpdateState.Available("0.3.0", "Notes", apk.size.toLong()), updater.state.value)

        updater.install()
        updater.settle()
        assertTrue(installedFiles.single().contentEquals(apk))
        assertEquals(UpdateState.UpToDate, updater.state.value)
        assertTrue(downloadDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `same or older release is up to date`() = runTest {
        val updater = updater(versionName = "0.3.0")
        updater.check()
        updater.settle()
        assertEquals(UpdateState.UpToDate, updater.state.value)

        updater.install()
        updater.settle()
        assertTrue(installedFiles.isEmpty())
    }

    @Test
    fun `debug builds skip the start check but can check by hand`() = runTest {
        val updater = updater(debuggable = true)
        updater.checkOnStart()
        assertEquals(UpdateState.NotChecked, updater.state.value)

        updater.check()
        updater.settle()
        assertEquals("0.3.0", (updater.state.value as UpdateState.Available).version)
    }

    @Test
    fun `failures keep the version so installing can be retried`() = runTest {
        val updater = updater()
        updater.check()
        updater.settle()
        installResult = InstallResult.Conflict
        updater.install()
        updater.settle()
        assertEquals(UpdateState.Failed(UpdateProblem.SignatureMismatch, "0.3.0"), updater.state.value)

        installResult = InstallResult.Cancelled
        updater.install()
        updater.settle()
        assertEquals(UpdateState.Failed(UpdateProblem.Cancelled, "0.3.0"), updater.state.value)

        offline = true
        updater.check()
        updater.settle()
        assertEquals(UpdateState.Failed(UpdateProblem.Offline, "0.3.0"), updater.state.value)
    }
}
