package com.shroudlabs.shroud.engine.agent

import com.shroudlabs.shroud.engine.git.SecretRedactor
import com.shroudlabs.shroud.engine.libraries.Coordinate
import com.shroudlabs.shroud.engine.libraries.PlatformLibrary
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProjectGuideTest {
    private val root = Files.createTempDirectory("guide").toFile()
    private val reader = ProjectGuideReader(SecretRedactor.bundled())

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    private fun write(path: String, text: String) = File(root, path).apply { parentFile.mkdirs() }.writeText(text)

    private fun read(): ProjectGuide = reader.read(root, root.walkTopDown().filter { it.isFile }.map { it.relativeTo(root).invariantSeparatorsPath }.sorted().toList())

    @Test
    fun readsRootRulesFirstThenModuleRulesAndSkills() {
        write("composeApp/CLAUDE.md", "Module rule")
        write("CLAUDE.md", "Root rule")
        write("AGENTS.md", "Root rule")
        write(".claude/skills/screens/SKILL.md", "---\nname: screens\ndescription: How screens work\n---\n\nUse MVI.")
        write(".claude/skills/screens/reference.md", "not a skill file")

        val guide = read()

        assertEquals(listOf("CLAUDE.md", "composeApp/CLAUDE.md"), guide.rules.map { it.path }, "identical AGENTS.md is skipped")
        assertEquals(listOf(".claude/skills/screens/SKILL.md"), guide.skills.map { it.path })
        assertEquals(GuideText.Form.Full, guide.skills.single().form)
        assertNull(guide.defaultPatterns)
    }

    @Test
    fun injectsTheDefaultPatternsOnlyWithoutProjectRules() {
        write("composeApp/src/commonMain/kotlin/App.kt", "fun App() {}")
        val patterns = assertNotNull(read().defaultPatterns)
        assertTrue("FooContract" in patterns && "stateIn" in patterns)
        assertFalse(patterns.startsWith("---"), "frontmatter is stripped")
    }

    @Test
    fun hidesSecretLinesAndNeverReadsSecretFiles() {
        val key = "sk-" + "ant-" + "k".repeat(30)
        write("CLAUDE.md", "Rules\nkey: $key\nEnd")
        write("composeApp/src/commonMain/kotlin/theme/Keys.kt", "val apiKey = \"$key\"\nval Primary = Color(0xFF112233)")
        write("local.properties", "sdk.dir=/x")

        val guide = read()
        val everything = (guide.rules + guide.designSystem).joinToString { it.text }

        assertFalse(key in everything)
        assertTrue(SecretRedactor.HIDDEN_LINE in guide.rules.single().text)
    }

    @Test
    fun longRulesAreCutAndSkillsOverBudgetBecomeSummaries() {
        write("CLAUDE.md", "rule line\n".repeat(ProjectGuideReader.MAX_RULE_FILE / 5))
        repeat(4) { write(".claude/skills/s$it/SKILL.md", "---\ndescription: >\n  Skill number $it\n  in two lines\n---\n" + "x\n".repeat(7_000)) }

        val guide = read()

        assertEquals(GuideText.Form.Truncated, guide.rules.single().form)
        assertTrue(guide.rules.single().text.length <= ProjectGuideReader.MAX_RULE_FILE)
        val summaries = guide.skills.filter { it.form == GuideText.Form.Summary }
        assertTrue(summaries.isNotEmpty())
        assertEquals("Skill number 3 in two lines", summaries.last().text)
        assertTrue(guide.rules.sumOf { it.text.length } + guide.skills.filter { it.form == GuideText.Form.Full }.sumOf { it.text.length } <= ProjectGuideReader.RULES_BUDGET)
    }

    @Test
    fun findsThemesTokensAndComponentsButNotScreensOrTests() {
        val base = "composeApp/src/commonMain/kotlin/com/acme"
        write("$base/designsystem/AcmeTheme.kt", "package com.acme.designsystem\n\nimport androidx.compose.material3.MaterialTheme\n\n@Composable\nfun AcmeTheme(content: @Composable () -> Unit) {\n    MaterialTheme(colorScheme = lightColorScheme(primary = AcmeBlue), content = content)\n}")
        write("$base/designsystem/AcmeButton.kt", "package com.acme.designsystem\n\n@Composable\nfun AcmeButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {}")
        write("$base/ui/Color.kt", "package com.acme.ui\n\nval AcmeBlue = Color(0xFF0055FF)")
        write("$base/home/HomeContent.kt", "package com.acme.home\n\nfun HomeContent() { Text(\"Hi\") }")
        write("composeApp/src/commonTest/kotlin/theme/ThemeTest.kt", "val x = lightColorScheme()")

        val guide = read()

        assertEquals(
            listOf("$base/designsystem/AcmeTheme.kt", "$base/ui/Color.kt", "$base/designsystem/AcmeButton.kt"),
            guide.designSystem.map { it.path },
            "themes and tokens first, then components",
        )
        assertFalse(guide.designSystem.any { "import " in it.text })
    }

    @Test
    fun largeDesignFilesBecomeOutlinesOfPublicDeclarations() {
        val body = buildString {
            appendLine("package com.acme.designsystem")
            appendLine("@Composable")
            appendLine("fun AcmeCard(")
            appendLine("    title: String,")
            appendLine("    modifier: Modifier = Modifier,")
            appendLine(") {")
            repeat(300) { appendLine("    // filler line $it") }
            appendLine("}")
            appendLine("private fun helper() {}")
            appendLine("object AcmeSpacing {")
            appendLine("    val small = 8.dp")
            appendLine("}")
        }

        val outline = DesignSystemScanner.outline(body)

        assertEquals(
            "package com.acme.designsystem\n@Composable fun AcmeCard( title: String, modifier: Modifier = Modifier, )\nobject AcmeSpacing\nval small = 8.dp",
            outline,
        )
    }

    @Test
    fun rendersEveryPartIntoTheProjectBlock() {
        val guide = ProjectGuide(
            rules = listOf(GuideText("CLAUDE.md", "Root rule", GuideText.Form.Full)),
            skills = listOf(GuideText(".claude/skills/a/SKILL.md", "Does A", GuideText.Form.Summary)),
            defaultPatterns = null,
            designSystem = listOf(GuideText("ds/Theme.kt", "fun Theme()", GuideText.Form.Outline)),
            moreDesignFiles = listOf("ds/Big.kt"),
        )

        val platform = listOf(
            PlatformLibrary("kotlinx.datetime", Coordinate("org.jetbrains.kotlinx", "kotlinx-datetime"), "0.8.0"),
            PlatformLibrary("koin.core", Coordinate("io.insert-koin", "koin-core"), "4.2.2"),
        )

        val block = AgentPrompt.projectContext(guide, platform, shroudYaml = null, files = listOf("CLAUDE.md"), truncated = false)

        assertTrue("<file path=\"CLAUDE.md\">\nRoot rule\n</file>" in block)
        assertTrue("<skill path=\".claude/skills/a/SKILL.md\" note=\"description only" in block)
        assertTrue("<file path=\"ds/Theme.kt\" note=\"outline" in block)
        assertTrue("ds/Big.kt" in block)
        assertFalse("default_app_patterns" in block)
        assertTrue(block.indexOf("<project_rules>") < block.indexOf("<design_system>"))
        assertTrue("- libs.koin.core: io.insert-koin:koin-core:4.2.2\n- libs.kotlinx.datetime: org.jetbrains.kotlinx:kotlinx-datetime:0.8.0" in block)
        assertTrue("todayIn" in block, "the note of a listed library")
        assertFalse("DataStore" in block, "no note for a library the platform lacks")
        assertTrue(block.indexOf("<design_system>") < block.indexOf("<platform_libraries>"))
    }
}
