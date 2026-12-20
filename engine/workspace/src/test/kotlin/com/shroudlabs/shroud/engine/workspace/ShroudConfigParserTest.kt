package com.shroudlabs.shroud.engine.workspace

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShroudConfigParserTest {
    @Test
    fun parsesTemplateConfig() {
        val config = assertIs<ConfigResult.Valid>(ShroudConfigParser.parse(TemplateFixture.SHROUD_YAML)).config
        assertEquals(2, config.version)
        assertEquals(EntryRef("composeApp/src/commonMain/kotlin/com/shroudlabs/hello/App.kt", "App"), config.entry)
        assertEquals(listOf("api/*.yaml"), config.apiSpecs)
    }

    @Test
    fun entryIsOptionalAndMayBeAQualifiedName() {
        assertNull(assertIs<ConfigResult.Valid>(ShroudConfigParser.parse("version: 2\n")).config.entry)
        val config = assertIs<ConfigResult.Valid>(ShroudConfigParser.parse("version: 2 # format\nentry: 'com.example.App' # main\n")).config
        assertEquals(EntryRef(file = null, function = "com.example.App"), config.entry)
    }

    @Test
    fun readsVersionOneAndIgnoresTheInterpreterKeys() {
        val text = "version: 1\nsubset: 1\npreview:\n  file: a/BContent.kt\n  entry: HomePreview\napi:\n  specs:\n    - api/a.yaml\n"
        val config = assertIs<ConfigResult.Valid>(ShroudConfigParser.parse(text)).config
        assertEquals(1, config.version)
        assertNull(config.entry)
        assertEquals(listOf("api/a.yaml"), config.apiSpecs)
    }

    @Test
    fun reportsLineOfSyntaxErrors() {
        val result = assertIs<ConfigResult.Invalid>(ShroudConfigParser.parse("version: 2\nentry:\n\tfile: x\n"))
        assertEquals(3, result.diagnostics.single().range?.startLine)
    }

    @Test
    fun rejectsUnsupportedShapes() {
        listOf(
            "version: 2\nentry: {file: a, function: b}\n",
            "version: 2\nentry:\n  file: a\n  file: b\n",
            "version: 2\nentry: &x\n",
            "version: 2\n  entry: a\n",
            "version: 'open\n",
            "version: 2\nentry:\n  - a\n",
            "version: 2\nentry: not-a-name\n",
        ).forEach { assertIs<ConfigResult.Invalid>(ShroudConfigParser.parse(it), it) }
    }

    @Test
    fun reportsEverySemanticProblem() {
        val text = "version: 3\nentry:\n  function: not-a-name\napi:\n  specs: one\n"
        val messages = assertIs<ConfigResult.Invalid>(ShroudConfigParser.parse(text)).diagnostics.map { it.message }
        listOf("`version` 3", "`entry.file`", "`entry.function` must", "`api.specs`").forEach { needle ->
            assertTrue(messages.any { needle in it }, "$needle in $messages")
        }
        val missing = assertIs<ConfigResult.Invalid>(ShroudConfigParser.parse("entry: com.example.App\n")).diagnostics
        assertTrue(missing.single().message.contains("`version`"))
    }
}
