package com.shroudlabs.shroud.feature.publish

/**
 * Turns a raw GitHub Actions job log into what the agent needs to fix a red check (R4): the error
 * lines first, then the end of the log. Timestamps, colour codes and the runner's checkout path are
 * removed, so file names read like the agent's own (`composeApp/src/...`).
 */
internal object CiLogExcerpt {
    fun of(job: String, failedSteps: List<String>, log: String, maxChars: Int): String {
        val lines = log.lineSequence().map(::clean).filter { it.isNotBlank() && !isNoise(it) }.toList()
        val errors = lines.filter(::isError).distinct().take(MAX_ERROR_LINES)
        val header = buildString {
            append("Job \"").append(job).append("\" failed")
            if (failedSteps.isNotEmpty()) append(" at step ").append(failedSteps.joinToString { "\"$it\"" })
            append('.')
        }
        val head = buildString {
            appendLine(header)
            if (errors.isNotEmpty()) {
                appendLine("Error lines:")
                errors.forEach { appendLine(it.take(MAX_LINE)) }
            }
            appendLine("End of the log:")
        }
        val budget = (maxChars - head.length).coerceAtLeast(0)
        val tail = StringBuilder()
        for (line in lines.asReversed()) {
            val piece = line.take(MAX_LINE)
            if (tail.length + piece.length + 1 > budget) break
            tail.insert(0, piece + "\n")
        }
        return (head + tail).trimEnd().take(maxChars)
    }

    internal fun clean(line: String): String = line
        .replace(TIMESTAMP, "")
        .replace(ANSI, "")
        .replace(RUNNER_PATH, "")
        .removePrefix("##[group]")
        .trimEnd()

    private fun isError(line: String): Boolean = ERROR_PATTERNS.any { it.containsMatchIn(line) }

    private fun isNoise(line: String): Boolean = line.startsWith("##[endgroup]")

    private const val MAX_ERROR_LINES = 40
    private const val MAX_LINE = 400
    private val TIMESTAMP = Regex("""^\uFEFF?\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(\.\d+)?Z ?""")
    private val ANSI = Regex("""\u001B\[[0-9;]*[A-Za-z]""")

    // Linux and macOS runners check the repo out at /<home>/runner/work/<repo>/<repo>/.
    private val RUNNER_PATH = Regex("""(file://)?/(home|Users)/runner/work/[^/\s]+/[^/\s]+/""")
    private val ERROR_PATTERNS = listOf(
        Regex("""^e: """), // kotlinc
        Regex("""(^|\s)error:""", RegexOption.IGNORE_CASE), // Xcode, Swift, lint, javac
        Regex("""^\* What went wrong:"""),
        Regex("""^FAILURE: """),
    )
}
