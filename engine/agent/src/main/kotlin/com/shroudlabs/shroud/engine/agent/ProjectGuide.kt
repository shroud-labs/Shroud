package com.shroudlabs.shroud.engine.agent

import com.shroudlabs.shroud.engine.git.SecretRedactor
import java.io.File

/**
 * What the agent must know about a project before it edits: the repo's own rules (`CLAUDE.md`,
 * `AGENTS.md`, `.claude/skills`), Shroud's default app patterns when the repo has none, and its
 * design system. Rendered into the cached project block, so it stays within fixed budgets and its
 * order is deterministic.
 */
internal data class ProjectGuide(
    val rules: List<GuideText>,
    val skills: List<GuideText>,
    val defaultPatterns: String?,
    val designSystem: List<GuideText>,
    /** Design system files that didn't fit the budget, by path only. */
    val moreDesignFiles: List<String>,
)

internal data class GuideText(val path: String, val text: String, val form: Form) {
    enum class Form { Full, Truncated, Summary, Outline }
}

internal class ProjectGuideReader(private val redactor: SecretRedactor) {

    /** [paths] are the checkout's indexed files, relative to [root]. */
    fun read(root: File, paths: List<String>): ProjectGuide {
        val readable = paths.filterNot { redactor.isForbidden(it) }
        var budget = RULES_BUDGET
        val rules = mutableListOf<GuideText>()
        val seen = mutableSetOf<String>()
        for (path in ruleFiles(readable)) {
            val text = readRedacted(root, path)?.trim()?.takeIf { it.isNotEmpty() && seen.add(it) } ?: continue
            if (budget < MIN_USEFUL) break
            rules += fit(path, text, minOf(MAX_RULE_FILE, budget)).also { budget -= it.text.length }
        }
        val skills = skillFiles(readable).mapNotNull { path ->
            val text = readRedacted(root, path)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            if (text.length <= minOf(MAX_RULE_FILE, budget)) {
                budget -= text.length
                GuideText(path, text, GuideText.Form.Full)
            } else {
                GuideText(path, skillDescription(text), GuideText.Form.Summary)
            }
        }
        val design = DesignSystemScanner(redactor).scan(root, readable)
        return ProjectGuide(
            rules = rules,
            skills = skills,
            defaultPatterns = if (rules.isEmpty() && skills.isEmpty()) defaultPatterns() else null,
            designSystem = design.files,
            moreDesignFiles = design.more,
        )
    }

    private fun readRedacted(root: File, path: String): String? {
        val file = File(root, path)
        if (!file.isFile || file.length() > MAX_READ_BYTES) return null
        return redactor.redact(file.readText())
    }

    private fun fit(path: String, text: String, limit: Int): GuideText =
        if (text.length <= limit) {
            GuideText(path, text, GuideText.Form.Full)
        } else {
            GuideText(path, text.take(limit).substringBeforeLast('\n'), GuideText.Form.Truncated)
        }

    companion object {
        const val RULES_BUDGET = 48_000
        const val MAX_RULE_FILE = 16_000
        private const val MIN_USEFUL = 500
        private const val SUMMARY_CHARS = 400
        private const val MAX_READ_BYTES = 256 * 1024
        private const val MAX_RULE_DEPTH = 4
        private val RULE_NAMES = setOf("CLAUDE.md", "AGENTS.md")
        private val SKILL = Regex("""^\.claude/skills/[^/]+/SKILL\.md$""")
        // Absolute: R8 repackages this class, which would break a path relative to its package.
        private const val DEFAULT_PATTERNS = "/com/shroudlabs/shroud/engine/agent/default-app-patterns.md"

        /** Root rules first, then module rules by path; CLAUDE.md before AGENTS.md in a folder. */
        fun ruleFiles(paths: List<String>): List<String> = paths
            .filter { it.substringAfterLast('/') in RULE_NAMES && it.count { c -> c == '/' } < MAX_RULE_DEPTH }
            .filterNot { it.startsWith(".claude/skills/") }
            .sortedWith(
                compareBy<String> { it.count { c -> c == '/' } }
                    .thenBy { it.substringBeforeLast('/', "") }
                    .thenBy { !it.endsWith("CLAUDE.md") },
            )

        fun skillFiles(paths: List<String>): List<String> = paths.filter { SKILL.matches(it) }.sorted()

        /** The frontmatter `description`, or the start of the skill when it has none. */
        fun skillDescription(text: String): String {
            val frontmatter = frontmatter(text)
            val lines = frontmatter?.lines().orEmpty()
            val start = lines.indexOfFirst { it.startsWith("description:") }
            val description = if (start < 0) {
                null
            } else {
                val inline = lines[start].removePrefix("description:").trim()
                val folded = lines.drop(start + 1).takeWhile { it.startsWith(" ") || it.isBlank() }.joinToString(" ") { it.trim() }
                (if (inline.isEmpty() || inline == ">" || inline == "|") folded else inline).trim().trim('"')
            }
            return description?.takeIf { it.isNotEmpty() } ?: stripFrontmatter(text).take(SUMMARY_CHARS)
        }

        fun stripFrontmatter(text: String): String =
            frontmatter(text)?.let { text.substringAfter("\n---", "").substringAfter('\n').trim() } ?: text.trim()

        private fun frontmatter(text: String): String? {
            if (!text.startsWith("---")) return null
            val end = text.indexOf("\n---", startIndex = 3)
            return if (end < 0) null else text.substring(3, end)
        }

        fun defaultPatterns(): String = ProjectGuideReader::class.java.getResourceAsStream(DEFAULT_PATTERNS)
            ?.bufferedReader()?.use { stripFrontmatter(it.readText()) }
            ?: error("default-app-patterns.md is missing from the agent's resources")
    }
}
