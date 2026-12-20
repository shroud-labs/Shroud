package com.shroudlabs.shroud

import android.content.res.AssetManager
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.StringRes
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.shroudlabs.shroud.core.data.ProjectRepository
import com.shroudlabs.shroud.core.data.ProjectStorage
import com.shroudlabs.shroud.core.domain.AgentEvent
import com.shroudlabs.shroud.core.domain.ChangeRequest
import com.shroudlabs.shroud.core.domain.ChangeSet
import com.shroudlabs.shroud.core.domain.CodeAgent
import com.shroudlabs.shroud.core.domain.CommitResult
import com.shroudlabs.shroud.core.domain.FailureReason
import com.shroudlabs.shroud.core.domain.FileChange
import com.shroudlabs.shroud.core.domain.FileChangeKind
import com.shroudlabs.shroud.core.domain.GitRepository
import com.shroudlabs.shroud.core.domain.Project
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.ProjectOrigin
import com.shroudlabs.shroud.engine.compiler.CompileOutcome
import com.shroudlabs.shroud.engine.compiler.CompilerClient
import com.shroudlabs.shroud.engine.preview.CompiledPreview
import com.shroudlabs.shroud.engine.preview.PreviewNode
import com.shroudlabs.shroud.engine.preview.PreviewStatus
import com.shroudlabs.shroud.feature.studio.R as StudioR
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.loadKoinModules
import org.koin.dsl.module

/**
 * R1 acceptance: every way a wrapped app (or its compile) can break, driven through the real
 * Studio screen. A scripted agent writes each fixture instead of Claude, so the test is offline.
 * After each break Shroud's process is still the same, the problem card offers "Let Shroud fix
 * it" and "Go back", and Go back runs the last saved version again.
 */
