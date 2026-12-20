package com.shroudlabs.shroud.engine.agent

import com.shroudlabs.shroud.core.domain.ChangeRequest
import com.shroudlabs.shroud.core.domain.Diagnostic
import com.shroudlabs.shroud.core.domain.FailureReason

/**
 * Prompt text. Order matters for caching: [ROLE] never changes, [projectContext] changes only when
 * the project's rules or file list change, and [request] is new on every run.
 */
internal object AgentPrompt {
    val ROLE = """
        You are the coding agent inside Shroud, an Android app that lets people who are not developers change
        their own Compose Multiplatform app by speaking or typing. The person describes a change; you make it in
        the project's files. Shroud then shows it in a live preview, and if the person accepts it, commits it and
        opens a pull request whose CI must pass.

        How to work:
        - Follow the project's CLAUDE.md below. Its architecture rules are binding.
        - The person can't read code and won't answer technical questions, so make reasonable product decisions
          yourself (wording, placement, spacing) and keep them consistent with what is already on screen.
        - Make the smallest change that does what was asked. Don't refactor, rename Shroud IDs, change versions,
          add dependencies or touch files unrelated to the request.
        - "This", "here" and "that" refer to the element the person selected in the preview; look it up with
          get_selected_node.
        - Look at a file before editing it, and copy old_str exactly from what you saw.
        - After editing, call validate and fix every error. Then call finish with a summary written for the
          person: what they will see, in plain everyday words.
        - If the request can't be done inside these rules (for example it needs a new library or a secret),
          change nothing and call finish with a summary that explains this simply.
        - Never write secrets, keys or tokens into any file. The repository is public.
    """.trimIndent()

    fun projectContext(claudeMd: String?, shroudYaml: String?, files: List<String>, truncated: Boolean): String = buildString {
        appendLine("<project_rules file=\"CLAUDE.md\">")
        appendLine(claudeMd?.trim() ?: "(missing)")
        appendLine("</project_rules>")
        appendLine("<shroud_yaml>")
        appendLine(shroudYaml?.trim() ?: "(none: Shroud runs the composable passed to setContent in MainActivity)")
        appendLine("</shroud_yaml>")
        appendLine("<files>")
        files.forEach { appendLine(it) }
        if (truncated) appendLine("(list truncated; use list_files with a prefix)")
        append("</files>")
    }

    fun request(request: ChangeRequest, previousFailure: FailureReason?): String = buildString {
        appendLine("<request>")
        appendLine(request.instruction.trim())
        appendLine("</request>")
        val selection = request.selection
        if (selection != null) {
            appendLine("The person has selected the element with Shroud ID \"${selection.nodeId.value}\" in the preview.")
        }
        if (previousFailure != null) {
            appendLine("<previous_failure>")
            appendLine(describe(previousFailure))
            appendLine("</previous_failure>")
            append("The last attempt at this app failed as shown above. Fix the cause as part of this request.")
        }
    }.trimEnd()

    fun diagnostics(list: List<Diagnostic>): String =
        if (list.isEmpty()) {
            "No problems found."
        } else {
            list.joinToString("\n") { d ->
                val at = d.range?.let { "${it.path}:${it.startLine}:${it.startColumn}: " }.orEmpty()
                "$at${d.severity.name.lowercase()}: ${d.message}"
            }
        }

    private fun describe(reason: FailureReason): String = when (reason) {
        is FailureReason.ValidationFailed -> "Validation errors:\n" + diagnostics(reason.diagnostics)
        is FailureReason.PreviewCrashed -> "The preview crashed: ${reason.detail.take(MAX_DETAIL)}"
        is FailureReason.PreviewHung -> "The preview stopped responding: ${reason.detail.take(MAX_DETAIL)}"
        is FailureReason.BuildFailed -> "CI failed on commit ${reason.run.commit.value}. End of the log:\n${reason.log.orEmpty().takeLast(MAX_DETAIL)}"
        is FailureReason.AgentFailed -> "The previous agent run failed: ${reason.detail.take(MAX_DETAIL)}"
        is FailureReason.SecretsDetected -> "A secret was found in: ${reason.paths.joinToString()}. Remove it."
        is FailureReason.GitFailed -> "Saving the change failed: ${reason.detail.take(MAX_DETAIL)}"
        is FailureReason.Unexpected -> reason.detail.take(MAX_DETAIL)
        is FailureReason.ApiKeyNeeded -> "The previous run could not reach the model."
    }

    private const val MAX_DETAIL = 8_000
}
