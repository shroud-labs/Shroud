package com.shroudlabs.shroud.engine.runtime

import com.shroudlabs.shroud.core.domain.NodeId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SubsetCheckerTest {
    private fun messages(source: String) = program(source).diagnostics.map { it.message }

    @Test
    fun templateIsInsideTheSubset() {
        val p = Program.compile(listOf(SourceFile("HomeContent.kt", TEMPLATE_HOME_CONTENT)), "HomePreview")
        assertEquals(emptyList(), p.diagnostics)
        assertTrue(p.canRender)
        assertEquals(setOf(NodeId("home/root"), NodeId("home/title")), p.nodeIds.keys)
        assertEquals(17, p.nodeIds.getValue(NodeId("home/title")).startLine)
    }

    @Test
    fun reportsUnknownComposablesModifiersAndArguments() {
        val m = messages(
            """
            @Composable
            fun Preview() {
                Chip("x")
                Text("a", modifier = Modifier.blur(2.dp), colour = Color.Red)
                Text(missing)
            }
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                "Shroud can't preview 'Chip' yet",
                "Modifier.blur isn't supported in the preview yet",
                "'Text' has no parameter 'colour'",
                "Unknown name 'missing'",
            ),
            m,
        )
    }

    @Test
    fun knowsLocalsLambdaParametersAndState() {
        val m = messages(
            """
            data class Item(val name: String)

            fun label(i: Item) = i.name.uppercase()

            @Composable
            fun Preview() {
                var count by remember { mutableStateOf(0) }
                val items = listOf(Item("a"), Item("b"))
                Column {
                    items.forEach { Text(label(it)) }
                    for (i in 0 until count) { Text("${'$'}i") }
                    Button(onClick = { count++ }) { Text("Add") }
                    LaunchedEffect(Unit) { delay(10) }
                    LazyColumn { items(items) { item -> Text(item.name, color = MaterialTheme.colorScheme.primary) } }
                }
            }
            """.trimIndent(),
        )
        assertEquals(emptyList(), m)
    }

    @Test
    fun entryMustBeAParameterlessComposable() {
        assertEquals(listOf("The preview entry 'Preview' wasn't found"), messages("@Composable\nfun Other() {}"))
        assertEquals(listOf("The preview entry 'Preview' must take no parameters"), messages("@Composable\nfun Preview(x: Int) {}"))
        assertFalse(program("fun Preview() {}").canRender)
    }

    @Test
    fun newerSubsetIsAnError() {
        val p = Program.compile(listOf(SourceFile("T.kt", "@Composable\nfun Preview() {}")), "Preview", subset = 99)
        assertTrue(p.hasErrors)
    }
}
