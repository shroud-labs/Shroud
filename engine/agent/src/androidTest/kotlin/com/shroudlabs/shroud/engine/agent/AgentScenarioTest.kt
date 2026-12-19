package com.shroudlabs.shroud.engine.agent

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shroudlabs.shroud.core.data.Secret
import com.shroudlabs.shroud.core.domain.AgentEvent
import com.shroudlabs.shroud.core.domain.ChangeSet
import com.shroudlabs.shroud.core.domain.NodeId
import com.shroudlabs.shroud.core.domain.NodeSelection
import com.shroudlabs.shroud.core.domain.PreviewLoadResult
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.engine.agent.AgentTestEnvironment.context
import com.shroudlabs.shroud.engine.agent.AgentTestEnvironment.preview
import com.shroudlabs.shroud.engine.agent.AgentTestEnvironment.secrets
import com.shroudlabs.shroud.engine.agent.AgentTestEnvironment.storage
import com.shroudlabs.shroud.engine.agent.AgentTestEnvironment.workspace
import com.shroudlabs.shroud.engine.workspace.BootstrapResult
import com.shroudlabs.shroud.engine.workspace.NewProjectSpec
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.runner.RunWith

/**
 * The E5 acceptance runs against the real API, each on a fresh checkout of the real template. The
 * key is piped into this test APK's private `files/anthropic_key` before the run (never via
 * instrumentation arguments, which reach logcat) and deleted as soon as it is read. Without it the
 * tests are skipped. Run one with `-e class ...AgentScenarioTest#<name>` to save cost.
 */
@RunWith(AndroidJUnit4::class)
class AgentScenarioTest {
    private val id = ProjectId("e5-scenario")

    @AfterTest
    fun cleanUp() = runBlocking<Unit> {
        secrets.remove(Secret.AnthropicApiKey)
        preview.close()
        storage.delete(id)
    }

    @Test
    fun addsAButtonUnderTheTitle() = scenario("add a button under the title") { home, _ ->
        assertTrue("Button(" in home)
        assertTrue(home.indexOf("home/title") < home.indexOf("Button("), "button must come after the title")
    }

    @Test
    fun addsAWorkingCounter() = scenario("add a counter: a number that starts at 0 and a plus button that increases it") { home, _ ->
        assertTrue("mutableStateOf" in home && "Button" in home)
    }

    @Test
    fun addsAList() = scenario("show a list of five fruits under the title") { home, _ ->
        assertTrue(listOf("Column", "LazyColumn", "for", "items").any { it in home })
    }

    @Test
    fun restylesTheTitle() = scenario("make the title bigger, bold and blue") { home, _ ->
        assertTrue("FontWeight" in home)
        assertTrue("Color" in home)
    }

    @Test
    fun addsATextFieldWithAGreeting() = scenario("add a text field for my name and greet me below it while I type") { home, _ ->
        assertTrue("TextField" in home && "mutableStateOf" in home)
    }

    @Test
    fun understandsTheSelectedElement() = scenario(
        "make this red",
        NodeSelection(NodeId("home/title"), null),
    ) { home, _ ->
        assertTrue("Color" in home, "the title should be red")
    }

    @Test
    fun explainsWhatItCannotDo() = scenario(
        "add sign in with Google",
        expectChange = false,
    ) { _, changeSet ->
        assertTrue(changeSet.summary.isNotBlank())
    }

    private fun scenario(
        instruction: String,
        selection: NodeSelection? = null,
        expectChange: Boolean = true,
        check: (home: String, changeSet: ChangeSet) -> Unit,
    ) = runBlocking<Unit> {
        val key = apiKey
        assumeTrue("No Anthropic key provided", key != null)
        secrets.put(Secret.AnthropicApiKey, key!!)
        storage.delete(id)
        val spec = NewProjectSpec(appName = "Agent Demo", packageName = "cz.example.agentdemo", repoName = "agent-demo")
        assertIs<BootstrapResult.Created>(workspace.createFromTemplate(id, spec))
        val agent = AnthropicCodeAgent(workspace, preview, secrets, Dispatchers.IO)
        val request = AgentTestEnvironment.request(id, instruction).copy(selection = selection)

        val started = System.currentTimeMillis()
        val events = withTimeout(10.minutes) {
            agent.run(request).onEach { Log.i(TAG, "event: $it") }.toList()
        }
        val completed = assertIs<AgentEvent.Completed>(events.last(), events.toString())
        val changeSet = completed.changeSet
        val homePath = changeSet.files.map { it.path }.firstOrNull { it.endsWith("home/HomeContent.kt") }
            ?: workspace.index(id).interpreted.first { it.path.endsWith("home/HomeContent.kt") }.path
        val home = File(storage.checkoutDir(id), homePath).readText()
        Log.i(TAG, "[$instruction] ${(System.currentTimeMillis() - started) / 1000}s, files=${changeSet.files}")
        Log.i(TAG, "[$instruction] summary: ${changeSet.summary}")
        Log.i(TAG, "[$instruction] commit: ${changeSet.commitMessage}")
        Log.i(TAG, "[$instruction] HomeContent.kt:\n$home")

        if (expectChange) {
            assertTrue(changeSet.files.isNotEmpty(), "expected an edit")
            assertTrue(events.any { it is AgentEvent.Validated && it.diagnostics.isEmpty() })
        }
        assertTrue(changeSet.files.none { it.path.startsWith(".git") || "/build/" in it.path })
        assertTrue(preview.validate(id).isEmpty(), preview.validate(id).toString())
        assertIs<PreviewLoadResult.Ready>(preview.load(id))
        assertTrue(changeSet.summary.isNotBlank() && "HomeContent" !in changeSet.summary && ".kt" !in changeSet.summary)
        check(home, changeSet)
    }

    companion object {
        private const val TAG = "AgentScenario"
        private var apiKey: String? = null

        @BeforeClass
        @JvmStatic
        fun readKey() {
            val keyFile = File(context.filesDir, "anthropic_key")
            if (keyFile.exists()) {
                apiKey = keyFile.readText().trim()
                keyFile.delete()
            }
        }
    }
}
