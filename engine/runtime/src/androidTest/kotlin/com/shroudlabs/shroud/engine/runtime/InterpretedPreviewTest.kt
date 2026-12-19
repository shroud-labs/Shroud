package com.shroudlabs.shroud.engine.runtime

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shroudlabs.shroud.core.domain.NodeId
import com.shroudlabs.shroud.engine.runtime.render.ERROR_NODE_TAG
import com.shroudlabs.shroud.engine.runtime.render.InterpretedPreviewContent
import com.shroudlabs.shroud.engine.runtime.render.RuntimeHost
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Each crash fixture must end as a placeholder while its siblings and this process keep running. */
@RunWith(AndroidJUnit4::class)
class InterpretedPreviewTest {
    @get:Rule
    val rule = createComposeRule()

    private var host: RuntimeHost? = null

    @After
    fun tearDown() {
        host?.dispose()
    }

    private fun show(source: String, entry: String = "Preview"): RuntimeHost {
        val program = Program.compile(listOf(SourceFile("Test.kt", source)), entry)
        val h = RuntimeHost(program).also { host = it }
        rule.setContent { InterpretedPreviewContent(h, darkTheme = false) }
        rule.waitForIdle()
        return h
    }

    private fun waitForErrorNode(text: String) {
        rule.waitUntil(5_000) { rule.onAllNodesWithTag(ERROR_NODE_TAG).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(text, substring = true).assertExists()
    }

    @Test
    fun rendersTheTemplateAndTracksNodeIds() {
        val h = show(TEMPLATE_HOME_CONTENT_ANDROID, entry = "HomePreview")
        rule.onNodeWithText("Hello, World!").assertExists()
        rule.onAllNodesWithTag(ERROR_NODE_TAG).assertCountEquals(0)
        val bounds = assertNotNull(h.tracker.boundsOf(NodeId("home/title")))
        assertEquals(NodeId("home/title"), h.tracker.hitTest(bounds.center)?.nodeId)
    }

    @Test
    fun throwInCompositionBecomesAPlaceholder() {
        show(
            """
            @Composable
            fun Preview() {
                Column {
                    Text("before")
                    error("Boom in composition")
                    Text("after")
                }
            }
            """.trimIndent(),
        )
        waitForErrorNode("Boom in composition")
        rule.onNodeWithText("before").assertExists()
        rule.onNodeWithText("after").assertExists()
    }

    @Test
    fun throwInOnClickReplacesTheButton() {
        val h = show(
            """
            @Composable
            fun Preview() {
                Column {
                    Text("sibling")
                    Button(onClick = { throw IllegalStateException("Boom on click") }) { Text("Tap") }
                }
            }
            """.trimIndent(),
        )
        rule.onNodeWithText("Tap").performClick()
        waitForErrorNode("Boom on click")
        rule.onNodeWithText("sibling").assertExists()
        assertTrue(h.failures.replayCache.any { "Boom on click" in it.message && !it.hung })
    }

    @Test
    fun throwInCoroutineBecomesAPlaceholder() {
        show(
            """
            @Composable
            fun Preview() {
                Column {
                    Text("sibling")
                    LaunchedEffect(Unit) {
                        delay(50)
                        error("Boom in effect")
                    }
                }
            }
            """.trimIndent(),
        )
        waitForErrorNode("Boom in effect")
        rule.onNodeWithText("sibling").assertExists()
    }

    @Test
    fun infiniteLoopInCompositionIsStopped() {
        val h = show(
            """
            @Composable
            fun Preview() {
                Column {
                    Text("sibling")
                    var i = 0
                    while (true) { i++ }
                }
            }
            """.trimIndent(),
        )
        waitForErrorNode("Took too long")
        rule.onNodeWithText("sibling").assertExists()
        assertTrue(h.failures.replayCache.any { it.hung })
    }

    @Test
    fun infiniteLoopInOnClickIsStopped() {
        show(
            """
            @Composable
            fun Preview() {
                Column {
                    Text("sibling")
                    Button(onClick = { while (true) { } }) { Text("Spin") }
                }
            }
            """.trimIndent(),
        )
        rule.onNodeWithText("Spin").performClick()
        waitForErrorNode("Took too long")
        rule.onNodeWithText("sibling").assertExists()
    }

    @Test
    fun stateUpdatesFromClicks() {
        show(
            """
            @Composable
            fun Preview() {
                var count by remember { mutableStateOf(0) }
                Column {
                    Button(onClick = { count++ }) { Text("Count: ${'$'}count") }
                    if (count > 1) { Text("More than one") }
                }
            }
            """.trimIndent(),
        )
        rule.onNodeWithText("Count: 0").performClick()
        rule.onNodeWithText("Count: 1").performClick()
        rule.onNodeWithText("Count: 2").assertExists()
        rule.onNodeWithText("More than one").assertExists()
        rule.onAllNodesWithTag(ERROR_NODE_TAG).assertCountEquals(0)
    }
}

private const val TEMPLATE_HOME_CONTENT_ANDROID = """
import androidx.compose.ui.unit.dp

@Composable
fun HomeContent(title: String) {
    Column(modifier = Modifier.fillMaxSize().padding(24.dp).shroudId("home/root")) {
        Text(title, modifier = Modifier.shroudId("home/title"))
    }
}

@Composable
fun HomePreview() {
    HomeContent(title = "Hello, World!")
}
"""
