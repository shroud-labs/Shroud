package com.shroudlabs.shroud

import android.content.Intent
import android.content.res.AssetManager
import android.os.Process
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.shroudlabs.shroud.core.data.ProjectStorage
import com.shroudlabs.shroud.core.domain.PreviewLoadResult
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.engine.compiler.CompileOutcome
import com.shroudlabs.shroud.engine.compiler.CompilerClient
import com.shroudlabs.shroud.engine.libraries.Blocker
import com.shroudlabs.shroud.engine.libraries.CompatibilityChecker
import com.shroudlabs.shroud.engine.libraries.LibrarySetup
import com.shroudlabs.shroud.engine.libraries.ProjectLibraries
import com.shroudlabs.shroud.engine.preview.CompiledPreview
import com.shroudlabs.shroud.engine.preview.PreviewStatus
import com.shroudlabs.shroud.lab.PreviewLabActivity
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/**
 * C5 acceptance: the template plus Coil 3 (downloaded from Maven Central and Google Maven,
 * dexed in `:compiler`) runs embedded, the libraries work offline once downloaded, and a KSP app
 * is reported instead of crashing. Needs network for the first download.
 */
@RunWith(AndroidJUnit4::class)
class LibrariesDeviceTest {
    private val koin = GlobalContext.get()
    private val storage = koin.get<ProjectStorage>()
    private val libraries = koin.get<ProjectLibraries>()
    private val compiler = koin.get<CompilerClient>()
    private val preview = koin.get<CompiledPreview>()
    private val checker = koin.get<CompatibilityChecker>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val id = ProjectId("c5-libraries-test")
    private val shroudPid = Process.myPid()
    private var scenario: ActivityScenario<PreviewLabActivity>? = null

    @BeforeTest
    fun copyFixture() = runBlocking {
        storage.delete(id)
        copyAssets(testAssets, TEMPLATE, storage.checkoutDir(id))
    }

    @AfterTest
    fun cleanUp() = runBlocking {
        scenario?.close()
        storage.delete(id)
        assertEquals(shroudPid, Process.myPid())
    }

    @Test
    fun coilAppRunsEmbeddedAndRecompilesOffline() = runBlocking<Unit> {
        addDependency("implementation(\"io.coil-kt.coil3:coil-compose:3.6.3\")")
        writeHomeContent("Image loaded")

        val t0 = System.currentTimeMillis()
        val setup = assertIs<LibrarySetup.Ready>(libraries.prepare(id), "libraries resolve")
        Log.i(TAG, "downloaded ${setup.jars.size} jars in ${System.currentTimeMillis() - t0} ms: ${setup.jars.map { it.parentFile?.name + "/" + it.name }}")
        assertTrue(setup.jars.any { "coil-core" in it.path })

        val t1 = System.currentTimeMillis()
        val compiled = assertIs<CompileOutcome.Compiled>(compiler.compile(id), "compiles against Coil")
        Log.i(TAG, "compiled in ${System.currentTimeMillis() - t1} ms: ${compiled.timings}, modules ${compiled.modules.map { it.name }}")

        launchLab()
        awaitText("Image loaded")
        delay(2.seconds)
        assertIs<PreviewStatus.Running>(preview.status.value)
        shell("screencap -p /sdcard/Download/c5-coil.png")

        // Offline: no project list and no network; everything comes from the download cache.
        File(storage.projectDir(id), "build/libraries.json").delete()
        val offline = assertIs<LibrarySetup.Ready>(libraries.prepare(id, offline = true), "offline uses the cache")
        assertEquals(setup.jars, offline.jars)
        writeHomeContent("Image loaded offline")
        val again = assertIs<CompileOutcome.Compiled>(compiler.compile(id))
        assertTrue(again.timings.cachedModules >= setup.jars.size, "library dex is reused: ${again.timings}")
        assertIs<PreviewLoadResult.Ready>(preview.load(id))
        awaitText("Image loaded offline")
    }

