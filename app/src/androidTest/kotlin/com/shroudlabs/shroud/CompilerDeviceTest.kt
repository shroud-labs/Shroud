package com.shroudlabs.shroud

import android.app.ActivityManager
import android.os.Process
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.shroudlabs.shroud.core.data.ProjectStorage
import com.shroudlabs.shroud.core.data.Secret
import com.shroudlabs.shroud.core.data.SecretStore
import com.shroudlabs.shroud.core.domain.AgentEvent
import com.shroudlabs.shroud.core.domain.ChangeRequest
import com.shroudlabs.shroud.core.domain.ChangeRequestId
import com.shroudlabs.shroud.core.domain.CodeAgent
import com.shroudlabs.shroud.core.domain.CodeValidator
import com.shroudlabs.shroud.core.domain.FailureReason
import com.shroudlabs.shroud.core.domain.InputMode
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.engine.compiler.CompileOutcome
import com.shroudlabs.shroud.engine.compiler.CompilerClient
import com.shroudlabs.shroud.engine.workspace.BootstrapResult
import com.shroudlabs.shroud.engine.workspace.NewProjectSpec
import com.shroudlabs.shroud.engine.workspace.Workspace
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/**
 * C1 acceptance on a device: the real template compiled in the `:compiler` process through the dev
 * build's Koin graph. Needs network (template download). The agent test also needs the Anthropic
 * key piped into the app's `files/anthropic_key` (deleted on read); without it it is skipped.
 */
@RunWith(AndroidJUnit4::class)
class CompilerDeviceTest {
    private val koin = GlobalContext.get()
    private val storage = koin.get<ProjectStorage>()
    private val workspace = koin.get<Workspace>()
    private val compiler = koin.get<CompilerClient>()
    private val validator = koin.get<CodeValidator>()
    private val id = ProjectId("c1-compiler-test")
    private val home get() = File(storage.checkoutDir(id), HOME_CONTENT)

    @BeforeTest
    fun createProject() = runBlocking<Unit> {
        storage.delete(id)
        val spec = NewProjectSpec(appName = "Compiler Demo", packageName = "cz.example.compilerdemo", repoName = "compiler-demo")
        assertIs<BootstrapResult.Created>(workspace.createFromTemplate(id, spec))
    }

    @AfterTest
    fun deleteProject() = runBlocking { storage.delete(id) }

    @Test
    fun compilesTheTemplateAndReusesTheCache() = runBlocking<Unit> {
        val cold = assertIs<CompileOutcome.Compiled>(compiler.compile(id), "cold compile")
        val cached = assertIs<CompileOutcome.Compiled>(compiler.compile(id), "cached compile")
        home.appendText("\nprivate val touched = 1\n")
        val warm = assertIs<CompileOutcome.Compiled>(compiler.compile(id), "warm compile after an edit")
        Log.i(TAG, "cold: ${cold.timings}")
        Log.i(TAG, "cached: ${cached.timings}")
        // An edit replaces the module's cache entry, so only the latest build's dex files still exist.
        Log.i(TAG, "warm: ${warm.timings}, dex bytes=${warm.modules.map { m -> m.name to m.dexFiles.sumOf { it.length() } }}")
        assertTrue(cold.modules.isNotEmpty() && cold.modules.all { m -> m.dexFiles.isNotEmpty() })
        assertEquals(cold.modules.size, cached.timings.cachedModules)
        assertTrue(validator.validate(id).isEmpty())
    }

    @Test
    fun typeErrorPointsAtTheFileAndLine() = runBlocking<Unit> {
        val lines = home.readLines().size
        home.appendText("\nprivate val broken: Int = \"text\"\n")
        val errors = validator.validate(id)
        Log.i(TAG, "type error: $errors")
        val error = errors.first()
        assertEquals(HOME_CONTENT, error.range?.path)
        assertEquals(lines + 2, error.range?.startLine)
        assertTrue("mismatch" in error.message, error.message)
    }

    @Test
    fun killingTheCompilerMidCompileFailsAndRecovers() = runBlocking<Unit> {
        val myPid = Process.myPid()
        File(compiler.outputDir(id), "modules").deleteRecursively()
        val pending = async { compiler.compile(id) }
        val compilerPid = withTimeout(30_000) {
            var pid: Int? = null
            while (pid == null) {
                delay(50)
                pid = compilerPid()
            }
            pid
        }
        delay(KILL_AFTER_MS)
        Process.killProcess(compilerPid)
        val outcome = pending.await()
        Log.i(TAG, "after kill: $outcome")
        val failed = assertIs<CompileOutcome.Failed>(outcome)
        assertIs<FailureReason.Unexpected>(failed.reason)
        assertEquals(myPid, Process.myPid())
        assertIs<CompileOutcome.Compiled>(compiler.compile(id), "the restarted compiler works again")
        assertTrue(compilerPid() != compilerPid)
    }

    @Test
    fun agentAddsAButtonValidatedByTheCompiler() = runBlocking<Unit> {
        val keyFile = File(context.filesDir, "anthropic_key")
        val key = keyFile.takeIf { it.exists() }?.readText()?.trim().also { keyFile.delete() }
        assumeTrue("No Anthropic key provided", !key.isNullOrBlank())
        val secrets = koin.get<SecretStore>()
        val previousKey = secrets.get(Secret.AnthropicApiKey)
        secrets.put(Secret.AnthropicApiKey, key!!)
        try {
            val request = ChangeRequest(
                id = ChangeRequestId("c1-agent"),
                projectId = id,
                instruction = "add a button under the title",
                inputMode = InputMode.Typed,
                selection = null,
                requestedAt = Clock.System.now(),
            )
            val events = withTimeout(10.minutes) {
                koin.get<CodeAgent>().run(request).onEach { Log.i(TAG, "agent: $it") }.toList()
            }
            assertIs<AgentEvent.Completed>(events.last(), events.toString())
            assertTrue(events.any { it is AgentEvent.Validated && it.diagnostics.isEmpty() })
            assertTrue("Button(" in home.readText())
            Log.i(TAG, "HomeContent.kt after the agent:\n${home.readText()}")
            assertIs<CompileOutcome.Compiled>(compiler.compile(id))
        } finally {
            if (previousKey != null) secrets.put(Secret.AnthropicApiKey, previousKey) else secrets.remove(Secret.AnthropicApiKey)
        }
    }

    private fun compilerPid(): Int? = context.getSystemService(ActivityManager::class.java).runningAppProcesses
        ?.firstOrNull { it.processName == "${context.packageName}:compiler" }?.pid

    private companion object {
        const val TAG = "CompilerDeviceTest"
        const val HOME_CONTENT = "composeApp/src/commonMain/kotlin/cz/example/compilerdemo/home/HomeContent.kt"
        const val KILL_AFTER_MS = 700L
        val context = InstrumentationRegistry.getInstrumentation().targetContext
    }
}