@RunWith(AndroidJUnit4::class)
class CrashIsolationDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val koin = GlobalContext.get()
    private val storage = koin.get<ProjectStorage>()
    private val projects = koin.get<ProjectRepository>()
    private val git = koin.get<GitRepository>()
    private val preview = koin.get<CompiledPreview>()
    private val compiler = koin.get<CompilerClient>()
    private val id = ProjectId("r1-crash-isolation")
    private val shroudPid = Process.myPid()
    private val agent = ScriptedAgent()
    private var scenario: ActivityScenario<MainActivity>? = null

    @BeforeTest
    fun createProject() = runBlocking<Unit> {
        loadKoinModules(module { single<CodeAgent> { agent } })
        projects.delete(id)
        storage.delete(id)
        copyAssets(testAssets, TEMPLATE, storage.checkoutDir(id))
        val project = Project(
            id = id,
            name = APP_NAME,
            repo = null,
            origin = ProjectOrigin.Template,
            defaultBranch = "main",
            createdAt = Clock.System.now(),
            lastGoodCommit = null,
        )
        val first = assertIs<CommitResult.Committed>(git.initialize(project, "Create $APP_NAME"))
        projects.save(project.copy(lastGoodCommit = first.commit))
    }

    @AfterTest
    fun cleanUp() = runBlocking {
        scenario?.close()
        projects.delete(id)
        storage.delete(id)
        loadKoinModules(module { single<CodeAgent> { originalAgent } })
        assertEquals(shroudPid, Process.myPid(), "Shroud's process must survive every fixture")
    }

    @Test
    fun everyAppFailureOffersFixAndGoBack() = runBlocking<Unit> {
        openStudio()
        for (fixture in APP_FIXTURES) {
            Log.i(TAG, "fixture ${fixture.name}")
            agent.next = mapOf(HOME_CONTENT to fixture.content)
            ask("break${fixture.name}")
            if (fixture.tapAdd) {
                // It starts fine; the review card shows and the user tries the new button.
                awaitScreenText(StudioR.string.studio_accept)
                tapInApp(node("home/add"))
            }
            val started = System.currentTimeMillis()
            awaitScreenText(fixture.title, timeout = 60.seconds)
            Log.i(TAG, "${fixture.name}: problem card after ${System.currentTimeMillis() - started} ms")
            assertProblemOffersFixAndGoBack()
            assertIs<PreviewStatus.Stopped>(preview.status.value)
            screenshot("r1-${fixture.name}")
            assertEquals(shroudPid, Process.myPid())

            click(StudioR.string.studio_undo)
            awaitAppText("Count: 0")
            awaitScreenText(StudioR.string.studio_send)
        }
    }

    @Test
    fun fixHandsTheCrashToTheAgentAndKeepsItsRepair() = runBlocking<Unit> {
        openStudio()
        agent.next = mapOf(HOME_CONTENT to homeContent(body = """if (title.isNotEmpty()) error("boom-fix")"""))
        ask("breakit")
        awaitScreenText(StudioR.string.studio_problem_crashed_title, timeout = 60.seconds)
        assertProblemOffersFixAndGoBack()

        agent.next = mapOf(HOME_CONTENT to homeContent(body = "", onAdd = "count += 2"))
        click(StudioR.string.studio_fix)
        awaitScreenText(StudioR.string.studio_accept, timeout = 60.seconds)
        val failure = assertIs<FailureReason.PreviewCrashed>(agent.failures.last(), "Fix passes the crash to the agent")
        assertTrue(failure.detail.contains("boom-fix"), "with the stack trace")
        tapInApp(node("home/add"))
        awaitAppText("Count: 2")
        screenshot("r1-fixed")
        click(StudioR.string.studio_accept)
        awaitScreenText(StudioR.string.studio_send)
        assertEquals(2, git.history(id, 10).size, "the repair is saved on top of the first commit")
    }

    @Test
    fun compilerOutOfMemoryOffersFixAndGoBack() = runBlocking<Unit> {
        openStudio()
        agent.next = mapOf(HUGE_FILE to hugeSource())
        ask("breakcompiler")
        val started = System.currentTimeMillis()
        awaitScreenText(StudioR.string.studio_problem_other_title, timeout = 4.minutes)
        Log.i(TAG, "compiler OOM: problem card after ${System.currentTimeMillis() - started} ms")
        assertProblemOffersFixAndGoBack()
        screenshot("r1-compiler-oom")
        assertEquals(shroudPid, Process.myPid())

        // The compiler process recovers: Go back compiles and runs the saved version.
        click(StudioR.string.studio_undo)
        awaitAppText("Count: 0", timeout = 90.seconds)
        assertIs<CompileOutcome.Compiled>(compiler.compile(id))
    }

    // --- Studio driving -------------------------------------------------------------------------

    private suspend fun openStudio() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        click(APP_NAME, timeout = 30.seconds)
        withTimeout(2.minutes) { preview.status.first { it is PreviewStatus.Running } }
        awaitAppText("Count: 0")
        // Let the first build become the last good one (2 s after its first frame).
        delay(3.seconds)
    }

    private suspend fun ask(instruction: String) {
        // ACTION_SET_TEXT did not reach the Studio field reliably; type through the IME instead.
        // One word: `input text` with spaces garbles under Gboard (topics/studio.md).
        require(' ' !in instruction)
        val field = awaitNode(20.seconds, "text field") { findNode(instrumentation.uiAutomation.rootInActiveWindow) { it.isEditable } }
        field.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        delay(500)
        shell("input text $instruction")
        awaitNode(20.seconds, "typed \"$instruction\"") {
            findNode(instrumentation.uiAutomation.rootInActiveWindow) { it.isEditable && it.text?.isNotBlank() == true }
        }
        click(StudioR.string.studio_send)
    }

    private suspend fun assertProblemOffersFixAndGoBack() {
        assertNotNull(screenNode(string(StudioR.string.studio_fix)), "Let Shroud fix it is offered")
        assertNotNull(screenNode(string(StudioR.string.studio_undo)), "Go back is offered")
    }

    private suspend fun awaitScreenText(@StringRes text: Int, timeout: Duration = 20.seconds) {
        awaitNode(timeout, string(text)) { screenNode(string(text)) }
    }

    private suspend fun click(@StringRes text: Int) = click(string(text))

    private suspend fun click(text: String, timeout: Duration = 20.seconds) {
        // Retried: a button can still be disabled for a frame (Send right after the text is set).
        awaitNode(timeout, "clickable \"$text\"") {
            var target = screenNode(text)
            while (target != null && !(target.isClickable && target.isEnabled)) target = target.parent
            target?.takeIf { it.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
        }
    }

    private fun screenNode(text: String): AccessibilityNodeInfo? =
        findNode(instrumentation.uiAutomation.rootInActiveWindow) { it.text?.toString() == text || it.contentDescription?.toString() == text }

    private suspend fun awaitNode(timeout: Duration, what: String, find: () -> AccessibilityNodeInfo?): AccessibilityNodeInfo {
        val deadline = System.currentTimeMillis() + timeout.inWholeMilliseconds
        while (System.currentTimeMillis() < deadline) {
            find()?.let { return it }
            delay(250)
        }
        screenshot("r1-timeout")
        throw AssertionError("\"$what\" not on screen after $timeout; texts: ${screenTexts()}")
    }

    private fun findNode(node: AccessibilityNodeInfo?, match: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (node == null) return null
        if (match(node)) return node
        // The embedded app's tree lives in :preview; asking a dead :preview stalls each call for seconds.
        if (node.className?.toString() == SurfaceView::class.java.name) return null
        for (i in 0 until node.childCount) findNode(node.getChild(i), match)?.let { return it }
        return null
    }

    private fun screenTexts(): List<String> = buildList {
        fun walk(node: AccessibilityNodeInfo?) {
            if (node == null) return
            (node.text ?: node.contentDescription)?.let { add(it.toString()) }
            if (node.className?.toString() == SurfaceView::class.java.name) return
            for (i in 0 until node.childCount) walk(node.getChild(i))
        }
        walk(instrumentation.uiAutomation.rootInActiveWindow)
    }

    private fun string(@StringRes id: Int) = context.getString(id)

    // --- The embedded app -----------------------------------------------------------------------

    private suspend fun awaitAppText(text: String, timeout: Duration = 30.seconds) = withTimeout(timeout) {
        while (preview.status.value !is PreviewStatus.Running || preview.describe().none { it.text == text }) delay(250)
    }

    private suspend fun node(shroudId: String): PreviewNode = withTimeout(20.seconds) {
        var found = preview.describe().firstOrNull { it.shroudId == shroudId }
        while (found == null) {
            delay(250)
            found = preview.describe().firstOrNull { it.shroudId == shroudId }
        }
        found
    }

    private fun tapInApp(node: PreviewNode) {
        val origin = IntArray(2)
        scenario!!.onActivity { activity -> activity.window.decorView.findSurface()!!.getLocationOnScreen(origin) }
        shell("input tap ${origin[0] + node.bounds.centerX()} ${origin[1] + node.bounds.centerY()}")
    }

    private fun View.findSurface(): SurfaceView? {
        if (this is SurfaceView) return this
        if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).findSurface()?.let { return it }
        return null
    }

    private fun screenshot(name: String) = shell("screencap -p /sdcard/Download/$name.png")

    private fun shell(command: String) {
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() }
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

    /** Stands in for Claude: writes [next] into the checkout and reports a finished change. */
    private inner class ScriptedAgent : CodeAgent {
        var next: Map<String, String> = emptyMap()
        val failures = mutableListOf<FailureReason?>()

        override fun run(request: ChangeRequest, previousFailure: FailureReason?): Flow<AgentEvent> = flow {
            failures += previousFailure
            val changes = next.map { (path, content) ->
                File(storage.checkoutDir(id), path).apply { parentFile?.mkdirs() }.writeText(content)
                FileChange(path, FileChangeKind.Modified)
            }
            emit(AgentEvent.Progress("Working on it"))
            emit(AgentEvent.Completed(ChangeSet(request.id, "Scripted change", "Scripted change", changes, commit = null)))
        }
    }

    private class Fixture(val name: String, @StringRes val title: Int, val tapAdd: Boolean, val content: String)

    private companion object {
        const val TAG = "CrashIsolationTest"
        const val APP_NAME = "Crash Lab"
        const val TEMPLATE = "preview-template"
        const val HOME_CONTENT = "composeApp/src/commonMain/kotlin/com/shroudlabs/hello/home/HomeContent.kt"
        const val HUGE_FILE = "composeApp/src/commonMain/kotlin/com/shroudlabs/hello/Huge.kt"
        val testAssets: AssetManager = InstrumentationRegistry.getInstrumentation().context.assets
        val originalAgent: CodeAgent = GlobalContext.get().get()

        fun homeContent(body: String, onAdd: String = "count++", imports: String = "") = """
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
                    Text("Count: ${'$'}count")
                    Button(onClick = { $onAdd }, modifier = Modifier.shroudId("home/add")) { Text("Add") }
                }
            }
        """.trimIndent()

        /** Far more declarations than fit `:compiler`'s heap (largeHeap, 576 MB on the emulator); near the limit kotlinc thrashes in GC instead of failing. */
        fun hugeSource(): String = buildString {
            appendLine("package com.shroudlabs.hello")
            for (i in 0 until HUGE_FUNCTIONS) appendLine("fun huge$i(a: Int): List<Pair<String, Int>> = listOf(\"$i\" to a + $i, \"x\" to a * $i)")
        }

        const val HUGE_FUNCTIONS = 500_000

        val APP_FIXTURES = listOf(
            Fixture(
                name = "throw",
                title = StudioR.string.studio_problem_crashed_title,
                tapAdd = false,
                content = homeContent(body = """if (title.isNotEmpty()) error("boom-composition")"""),
            ),
            Fixture(
                name = "onclick",
                title = StudioR.string.studio_problem_crashed_title,
                tapAdd = true,
                content = homeContent(body = "", onAdd = """error("boom-onclick")"""),
            ),
            Fixture(
                name = "coroutine",
                title = StudioR.string.studio_problem_crashed_title,
                tapAdd = false,
                content = homeContent(
                    imports = "import kotlinx.coroutines.delay",
                    body = """LaunchedEffect(Unit) { delay(300); error("boom-coroutine") }""",
                ),
            ),
            Fixture(
                name = "hang",
                title = StudioR.string.studio_problem_hung_title,
                tapAdd = true,
                content = homeContent(body = "", onAdd = "var spins = 0L; while (spins >= 0) spins++"),
            ),
            Fixture(
                name = "oom",
                title = StudioR.string.studio_problem_crashed_title,
                tapAdd = true,
                content = homeContent(body = "", onAdd = "val hog = ArrayList<LongArray>(); while (hog.size >= 0) hog.add(LongArray(8_000_000))"),
            ),
        )
    }
}
