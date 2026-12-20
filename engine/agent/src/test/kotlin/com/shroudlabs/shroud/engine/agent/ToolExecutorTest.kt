package com.shroudlabs.shroud.engine.agent

import com.anthropic.core.JsonValue
import com.shroudlabs.shroud.core.domain.ChangeRequest
import com.shroudlabs.shroud.core.domain.ChangeRequestId
import com.shroudlabs.shroud.core.domain.CodeValidator
import com.shroudlabs.shroud.core.domain.Diagnostic
import com.shroudlabs.shroud.core.domain.InputMode
import com.shroudlabs.shroud.core.domain.NodeId
import com.shroudlabs.shroud.core.domain.NodeSelection
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.Severity
import com.shroudlabs.shroud.engine.workspace.FileIndex
import com.shroudlabs.shroud.engine.workspace.IndexedFile
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest

class ToolExecutorTest {
    private val root = Files.createTempDirectory("tools").toFile()
    private val content = "composeApp/src/commonMain/kotlin/home/HomeContent.kt"
    private var diagnostics = emptyList<Diagnostic>()

    private val validator = CodeValidator { diagnostics }

    init {
        File(root, content).apply { parentFile.mkdirs() }.writeText(
            "fun HomeContent() {\n    Column {\n        Text(title, modifier = Modifier.shroudId(\"home/title\"))\n    }\n}",
        )
        File(root, "api/shop.yaml").apply { parentFile.mkdirs() }.writeText("openapi: 3.1.0")
    }

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    private fun executor(selection: NodeSelection? = null): ToolExecutor {
        val request = ChangeRequest(
            ChangeRequestId("r1"), ProjectId("p1"), "add a button", InputMode.Typed, selection, Instant.fromEpochSeconds(0),
        )
        val index = FileIndex(listOf("api/shop.yaml", content, "shroud.yaml").map { IndexedFile(it, 1) }, truncated = false)
        return ToolExecutor(request, ProjectFiles(root), { index }, listOf("api/*.yaml"), validator)
    }

    private fun input(vararg pairs: Pair<String, Any>) = JsonValue.from(mapOf(*pairs))

    private suspend fun ToolExecutor.output(name: String, vararg pairs: Pair<String, Any>) =
        execute(name, input(*pairs)) as ToolExecutor.Outcome.Output

    @Test
    fun editorCommandsRunAgainstTheCheckout() = runTest {
        val tools = executor()
        val viewed = tools.output(AgentTools.EDITOR, "command" to "view", "path" to content)
        assertTrue(viewed.text.startsWith("1\tfun HomeContent()"))
        val edited = tools.output(
            AgentTools.EDITOR,
            "command" to "str_replace", "path" to content,
            "old_str" to "    }\n}", "new_str" to "        Button(onClick = {}) { Text(\"Tap\") }\n    }\n}",
        )
        assertEquals(false, edited.isError)
        assertTrue("Button(onClick" in File(root, content).readText())
    }

    @Test
    fun invalidInputBecomesAnErrorResult() = runTest {
        val tools = executor()
        assertTrue(tools.output(AgentTools.EDITOR, "command" to "view").isError)
        assertTrue(tools.output(AgentTools.EDITOR, "command" to "view", "path" to 5).isError)
        assertTrue(tools.output(AgentTools.EDITOR, "command" to "delete", "path" to content).isError)
        assertTrue(tools.output("rm_rf").isError)
        assertTrue((tools.execute(AgentTools.FINISH, JsonValue.from(listOf(1))) as ToolExecutor.Outcome.Output).isError)
    }

    @Test
    fun selectedNodeFindsTheShroudIdInPreviewedFiles() = runTest {
        assertEquals("Nothing is selected in the preview.", executor().output(AgentTools.SELECTED_NODE).text)
        val found = executor(NodeSelection(NodeId("home/title"), null)).output(AgentTools.SELECTED_NODE).text
        assertTrue(found.startsWith("Shroud ID \"home/title\" in $content:"), found)
        assertTrue("3\t        Text(title" in found)
    }

    @Test
    fun apiSpecListsAndReadsOnlyDeclaredSpecs() = runTest {
        val tools = executor()
        assertEquals("api/shop.yaml", tools.output(AgentTools.API_SPEC, "path" to "").text)
        assertEquals("openapi: 3.1.0", tools.output(AgentTools.API_SPEC, "path" to "api/shop.yaml").text)
        assertTrue(tools.output(AgentTools.API_SPEC, "path" to "shroud.yaml").isError)
    }

    @Test
    fun validateAndFinishReturnTypedOutcomes() = runTest {
        diagnostics = listOf(Diagnostic(Severity.Error, "Unknown name 'Foo'", null))
        assertEquals(ToolExecutor.Outcome.Validated(diagnostics), executor().execute(AgentTools.VALIDATE, input()))
        val finish = executor().execute(
            AgentTools.FINISH,
            input("summary" to "There is a new button under the title.", "commit_message" to "Add a button under the title.\nmore"),
        )
        assertEquals(ToolExecutor.Outcome.Finish("There is a new button under the title.", "Add a button under the title"), finish)
        assertIs<ToolExecutor.Outcome.Output>(executor().execute(AgentTools.FINISH, input("summary" to " ", "commit_message" to "x")))
    }

    @Test
    fun finishIsRefusedWhileConflictMarkersRemain() = runTest {
        val merged = "fun HomeContent() {\n<<<<<<< HEAD\n    val color = Pink\n=======\n    val color = Blue\n>>>>>>> origin/main\n}"
        File(root, content).writeText(merged)
        val finishInput = input("summary" to "Both changes are in.", "commit_message" to "Combine")

        val refused = executor().output(AgentTools.FINISH, *arrayOf("summary" to "Both changes are in.", "commit_message" to "Combine"))
        assertTrue(refused.isError)
        assertTrue(content in refused.text, refused.text)

        File(root, content).writeText("fun HomeContent() {\n    val color = Pink\n}")
        assertIs<ToolExecutor.Outcome.Finish>(executor().execute(AgentTools.FINISH, finishInput))
    }

    @Test
    fun onlyACompleteMarkerSequenceCountsAsAConflict() {
        assertTrue(ToolExecutor.hasConflictMarkers("<<<<<<< ours\na\n=======\nb\n>>>>>>> theirs"))
        assertEquals(false, ToolExecutor.hasConflictMarkers("<<<<<<< not a conflict\n>>>>>>> without a separator"))
        assertEquals(false, ToolExecutor.hasConflictMarkers("=======\n<<<<<<< x\n>>>>>>> y"))
    }
}
