package com.shroudlabs.shroud.engine.agent

import com.shroudlabs.shroud.core.domain.ChangeRequest
import com.shroudlabs.shroud.core.domain.Diagnostic
import com.shroudlabs.shroud.core.domain.FailureReason
import com.shroudlabs.shroud.engine.libraries.PlatformLibrary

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

        Whose rules apply, in this order when they disagree:
        1. The project's own rules: project_rules (CLAUDE.md, AGENTS.md) and project_skills. They are binding.
           A skill given only as a summary applies when its description fits the request: view its file first.
        2. The patterns the existing code already follows, so new code looks like it belongs.
        3. Shroud's default app patterns (default_app_patterns, given only when the project has no rules).
        4. General Compose Multiplatform practice.

        Write the code an expert Android and Compose Multiplatform engineer would write:
        - Use the project's design system (design_system below). Take colors, typography and shapes from
          MaterialTheme or the project's own theme, and use its shared components (buttons, cards, text styles)
          instead of building new ones. Don't add hardcoded Color(0x...) values or font sizes when a theme token
          fits; when the person asks for a color the theme doesn't have, a literal color is fine.
        - Hoist state: UI composables take values and lambdas; state the app needs lives where the project keeps it.
        - Every composable you write takes `modifier: Modifier = Modifier` as its first optional parameter and
          applies it to its root. Pass immutable data and lambdas, never ViewModels or flows, to UI composables.
        - Accessibility: contentDescription for meaningful icons and images (null for decorative ones), touch
          targets of at least 48 dp, text sizes from the typography so they scale, readable contrast.
        - Shared code goes in commonMain unless the project says otherwise.

        How to work:
        - The person can't read code and won't answer technical questions, so make reasonable product decisions
          yourself (wording, placement, spacing) and keep them consistent with what is already on screen.
        - Make the smallest change that does what was asked. Don't refactor, rename Shroud IDs, change versions
          or touch files unrelated to the request.
        - The only libraries that run are the ones in platform_libraries. When the request needs one of them
          (dates, saving data on the device, networking...), add it: that is not a new library to this project's
          rules, it is already on the phone. Never add any other library.
        - "This", "here" and "that" refer to the element the person selected in the preview; look it up with
          get_selected_node.
        - Look at a file before editing it, and copy old_str exactly from what you saw.
        - After editing, call validate and fix every error. Then call finish with a summary written for the
          person: what they will see, in plain everyday words.
        - If the request can't be done inside these rules (for example it needs a library outside
          platform_libraries or a secret),
          change nothing and call finish with a summary that explains this simply.
        - Never write secrets, keys or tokens into any file. The repository is public.
    """.trimIndent()

    fun projectContext(
        guide: ProjectGuide,
        platform: List<PlatformLibrary>,
        shroudYaml: String?,
        files: List<String>,
        truncated: Boolean,
    ): String = buildString {
        appendLine("<project_rules>")
        if (guide.rules.isEmpty()) appendLine("(none: the project has no CLAUDE.md or AGENTS.md)")
        guide.rules.forEach { appendGuideText("file", it) }
        appendLine("</project_rules>")
        if (guide.skills.isNotEmpty()) {
            appendLine("<project_skills>")
            guide.skills.forEach { appendGuideText("skill", it) }
            appendLine("</project_skills>")
        }
        guide.defaultPatterns?.let {
            appendLine("<default_app_patterns>")
            appendLine(it.trim())
            appendLine("</default_app_patterns>")
        }
        appendLine("<design_system>")
        if (guide.designSystem.isEmpty()) appendLine("(no theme or shared components found: use MaterialTheme's colorScheme, typography and shapes)")
        guide.designSystem.forEach { appendGuideText("file", it) }
        if (guide.moreDesignFiles.isNotEmpty()) {
            appendLine("More design system files (open them when relevant):")
            guide.moreDesignFiles.forEach { appendLine(it) }
        }
        appendLine("</design_system>")
        appendPlatform(platform)
        appendLine("<shroud_yaml>")
        appendLine(shroudYaml?.trim() ?: "(none: Shroud runs the composable passed to setContent in MainActivity)")
        appendLine("</shroud_yaml>")
        appendLine("<files>")
        files.forEach { appendLine(it) }
        if (truncated) appendLine("(list truncated; use list_files with a prefix)")
        append("</files>")
    }

    private fun StringBuilder.appendPlatform(platform: List<PlatformLibrary>) {
        appendLine("<platform_libraries>")
        appendLine(
            "Shroud runs the app on the phone with exactly these libraries and versions. Use any of them: add it to the " +
                "dependencies of the source set that needs it (commonMain unless it is platform-specific), as " +
                "`implementation(libs.<accessor>)` when gradle/libs.versions.toml has the entry (its key is the accessor " +
                "with '-' for '.'); otherwise add that entry with exactly this version.",
        )
        val sorted = platform.sortedBy { it.alias }
        sorted.forEach { appendLine("- libs.${it.alias}: ${it.coordinate}:${it.version}") }
        val modules = sorted.map { it.coordinate.toString() }.toSet()
        PLATFORM_NOTES.filterKeys { it in modules }.values.forEach { appendLine(it) }
        appendLine("</platform_libraries>")
    }

    // How to use the platform libraries people ask for in plain words, where the usual API isn't obvious.
    private val PLATFORM_NOTES = linkedMapOf(
        "org.jetbrains.kotlinx:kotlinx-datetime" to
            "Dates and times: kotlinx-datetime with kotlin.time.Clock (inject a Clock where the project injects time). " +
            "Today's date: `clock.todayIn(TimeZone.currentSystemDefault())` (kotlinx.datetime.todayIn).",
        "androidx.datastore:datastore-preferences-core" to
            "Saving small values on the device (a count, a setting, a flag) so they survive closing the app: DataStore " +
            "Preferences (datastore-preferences-core in commonMain). Create one DataStore per file for the whole app " +
            "(a Koin single, never one per screen) with `PreferenceDataStoreFactory.createWithPath(produceFile = { path.toPath() })` " +
            "(okio.Path.Companion.toPath). Only the file path is platform code, an expect/actual: on Android " +
            "`context.filesDir.resolve(\"<name>.preferences_pb\").absolutePath` with a Context from `LocalContext.current` " +
            "or the app's Koin Android context; on iOS the documents directory from NSFileManager. Read with " +
            "`data.map { it[key] }`, write with `edit { it[key] = value }` in a coroutine. In Shroud's preview the file " +
            "lives in the project's own storage.",
    )

    private fun StringBuilder.appendGuideText(tag: String, text: GuideText) {
        val note = when (text.form) {
            GuideText.Form.Full -> ""
            GuideText.Form.Truncated -> " note=\"cut short: view the file for the rest\""
            GuideText.Form.Summary -> " note=\"description only: view the file when it applies\""
            GuideText.Form.Outline -> " note=\"outline of its declarations: view the file for details\""
        }
        appendLine("<$tag path=\"${text.path}\"$note>")
        appendLine(text.text.trim())
        appendLine("</$tag>")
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
