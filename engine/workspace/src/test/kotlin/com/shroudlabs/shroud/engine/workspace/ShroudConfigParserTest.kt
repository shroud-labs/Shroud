package com.shroudlabs.shroud.engine.workspace

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ShroudConfigParserTest {
    @Test
    fun parsesTemplateConfig() {
        val config = assertIs<ConfigResult.Valid>(ShroudConfigParser.parse(TemplateFixture.SHROUD_YAML)).config
        assertEquals(1, config.version)
        assertEquals(0, config.subset)
        assertEquals("composeApp/src/commonMain/kotlin/com/shroudlabs/hello/home/HomeContent.kt", config.preview.file)
        assertEquals("HomePreview", config.preview.entry)
        assertEquals(listOf("api/*.yaml"), config.apiSpecs)
    }

    @Test
    fun acceptsQuotesAndTrailingComments() {
        val text = "version: 1 # format\nsubset: \"2\"\npreview:\n  file: 'a/BContent.kt'\n  entry: P # entry\n"
        val config = assertIs<ConfigResult.Valid>(ShroudConfigParser.parse(text)).config
        assertEquals(2, config.subset)
        assertEquals("a/BContent.kt", config.preview.file)
        assertEquals(emptyList(), config.apiSpecs)
    }

    @Test
    fun reportsLineOfSyntaxErrors() {
        val result = assertIs<ConfigResult.Invalid>(ShroudConfigParser.parse("version: 1\npreview:\n\tfile: x\n"))
        assertEquals(3, result.diagnostics.single().range?.startLine)
    }

    @Test
    fun rejectsUnsupportedShapes() {
        listOf(
            "version: 1\nsubset: 0\npreview: {file: a, entry: b}\n",
            "version: 1\nsubset: 0\npreview:\n  file: a\n  file: b\n",
            "version: 1\nsubset: 0\npreview: &x\n",
            "version: 1\n  subset: 0\n",
            "version: 'open\n",
        ).forEach { assertIs<ConfigResult.Invalid>(ShroudConfigParser.parse(it), it) }
    }

    @Test
    fun reportsEverySemanticProblem() {
        val text = "version: 2\nsubset: x\npreview:\n  entry: not-a-name\napi:\n  specs: one\n"
        val messages = assertIs<ConfigResult.Invalid>(ShroudConfigParser.parse(text)).diagnostics.map { it.message }
        listOf("`subset`", "`preview.file`", "`api.specs`", "`version` 2", "`preview.entry` must").forEach { needle ->
            assertTrue(messages.any { needle in it }, "$needle in $messages")
        }
    }
}