    @Test
    fun kspAppIsReportedNotCrashed() = runBlocking<Unit> {
        File(storage.checkoutDir(id), "composeApp/build.gradle.kts").let { file ->
            file.writeText(file.readText().replace("plugins {", "plugins {\n    id(\"com.google.devtools.ksp\")"))
        }
        addDependency("implementation(\"io.coil-kt.coil3:coil-compose:3.6.3\")")
        val report = checker.check(id)
        assertTrue(Blocker.AnnotationProcessing in report.blockers, "blockers: ${report.blockers}")
        assertTrue(!report.canRun)
    }

    @Test
    fun unknownLibraryIsReported() = runBlocking<Unit> {
        addDependency("implementation(\"com.shroudlabs.missing:does-not-exist:1.0.0\")")
        val report = checker.check(id)
        assertEquals(listOf<Blocker>(Blocker.LibrariesNotFound(listOf("does-not-exist"))), report.blockers)
    }

    private fun addDependency(line: String) {
        val file = File(storage.checkoutDir(id), "composeApp/build.gradle.kts")
        file.writeText(file.readText().replace("commonMain.dependencies {", "commonMain.dependencies {\n            $line"))
    }

    private fun writeHomeContent(loadedText: String) {
        File(storage.checkoutDir(id), HOME_CONTENT).writeText(
            """
            package com.shroudlabs.hello.home

            import androidx.compose.foundation.layout.Column
            import androidx.compose.foundation.layout.size
            import androidx.compose.material3.Text
            import androidx.compose.runtime.*
            import androidx.compose.ui.Modifier
            import androidx.compose.ui.unit.dp
            import coil3.compose.AsyncImage
            import com.shroudlabs.hello.shroud.shroudId
            import kotlin.io.encoding.Base64
            import kotlin.io.encoding.ExperimentalEncodingApi

            @OptIn(ExperimentalEncodingApi::class)
            private val PIXEL = Base64.decode("$PNG")

            @Composable
            fun HomeContent(title: String) {
                var state by remember { mutableStateOf("Loading image") }
                Column(modifier = Modifier.shroudId("home/root")) {
                    Text(title, modifier = Modifier.shroudId("home/title"))
                    AsyncImage(
                        model = PIXEL,
                        contentDescription = null,
                        modifier = Modifier.size(48.dp),
                        onSuccess = { state = "$loadedText" },
                        onError = { state = "Image failed: " + it.result.throwable },
                    )
                    Text(state, modifier = Modifier.shroudId("home/state"))
                }
            }

            @Composable
            fun HomePreview() {
                HomeContent(title = "Hello, World!")
            }
            """.trimIndent(),
        )
    }

    private suspend fun launchLab() {
        val intent = Intent(instrumentation.targetContext, PreviewLabActivity::class.java)
            .putExtra(PreviewLabActivity.EXTRA_PROJECT_ID, id.value)
        scenario = ActivityScenario.launch(intent)
        val status = withTimeout(90.seconds) { preview.status.first { it is PreviewStatus.Running || it is PreviewStatus.Stopped } }
        assertIs<PreviewStatus.Running>(status, "status: $status")
    }

    private suspend fun awaitText(text: String) = withTimeout(30.seconds) {
        var nodes = preview.describe()
        while (nodes.none { it.text == text }) {
            Log.i(TAG, "waiting for '$text', state: ${nodes.firstOrNull { it.shroudId == "home/state" }?.text}")
            delay(500)
            nodes = preview.describe()
        }
    }

    private fun shell(command: String) {
        android.os.ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() }
    }

    private fun copyAssets(assets: AssetManager, path: String, to: File) {
        val children = assets.list(path).orEmpty()
        if (children.isEmpty()) {
            to.parentFile?.mkdirs()
            assets.open(path).use { input -> to.outputStream().use { input.copyTo(it) } }
        } else {
            children.forEach { copyAssets(assets, "$path/$it", File(to, it)) }
        }
    }

    private companion object {
        const val TAG = "LibrariesDeviceTest"
        const val TEMPLATE = "preview-template"
        const val HOME_CONTENT = "composeApp/src/commonMain/kotlin/com/shroudlabs/hello/home/HomeContent.kt"
        const val PNG = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
        val testAssets: AssetManager = InstrumentationRegistry.getInstrumentation().context.assets
    }
}
