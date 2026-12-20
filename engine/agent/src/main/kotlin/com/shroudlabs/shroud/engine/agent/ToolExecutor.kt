package com.shroudlabs.shroud.engine.agent

import com.anthropic.core.JsonValue
import com.shroudlabs.shroud.core.domain.ChangeRequest
import com.shroudlabs.shroud.core.domain.Diagnostic
import com.shroudlabs.shroud.core.domain.CodeValidator
import com.shroudlabs.shroud.engine.workspace.FileIndex

/** Runs one tool call against the checkout. Knows nothing about the model or the loop. */
internal class ToolExecutor(
    private val request: ChangeRequest,
    private val files: ProjectFiles,
    private val index: suspend () -> FileIndex,
    private val apiSpecGlobs: List<String>,
    private val validator: CodeValidator,
) {
    sealed interface Outcome {
        data class Output(val text: String, val isError: Boolean = false) : Outcome

        data class Validated(val diagnostics: List<Diagnostic>) : Outcome

        data class Finish(val summary: String, val commitMessage: String) : Outcome
    }

    suspend fun execute(name: String, rawInput: JsonValue): Outcome = try {
        val input = ToolInput.parse(rawInput)
        when (name) {
            AgentTools.EDITOR -> edit(input)
            AgentTools.LIST_FILES -> listFiles(input.string("prefix"))
            AgentTools.SELECTED_NODE -> selectedNode()
            AgentTools.VALIDATE -> Outcome.Validated(validator.validate(request.projectId))
            AgentTools.API_SPEC -> apiSpec(input.string("path"))
            AgentTools.FINISH -> unresolvedConflicts() ?: finish(input)
            else -> Outcome.Output("Unknown tool $name", isError = true)
        }
    } catch (e: ToolInputException) {
        Outcome.Output("Invalid input for $name: ${e.message}. Call the tool again with valid JSON.", isError = true)
    }

    private fun edit(input: ToolInput): Outcome {
        val path = input.string("path")
        val result = when (val command = input.string("command")) {
            "view" -> files.view(path, input.intList("view_range"))
            "create" -> files.create(path, input.string("file_text"))
            "str_replace" -> files.replace(path, input.string("old_str"), input.optionalString("new_str").orEmpty())
            "insert" -> files.insert(path, input.int("insert_line"), input.optionalString("insert_text") ?: input.string("new_str"))
            else -> ProjectFiles.Result.Error("Unsupported command $command")
        }
        return when (result) {
            is ProjectFiles.Result.Ok -> Outcome.Output(result.output)
            is ProjectFiles.Result.Error -> Outcome.Output(result.message, isError = true)
        }
    }

    private suspend fun listFiles(prefix: String): Outcome {
        val normalized = prefix.trim().removePrefix("./")
        val listing = index().files.map { it.path }.filter { it.startsWith(normalized) }
        val shown = listing.take(MAX_LISTED)
        val more = if (listing.size > shown.size) "\n(${listing.size - shown.size} more; narrow the prefix)" else ""
        return Outcome.Output(shown.joinToString("\n").ifEmpty { "No files under \"$prefix\"" } + more)
    }

    private suspend fun selectedNode(): Outcome {
        val selection = request.selection ?: return Outcome.Output("Nothing is selected in the preview.")
        val id = selection.nodeId.value
        selection.range?.let { range ->
            val text = files.readText(range.path) ?: return@let
            return Outcome.Output("Shroud ID \"$id\" in ${range.path}:\n" + excerpt(text, range.startLine, range.endLine))
        }
        val marker = "shroudId(\"$id\")"
        for (file in index().kotlinSources) {
            val text = files.readText(file.path) ?: continue
            val line = text.lineSequence().indexOfFirst { marker in it }
            if (line >= 0) return Outcome.Output("Shroud ID \"$id\" in ${file.path}:\n" + excerpt(text, line + 1, line + 1))
        }
        return Outcome.Output("The selected element has Shroud ID \"$id\", but no Kotlin file contains $marker.")
    }

    private suspend fun apiSpec(path: String): Outcome {
        val specs = index().files.map { it.path }.filter { p -> apiSpecGlobs.any { glob(it).matches(p) } }
        if (path.isBlank()) return Outcome.Output(specs.joinToString("\n").ifEmpty { "This app has no API specs yet." })
        if (path.trim() !in specs) return Outcome.Output("$path is not one of the API specs: ${specs.joinToString()}", isError = true)
        val text = files.readText(path.trim()) ?: return Outcome.Output("$path can't be read", isError = true)
        return Outcome.Output(text)
    }

    private fun finish(input: ToolInput): Outcome {
        val summary = input.string("summary").trim()
        val subject = input.string("commit_message").lineSequence().first().trim().removeSuffix(".")
        if (summary.isEmpty() || subject.isEmpty()) throw ToolInputException("summary and commit_message must not be empty")
        return Outcome.Finish(summary, subject.take(MAX_SUBJECT))
    }

    /** Refuses to finish while a merge's conflict markers are still in a text file (R3). */
    private suspend fun unresolvedConflicts(): Outcome? {
        val left = index().files
            .filter { it.sizeBytes <= MAX_SCANNED_BYTES && it.path.substringAfterLast('.') in TEXT_EXTENSIONS }
            .filter { file -> files.readText(file.path)?.let(::hasConflictMarkers) == true }
            .map { it.path }
        if (left.isEmpty()) return null
        return Outcome.Output(
            "Conflict markers are still in: ${left.joinToString()}. Resolve every one, validate, then call finish again.",
            isError = true,
        )
    }

    private fun excerpt(text: String, start: Int, end: Int): String {
        val lines = text.split('\n')
        val from = (start - CONTEXT_LINES).coerceAtLeast(1)
        val to = (end + CONTEXT_LINES).coerceAtMost(lines.size)
        return (from..to).joinToString("\n") { "$it\t${lines[it - 1]}" }
    }

    private fun glob(pattern: String): Regex =
        Regex(pattern.split('*').joinToString("[^/]*") { Regex.escape(it) })

    internal companion object {
        /** `<<<<<<< `, then `=======`, then `>>>>>>> ` at line starts, in that order: one marker alone could be ordinary text. */
        fun hasConflictMarkers(text: String): Boolean {
            var expected = 0
            for (line in text.lineSequence()) {
                expected = when {
                    expected == 0 && line.startsWith("<<<<<<< ") -> 1
                    expected == 1 && line.trimEnd() == "=======" -> 2
                    expected == 2 && line.startsWith(">>>>>>> ") -> return true
                    else -> expected
                }
            }
            return false
        }

        val TEXT_EXTENSIONS = setOf(
            "kt", "kts", "java", "swift", "xml", "json", "yaml", "yml", "toml", "properties", "md", "txt", "pro", "gradle", "html", "css",
        )
        const val MAX_SCANNED_BYTES = 1_000_000L
        const val MAX_LISTED = 500
        const val MAX_SUBJECT = 72
        const val CONTEXT_LINES = 6
    }
}
