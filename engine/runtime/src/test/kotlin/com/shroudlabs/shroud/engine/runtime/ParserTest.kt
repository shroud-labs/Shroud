package com.shroudlabs.shroud.engine.runtime

import com.shroudlabs.shroud.engine.runtime.ast.Binary
import com.shroudlabs.shroud.engine.runtime.ast.ExprStmt
import com.shroudlabs.shroud.engine.runtime.ast.PropDecl
import com.shroudlabs.shroud.engine.runtime.parse.Parser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ParserTest {
    @Test
    fun parsesTheTemplateHomeContent() {
        val result = Parser.parse("HomeContent.kt", TEMPLATE_HOME_CONTENT)
        assertEquals(emptyList(), result.errors.map { it.message })
        val functions = result.file.functions
        assertEquals(listOf("HomeContent", "HomePreview"), functions.map { it.name })
        assertTrue(functions.all { it.isComposable })
        assertEquals(listOf("title"), functions[0].params.map { it.name })
    }

    @Test
    fun recoversAtTheNextTopLevelDeclaration() {
        val source = """
            fun broken() {
                val x = = 1
            }

            @Composable
            fun Good() {
                Text("ok")
            }
        """.trimIndent()
        val result = Parser.parse("T.kt", source)
        assertEquals(1, result.errors.size)
        assertEquals(2, result.errors[0].span.startLine)
        assertEquals(listOf("Good"), result.file.functions.map { it.name })
    }

    @Test
    fun rejectsNullWithAClearMessage() {
        val result = Parser.parse("T.kt", "fun f() {\n    val x = null\n}")
        assertTrue(result.errors.single().message!!.contains("null"))
    }

    @Test
    fun followsKotlinPrecedence() {
        val body = Parser.parse("T.kt", "fun f() {\n    val a = 1 + 2 * 3\n    val r = 0 until 3\n}").file.functions[0].body
        val sum = (body[0] as PropDecl).init as Binary
        assertEquals("+", sum.op)
        assertEquals("*", (sum.right as Binary).op)
        assertEquals("until", ((body[1] as PropDecl).init as Binary).op)
    }

    @Test
    fun spansAreOneBasedWithInclusiveEnd() {
        val stmt = Parser.parse("T.kt", "fun f() {\n    g(1)\n}").file.functions[0].body[0] as ExprStmt
        val range = stmt.span.toSourceRange()
        assertEquals(2, range.startLine)
        assertEquals(5, range.startColumn)
        assertEquals(8, range.endColumn)
    }
}
