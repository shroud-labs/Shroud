package com.shroudlabs.shroud.engine.agent

import com.shroudlabs.shroud.engine.git.SecretRedactor
import java.io.File

/**
 * Finds the project's design system: theme setup, color schemes and tokens, typography, shapes and
 * shared components. Small files go in whole (without imports); large ones as an outline of their
 * non-private declarations, so the agent knows what exists and can open the file for details.
 */
internal class DesignSystemScanner(private val redactor: SecretRedactor) {

    data class Result(val files: List<GuideText>, val more: List<String>)

    fun scan(root: File, paths: List<String>): Result {
        val candidates = paths.asSequence()
            .filter { it.endsWith(".kt") && isMainSource(it) }
            .take(MAX_SCANNED)
            .mapNotNull { path ->
                val file = File(root, path)
                if (!file.isFile || file.length() > MAX_READ_BYTES) return@mapNotNull null
                val text = file.readText()
                val isTheme = THEME_MARKERS.containsMatchIn(text)
                if (isTheme || inDesignPackage(path)) Candidate(path, text, isTheme) else null
            }
            .sortedWith(compareByDescending<Candidate> { it.isTheme }.thenBy { it.path })
            .toList()

        var budget = BUDGET
        val files = mutableListOf<GuideText>()
        val more = mutableListOf<String>()
        for (candidate in candidates) {
            val rendered = render(candidate)
            if (rendered.text.length <= budget) {
                files += rendered
                budget -= rendered.text.length
            } else {
                more += candidate.path
            }
        }
        return Result(files, more.take(MAX_MORE))
    }

    private fun render(candidate: Candidate): GuideText {
        val body = redactor.redact(withoutImports(candidate.text))
        return if (body.length <= FULL_FILE_CHARS) {
            GuideText(candidate.path, body, GuideText.Form.Full)
        } else {
            GuideText(candidate.path, outline(body), GuideText.Form.Outline)
        }
    }

    private class Candidate(val path: String, val text: String, val isTheme: Boolean)

    companion object {
        const val BUDGET = 20_000
        const val FULL_FILE_CHARS = 4_000
        private const val MAX_SCANNED = 3_000
        private const val MAX_READ_BYTES = 64 * 1024
        private const val MAX_MORE = 50
        private const val MAX_SIGNATURE_LINES = 8

        private val DESIGN_DIRS = setOf(
            "designsystem", "design", "theme", "themes", "ds", "uikit", "components", "component", "styles", "style",
        )

        // A Material theme, a color scheme, typography, shapes, or top-level color tokens.
        private val THEME_MARKERS = Regex(
            """MaterialTheme\(|\b(light|dark)ColorScheme\(|\bdynamic\w*ColorScheme\(|\bTypography\(|\bShapes\(|^val \w+ = Color\(""",
            RegexOption.MULTILINE,
        )

        private val DECLARATION = Regex(
            """^ {0,4}(@\w+\s+)*((public|internal|inline|data|sealed|enum|abstract|open|value|annotation|override|const|operator|fun interface)\s+)*(fun|val|var|object|class|interface|typealias)\b""",
        )

        /** `src/<sourceSet>/...` where the source set isn't a test one. */
        fun isMainSource(path: String): Boolean {
            val segments = path.split('/')
            val src = segments.indexOf("src")
            if (src < 0 || src + 1 >= segments.size) return false
            return !segments[src + 1].contains("test", ignoreCase = true)
        }

        fun inDesignPackage(path: String): Boolean =
            path.split('/').dropLast(1).any { segment ->
                val lower = segment.lowercase()
                lower in DESIGN_DIRS || "designsystem" in lower
            }

        fun withoutImports(text: String): String = text.lines()
            .filterNot { it.startsWith("import ") }
            .joinToString("\n")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()

        /** The package line plus every non-private declaration's signature, one per line. */
        fun outline(text: String): String {
            val lines = text.lines()
            val out = mutableListOf<String>()
            lines.firstOrNull { it.startsWith("package ") }?.let { out += it }
            var i = 0
            while (i < lines.size) {
                val line = lines[i]
                if (DECLARATION.containsMatchIn(line) && "private " !in line && "protected " !in line) {
                    val signature = StringBuilder(line.trim())
                    var depth = line.count { it == '(' } - line.count { it == ')' }
                    var extra = 0
                    while (depth > 0 && i + 1 < lines.size && extra < MAX_SIGNATURE_LINES) {
                        i++
                        extra++
                        signature.append(' ').append(lines[i].trim())
                        depth += lines[i].count { it == '(' } - lines[i].count { it == ')' }
                    }
                    val previous = lines.getOrNull(i - extra - 1)?.trim()
                    val prefix = if (previous == "@Composable" && !signature.startsWith("@")) "@Composable " else ""
                    out += (prefix + signature.toString().removeSuffix("{").trim()).replace(Regex("\\s+"), " ")
                }
                i++
            }
            return out.joinToString("\n")
        }    }
}
