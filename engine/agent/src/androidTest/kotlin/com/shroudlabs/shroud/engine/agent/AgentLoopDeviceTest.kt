package com.shroudlabs.shroud.engine.agent

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anthropic.core.jsonMapper
import com.anthropic.models.beta.messages.BetaMessage
import com.anthropic.models.beta.messages.MessageCreateParams
import com.shroudlabs.shroud.core.data.Secret
import com.shroudlabs.shroud.core.domain.AgentEvent
import com.shroudlabs.shroud.core.domain.AgentModel
import com.shroudlabs.shroud.core.domain.FailureReason
import com.shroudlabs.shroud.core.domain.FileChange
import com.shroudlabs.shroud.core.domain.FileChangeKind
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.engine.agent.AgentTestEnvironment.secrets
import com.shroudlabs.shroud.engine.agent.AgentTestEnvironment.storage
import com.shroudlabs.shroud.engine.agent.AgentTestEnvironment.validator
import com.shroudlabs.shroud.engine.agent.AgentTestEnvironment.workspace
import com.shroudlabs.shroud.engine.git.SecretRedactor
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith

/** The loop against a scripted model: real checkout, scripted validation, no network. */
@RunWith(AndroidJUnit4::class)
class AgentLoopDeviceTest {
    private val id = ProjectId("e5-loop-test")
    private val contentPath = "composeApp/src/commonMain/kotlin/demo/home/HomeContent.kt"
    private val sent = mutableListOf<MessageCreateParams>()

    @BeforeTest
    fun setUp() = runBlocking<Unit> {
        val root = storage.checkoutDir(id).apply { deleteRecursively(); mkdirs() }
        fun write(path: String, text: String) = File(root, path).apply { parentFile?.mkdirs() }.writeText(text)
        write("settings.gradle.kts", "rootProject.name = \"Demo\"\n")
        write("gradlew", "#!/bin/sh\n")
        write("CLAUDE.md", "# Demo\nKeep screens stateless.\n")
        write("shroud.yaml", "version: 2\nentry:\n  file: $contentPath\n  function: HomePreview\n")
        write(
            contentPath,
            """
            @Composable
            fun HomeContent(title: String) {
                Column(modifier = Modifier.shroudId("home/root")) {
                    Text(title, modifier = Modifier.shroudId("home/title"))
                }
            }

            @Composable
            fun HomePreview() {
                HomeContent(title = "Hello")
            }
            """.trimIndent(),
        )
        secrets.put(Secret.AnthropicApiKey, "test-key-not-real")
    }

    @AfterTest
    fun cleanUp() = runBlocking<Unit> {
        secrets.remove(Secret.AnthropicApiKey)
        storage.delete(id)
    }

    private fun agent(vararg turns: String) = AnthropicCodeAgent(
        workspace, validator, secrets, AgentTestEnvironment.settings, AgentTestEnvironment.usage,
        redactor = SecretRedactor.bundled(),
        platformLibraries = { emptyList() },
        gateway = ScriptedGateway(turns.toList()),
        ioDispatcher = Dispatchers.IO,
    )

    private inner class ScriptedGateway(private val turns: List<String>) : ClaudeGateway {
        override suspend fun turn(apiKey: String, params: MessageCreateParams): BetaMessage {
            sent += params
            return jsonMapper().readValue(turns[sent.size - 1], BetaMessage::class.java)
        }
    }

    private fun toolTurn(id: String, name: String, input: Map<String, Any>): String {
        val block = mapOf("type" to "tool_use", "id" to id, "name" to name, "input" to input)
        return message(listOf(block), "tool_use")
    }

    private fun message(content: List<Map<String, Any>>, stop: String): String = jsonMapper().writeValueAsString(
        mapOf(
            "id" to "msg_${sent.size}", "type" to "message", "role" to "assistant", "model" to AgentModel.Default.apiId,
            "content" to content, "stop_reason" to stop, "stop_sequence" to null,
            "usage" to mapOf("input_tokens" to 10, "output_tokens" to 5),
        ),
    )

