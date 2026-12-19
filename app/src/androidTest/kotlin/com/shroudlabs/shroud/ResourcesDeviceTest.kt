package com.shroudlabs.shroud

import android.content.Intent
import android.content.res.AssetManager
import android.graphics.Bitmap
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
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.engine.compiler.CompileOutcome
import com.shroudlabs.shroud.engine.compiler.CompilerClient
import com.shroudlabs.shroud.engine.libraries.CompatibilityChecker
import com.shroudlabs.shroud.engine.preview.CompiledPreview
import com.shroudlabs.shroud.engine.preview.PreviewNode
import com.shroudlabs.shroud.engine.preview.PreviewStatus
import com.shroudlabs.shroud.lab.PreviewLabActivity
import java.io.File
import kotlin.math.max
import kotlin.math.min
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
 * C6 acceptance: Compose resources run embedded. The archived JetBrains template (CMP 1.5,
 * `painterResource("compose-multiplatform.xml")` from Java resources, Material 2) and a current
 * `composeResources/` app (generated `Res`: drawable, strings, plurals, font, files) both show
 * their image after the `AnimatedVisibility` toggle. Needs network for the first download.
 */
@RunWith(AndroidJUnit4::class)
class ResourcesDeviceTest {
    private val koin = GlobalContext.get()
    private val storage = koin.get<ProjectStorage>()
    private val compiler = koin.get<CompilerClient>()
    private val preview = koin.get<CompiledPreview>()
    private val checker = koin.get<CompatibilityChecker>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val id = ProjectId("c6-resources-test")
    private val shroudPid = Process.myPid()
    private var scenario: ActivityScenario<PreviewLabActivity>? = null

    @BeforeTest
    fun clean() = runBlocking {
        storage.delete(id)
    }

    @AfterTest
    fun cleanUp() = runBlocking {
        scenario?.close()
        storage.delete(id)
        assertEquals(shroudPid, Process.myPid())
    }

    @Test
    fun legacyJetBrainsTemplateRunsWithItsImage() = runBlocking<Unit> {
        copyAssets(testAssets, LEGACY, storage.checkoutDir(id))
        val report = checker.check(id)
        Log.i(TAG, "legacy report: ${report.blockers}")
        assertTrue(report.canRun, "blockers: ${report.blockers}")

        val t0 = System.currentTimeMillis()
        val compiled = assertIs<CompileOutcome.Compiled>(compiler.compile(id), "the legacy template compiles")
        Log.i(TAG, "legacy compiled in ${System.currentTimeMillis() - t0} ms: ${compiled.timings}, modules ${compiled.modules.map { it.name }}")
        assertTrue(File(compiled.resources, "compose-multiplatform.xml").isFile)

        launchLab()
        val button = awaitText("Hello, World!")
        val area = below(button)
        val before = colourfulPixels(area)
        tap(button)
        awaitText("Hello, Android")
        delay(1.seconds)
        val after = colourfulPixels(area)
        shell("screencap -p /sdcard/Download/c6-legacy.png")
        Log.i(TAG, "legacy colourful pixels below the button: $before → $after")
        assertTrue(after > before + MIN_IMAGE_PIXELS, "the image appeared: $before → $after")
        assertIs<PreviewStatus.Running>(preview.status.value)
    }

    @Test
    fun composeResourcesAppRunsWithGeneratedRes() = runBlocking<Unit> {
        copyAssets(testAssets, TEMPLATE, storage.checkoutDir(id))
        val checkout = storage.checkoutDir(id)
        copyAssets(testAssets, RESOURCES, File(checkout, "composeApp/src/commonMain/composeResources"))
        File(checkout, "composeApp/build.gradle.kts").let { file ->
            file.writeText(
                file.readText().replace(
                    "commonMain.dependencies {",
                    "commonMain.dependencies {\n            implementation(\"org.jetbrains.compose.components:components-resources:1.13.0\")",
                ),
            )
        }
        File(checkout, HOME_CONTENT).writeText(HOME)

        val t0 = System.currentTimeMillis()
        val compiled = assertIs<CompileOutcome.Compiled>(compiler.compile(id), "Res accessors compile")
        Log.i(TAG, "resources app compiled in ${System.currentTimeMillis() - t0} ms: ${compiled.timings}, providers ${compiled.providers}")
        assertTrue("org.jetbrains.compose.resources.AndroidContextProvider" in compiled.providers)

        launchLab()
        awaitText("Hello from resources")
        awaitText("3 apples")
        awaitText("Read from files/hello.txt")
        // Served by the AssetManager (as fonts need), not only by the class loader fallback.
        awaitText("file:///android_asset/composeResources/shroud_template_hello.composeapp.generated.resources/files/hello.txt")
        val toggle = node("home/toggle")
        val area = below(toggle)
        val before = colourfulPixels(area)
        tap(toggle)
        node("home/image")
        delay(1.seconds)
        val after = colourfulPixels(area)
        shell("screencap -p /sdcard/Download/c6-compose-resources.png")
        Log.i(TAG, "colourful pixels below the toggle: $before → $after")
        assertTrue(after > before + MIN_IMAGE_PIXELS, "the image appeared: $before → $after")
        assertIs<PreviewStatus.Running>(preview.status.value)
    }

