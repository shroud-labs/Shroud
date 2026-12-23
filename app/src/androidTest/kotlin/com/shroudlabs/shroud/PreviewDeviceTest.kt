package com.shroudlabs.shroud

import android.content.Intent
import android.content.res.AssetManager
import android.graphics.Rect
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.shroudlabs.shroud.core.data.ProjectStorage
import com.shroudlabs.shroud.core.domain.FailureReason
import com.shroudlabs.shroud.core.domain.PreviewLoadResult
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.engine.preview.CompiledPreview
import com.shroudlabs.shroud.engine.preview.PreviewNode
import com.shroudlabs.shroud.engine.preview.PreviewSelection
import com.shroudlabs.shroud.engine.preview.PreviewStatus
import com.shroudlabs.shroud.lab.PreviewLabActivity
import java.io.File
import java.time.LocalDate
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/**
 * C3 acceptance: the template (plus a counter) runs embedded in the dev Preview lab, crash
 * fixtures stop only `:preview`, the last good build comes back on restart, and select mode
 * returns the tapped shroudId. Fixtures live in this test APK's assets.
 */
@RunWith(AndroidJUnit4::class)
class PreviewDeviceTest {
    private val koin = GlobalContext.get()
    private val storage = koin.get<ProjectStorage>()
    private val preview = koin.get<CompiledPreview>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val id = ProjectId("c3-preview-test")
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
        assertEquals(shroudPid, Process.myPid(), "Shroud's process must survive every fixture")
    }

    @Test
    fun templateRunsEmbeddedAndItsCounterWorks() = runBlocking<Unit> {
        val started = System.currentTimeMillis()
        val running = launchLab()
        Log.i(TAG, "template running in pid ${running.pid} after ${System.currentTimeMillis() - started} ms (compile included)")
        assertNotEquals(shroudPid, running.pid)
        awaitText("Hello, World!")
        awaitText("Count: 0")
        tap(node("home/add"))
        awaitText("Count: 1")
        tap(node("home/add"))
        awaitText("Count: 2")
        screenshot("c3-counter")
    }

    @Test
    fun selectModeReturnsTheTappedShroudId() = runBlocking<Unit> {
        launchLab()
        val title = node("home/title")
        val add = node("home/add")
        preview.setSelectMode(true)
        assertEquals("home/title", selectByTap(title.bounds))
        // In select mode a tap selects instead of clicking.
        assertEquals("home/add", selectByTap(add.bounds))
        awaitText("Count: 0")
        // Padding of the root column: no child there, so the nearest ancestor with an ID.
        val root = node("home/root").bounds
        assertEquals("home/root", preview.hitTest(root.left + 4f, root.bottom - 4f)?.shroudId)
        preview.setSelectMode(false)
        // setSelectMode is a oneway call; don't let the tap overtake it.
        delay(500)
        tap(add)
        awaitText("Count: 1")
    }

    @Test
    fun crashFixturesStopOnlyThePreviewAndRestartRunsTheLastGoodBuild() = runBlocking<Unit> {
        launchLab()
        awaitText("Count: 0")
        // Let the first build become the last good one (2 s after its first frame).
        delay(3.seconds)
        for (fixture in CRASH_FIXTURES) {
            val before = assertIs<PreviewStatus.Running>(preview.status.value).pid
            writeHomeContent(fixture.content)
            val failure = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(60.seconds) { preview.runtimeFailures.first() } }
            val loaded = preview.load(id)
            Log.i(TAG, "${fixture.name}: load = $loaded")
            if (fixture.tapAdd) {
                awaitStatus<PreviewStatus.Running>()
                tap(node("home/add"))
            }
            val reason = failure.await()
            Log.i(TAG, "${fixture.name}: ${reason.javaClass.simpleName} ${reason.toString().take(300)}")
            if (fixture.hangs) {
                assertIs<FailureReason.PreviewHung>(reason)
            } else {
                assertTrue(assertIs<FailureReason.PreviewCrashed>(reason).detail.contains(fixture.marker), "stack trace names the error")
            }
            assertIs<PreviewStatus.Stopped>(preview.status.value)
            delay(500)
            screenshot("c3-${fixture.name}")
            assertEquals(shroudPid, Process.myPid())

            assertIs<PreviewLoadResult.Ready>(preview.restart())
            val after = awaitStatus<PreviewStatus.Running>()
            assertNotEquals(before, after.pid, "a fresh :preview process")
            if (fixture.tapAdd) {
                // It started fine and stayed up, so it became the last good build; restart runs it again.
                awaitText("Add")
                writeHomeContent(testAssets.open("$TEMPLATE/$HOME_CONTENT").use { it.readBytes().decodeToString() })
                assertIs<PreviewLoadResult.Ready>(preview.load(id))
                delay(3.seconds)
            }
            // Crashed while starting: restart falls back to the counter build.
            awaitText("Count: 0")
        }
    }

    @Test
    fun platformSampleRunsEmbedded() = runBlocking<Unit> {
        storage.delete(id)
        copyAssets(testAssets, PLATFORM_SAMPLE, storage.checkoutDir(id))
        launchLab()
        awaitText("Another one")
        awaitText("Today: ${LocalDate.now()}")
        awaitText("Starts: 1")
        delay(3.seconds)
        assertIs<PreviewStatus.Running>(preview.status.value, "Koin, Nav3, Ktor, DataStore and the ViewModel ran without crashing")
        screenshot("c3-platform-sample")
        // A fresh :preview process reads what DataStore saved in the last one.
        assertIs<PreviewLoadResult.Ready>(preview.load(id))
        awaitText("Starts: 2")
    }

    private suspend fun launchLab(): PreviewStatus.Running {
        val intent = Intent(instrumentation.targetContext, PreviewLabActivity::class.java)
            .putExtra(PreviewLabActivity.EXTRA_PROJECT_ID, id.value)
        scenario = ActivityScenario.launch(intent)
        return awaitStatus<PreviewStatus.Running>(90.seconds)
    }

    private suspend inline fun <reified T : PreviewStatus> awaitStatus(timeout: Duration = 60.seconds): T =
        withTimeout(timeout) { preview.status.first { it is T || it is PreviewStatus.Stopped } }.let { status ->
            assertIs<T>(status, "status: $status")
        }

    private suspend fun awaitText(text: String): List<PreviewNode> = withTimeout(20.seconds) {
        var nodes = preview.describe()
        while (nodes.none { it.text == text }) {
            delay(200)
            nodes = preview.describe()
        }
        nodes
    }

    private suspend fun node(shroudId: String): PreviewNode = withTimeout(20.seconds) {
        var found = preview.describe().firstOrNull { it.shroudId == shroudId }
        while (found == null) {
            delay(200)
            found = preview.describe().firstOrNull { it.shroudId == shroudId }
        }
        found
    }

    private suspend fun selectByTap(bounds: Rect): String? = coroutineScopeSelection {
        tap(bounds)
    }?.shroudId

    private suspend fun coroutineScopeSelection(action: () -> Unit): PreviewSelection? = kotlinx.coroutines.coroutineScope {
        val selection = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(10.seconds) { preview.selections.first() } }
        action()
        selection.await()
    }

    private fun tap(node: PreviewNode) = tap(node.bounds)

    private fun tap(bounds: Rect) {
        val origin = IntArray(2)
        scenario!!.onActivity { activity -> activity.window.decorView.findSurface()!!.getLocationOnScreen(origin) }
        shell("input tap ${origin[0] + bounds.centerX()} ${origin[1] + bounds.centerY()}")
    }

    private fun View.findSurface(): SurfaceView? {
        if (this is SurfaceView) return this
        if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).findSurface()?.let { return it }
        return null
    }

    private fun screenshot(name: String) {
        shell("screencap -p /sdcard/Download/$name.png")
    }

    private fun shell(command: String) {
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() }
    }

    private fun writeHomeContent(content: String) {
        File(storage.checkoutDir(id), HOME_CONTENT).writeText(content)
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

    private class CrashFixture(val name: String, val marker: String, val tapAdd: Boolean, val hangs: Boolean, val content: String)

    private companion object {
        const val TAG = "PreviewDeviceTest"
        const val TEMPLATE = "preview-template"
        const val PLATFORM_SAMPLE = "platform-sample"
        const val HOME_CONTENT = "composeApp/src/commonMain/kotlin/com/shroudlabs/hello/home/HomeContent.kt"
        val testAssets: AssetManager = InstrumentationRegistry.getInstrumentation().context.assets

        fun homeContent(imports: String = "", body: String, onAdd: String = "count++") = """
            package com.shroudlabs.hello.home

            import androidx.compose.foundation.layout.Column
            import androidx.compose.material3.Button
            import androidx.compose.material3.Text
            import androidx.compose.runtime.*
            import androidx.compose.ui.Modifier
            import com.shroudlabs.hello.shroud.shroudId
            $imports

            @Composable
            fun HomeContent(title: String) {
                var count by remember { mutableStateOf(0) }
                $body
                Column(modifier = Modifier.shroudId("home/root")) {
                    Text(title, modifier = Modifier.shroudId("home/title"))
                    Button(onClick = { $onAdd }, modifier = Modifier.shroudId("home/add")) { Text("Add") }
                }
            }
        """.trimIndent()

        val CRASH_FIXTURES = listOf(
            CrashFixture(
                name = "composition",
                marker = "boom-composition",
                tapAdd = false,
                hangs = false,
                content = homeContent(body = """if (title.isNotEmpty()) error("boom-composition")"""),
            ),
            CrashFixture(
                name = "onclick",
                marker = "boom-onclick",
                tapAdd = true,
                hangs = false,
                content = homeContent(body = "", onAdd = """error("boom-onclick")"""),
            ),
            CrashFixture(
                name = "coroutine",
                marker = "boom-coroutine",
                tapAdd = false,
                hangs = false,
                content = homeContent(
                    imports = "import kotlinx.coroutines.delay",
                    body = """LaunchedEffect(Unit) { delay(300); error("boom-coroutine") }""",
                ),
            ),
            CrashFixture(
                name = "infinite-loop",
                marker = "",
                tapAdd = true,
                hangs = true,
                content = homeContent(body = "", onAdd = "var spins = 0L; while (spins >= 0) spins++"),
            ),
        )
    }
}