    private val addButton = mapOf(
        "command" to "str_replace", "path" to contentPath,
        "old_str" to "        Text(title, modifier = Modifier.shroudId(\"home/title\"))",
        "new_str" to "        Text(title, modifier = Modifier.shroudId(\"home/title\"))\n" +
            "        Button(onClick = {}, modifier = Modifier.shroudId(\"home/button\")) { Text(\"Tap me\") }",
    )

    @Test
    fun editValidateFinishCompletesWithTheChangeSet() = runBlocking<Unit> {
        val events = agent(
            toolTurn("t1", AgentTools.EDITOR, addButton),
            toolTurn("t2", AgentTools.VALIDATE, emptyMap()),
            toolTurn("t3", AgentTools.FINISH, mapOf("summary" to "A button now sits under the title.", "commit_message" to "Add button under title")),
        ).run(AgentTestEnvironment.request(id, "add a button under the title")).toList()

        val change = FileChange(contentPath, FileChangeKind.Modified)
        assertTrue(AgentEvent.FileChanged(change) in events, events.toString())
        assertTrue(AgentEvent.Validated(emptyList()) in events, events.toString())
        val completed = assertIs<AgentEvent.Completed>(events.last())
        assertEquals("A button now sits under the title.", completed.changeSet.summary)
        assertEquals("Add button under title", completed.changeSet.commitMessage)
        assertEquals(listOf(change), completed.changeSet.files)
        assertTrue(validator.validate(id).isEmpty())
        assertEquals(3, sent.size)
        assertTrue(toolResultIds(sent[1]).contains("t1"))
    }

    @Test
    fun brokenEditsStopAfterThreeFixAttempts() = runBlocking<Unit> {
        val breakIt = mapOf("command" to "create", "path" to contentPath, "file_text" to "@Composable\nfun HomePreview() { Unknown() }")
        val turns = (1..4).flatMap { n -> listOf(toolTurn("e$n", AgentTools.EDITOR, breakIt), toolTurn("v$n", AgentTools.VALIDATE, emptyMap())) }
        val events = agent(*turns.toTypedArray()).run(AgentTestEnvironment.request(id, "break it")).toList()

        assertEquals(listOf(1, 2, 3), events.filterIsInstance<AgentEvent.FixAttempt>().map { it.attempt })
        val failed = assertIs<AgentEvent.Failed>(events.last())
        assertIs<FailureReason.ValidationFailed>(failed.reason)
    }

    @Test
    fun finishIsRefusedWhileValidationFails() = runBlocking<Unit> {
        val breakIt = mapOf("command" to "create", "path" to contentPath, "file_text" to "@Composable\nfun HomePreview() { Unknown() }")
        val events = agent(
            toolTurn("e1", AgentTools.EDITOR, breakIt),
            toolTurn("f1", AgentTools.FINISH, mapOf("summary" to "Done", "commit_message" to "Break")),
            message(listOf(mapOf("type" to "text", "text" to "I give up.")), "end_turn"),
            message(listOf(mapOf("type" to "text", "text" to "Still giving up.")), "end_turn"),
        ).run(AgentTestEnvironment.request(id, "break it")).toList()

        assertTrue(events.none { it is AgentEvent.Completed }, events.toString())
        assertEquals(listOf(1), events.filterIsInstance<AgentEvent.FixAttempt>().map { it.attempt })
        assertIs<FailureReason.AgentFailed>(assertIs<AgentEvent.Failed>(events.last()).reason)
    }

    @Test
    fun missingApiKeyFailsWithoutCallingTheModel() = runBlocking<Unit> {
        secrets.remove(Secret.AnthropicApiKey)
        val events = agent().run(AgentTestEnvironment.request(id, "anything")).toList()
        assertEquals(FailureReason.ApiKeyNeeded(rejected = false), assertIs<AgentEvent.Failed>(events.single()).reason)
        assertTrue(sent.isEmpty())
    }

    private fun toolResultIds(params: MessageCreateParams): List<String> {
        val json = jsonMapper().writeValueAsString(params.messages())
        return Regex("\"tool_use_id\"\\s*:\\s*\"([^\"]+)\"").findAll(json).map { it.groupValues[1] }.toList()
    }
}