    private suspend fun launchLab() {
        val intent = Intent(instrumentation.targetContext, PreviewLabActivity::class.java)
            .putExtra(PreviewLabActivity.EXTRA_PROJECT_ID, id.value)
        scenario = ActivityScenario.launch(intent)
        val status = withTimeout(180.seconds) { preview.status.first { it is PreviewStatus.Running || it is PreviewStatus.Stopped } }
        assertIs<PreviewStatus.Running>(status, "status: $status")
    }

    private suspend fun awaitText(text: String): PreviewNode = withTimeout(30.seconds) {
        var tries = 0
        var found = preview.describe().firstOrNull { it.text == text }
        while (found == null) {
            delay(300)
            val nodes = preview.describe()
            if (++tries % 10 == 0) Log.i(TAG, "waiting for '$text': ${preview.status.value}, texts ${nodes.mapNotNull { it.text }}")
            found = nodes.firstOrNull { it.text == text }
        }
        found
    }

    private suspend fun node(shroudId: String): PreviewNode = withTimeout(30.seconds) {
        var found = preview.describe().firstOrNull { it.shroudId == shroudId }
        while (found == null) {
            delay(300)
            found = preview.describe().firstOrNull { it.shroudId == shroudId }
        }
        found
    }

    /** The surface area under [node], in screen pixels. */
    private fun below(node: PreviewNode): Rect {
        val (x, y, surface) = surfaceOrigin()
        return Rect(x, y + node.bounds.bottom, x + surface.width, y + surface.height)
    }

    /** Pixels with clearly saturated colour: the Compose logo is blue, purple and green on white. */
    private fun colourfulPixels(area: Rect): Int {
        val shot: Bitmap = instrumentation.uiAutomation.takeScreenshot()
        var count = 0
        for (y in max(area.top, 0) until min(area.bottom, shot.height) step 2) {
            for (x in max(area.left, 0) until min(area.right, shot.width) step 2) {
                val c = shot.getPixel(x, y)
                val r = (c shr 16) and 0xff
                val g = (c shr 8) and 0xff
                val b = c and 0xff
                if (max(r, max(g, b)) - min(r, min(g, b)) > 80) count++
            }
        }
        return count
    }

    private fun tap(node: PreviewNode) {
        val (x, y) = surfaceOrigin()
        shell("input tap ${x + node.bounds.centerX()} ${y + node.bounds.centerY()}")
    }

    private fun surfaceOrigin(): Triple<Int, Int, SurfaceView> {
        val origin = IntArray(2)
        var surface: SurfaceView? = null
        scenario!!.onActivity { activity ->
            surface = activity.window.decorView.findSurface()!!.also { it.getLocationOnScreen(origin) }
        }
        return Triple(origin[0], origin[1], surface!!)
    }

    private fun View.findSurface(): SurfaceView? {
        if (this is SurfaceView) return this
        if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).findSurface()?.let { return it }
        return null
    }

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

    private companion object {
        const val TAG = "ResourcesDeviceTest"
        const val LEGACY = "legacy-cmp-template"
        const val TEMPLATE = "preview-template"
        const val RESOURCES = "compose-resources"
        const val MIN_IMAGE_PIXELS = 2_000
        const val HOME_CONTENT = "composeApp/src/commonMain/kotlin/com/shroudlabs/hello/home/HomeContent.kt"
        val testAssets: AssetManager = InstrumentationRegistry.getInstrumentation().context.assets

        val HOME = """
            package com.shroudlabs.hello.home

            import androidx.compose.animation.AnimatedVisibility
            import androidx.compose.foundation.Image
            import androidx.compose.foundation.layout.Column
            import androidx.compose.foundation.layout.size
            import androidx.compose.material3.Button
            import androidx.compose.material3.Text
            import androidx.compose.runtime.*
            import androidx.compose.ui.Modifier
            import androidx.compose.ui.text.font.FontFamily
            import androidx.compose.ui.unit.dp
            import com.shroudlabs.hello.shroud.shroudId
            import org.jetbrains.compose.resources.Font
            import org.jetbrains.compose.resources.painterResource
            import org.jetbrains.compose.resources.pluralStringResource
            import org.jetbrains.compose.resources.stringResource
            import shroud_template_hello.composeapp.generated.resources.Res
            import shroud_template_hello.composeapp.generated.resources.apples
            import shroud_template_hello.composeapp.generated.resources.compose_multiplatform
            import shroud_template_hello.composeapp.generated.resources.greeting
            import shroud_template_hello.composeapp.generated.resources.test_font

            @Composable
            fun HomeContent(title: String) {
                var show by remember { mutableStateOf(false) }
                var fileText by remember { mutableStateOf("") }
                LaunchedEffect(Unit) { fileText = Res.readBytes("files/hello.txt").decodeToString().trim() }
                Column(modifier = Modifier.shroudId("home/root")) {
                    Text(stringResource(Res.string.greeting), fontFamily = FontFamily(Font(Res.font.test_font)), modifier = Modifier.shroudId("home/title"))
                    Text(pluralStringResource(Res.plurals.apples, 3, 3))
                    Text(fileText)
                    Text(Res.getUri("files/hello.txt"))
                    Button(onClick = { show = !show }, modifier = Modifier.shroudId("home/toggle")) { Text("Toggle") }
                    AnimatedVisibility(show) {
                        Image(painterResource(Res.drawable.compose_multiplatform), null, Modifier.size(240.dp).shroudId("home/image"))
                    }
                }
            }

            @Composable
            fun HomePreview() {
                HomeContent(title = "Hello, World!")
            }
        """.trimIndent()
    }
}
