package com.shroudlabs.shroud.engine.workspace

import com.shroudlabs.shroud.core.domain.Diagnostic
import com.shroudlabs.shroud.core.domain.Severity
import com.shroudlabs.shroud.core.domain.SourceRange

/**
 * The parsed `shroud.yaml` at the root of a wrapped app. The file is optional: without it Shroud
 * uses [Default] and finds the entry from `setContent { … }`.
 *
 * Version 2 has a top-level `entry:`. Version 1 (interpreter era) is still read; its `subset` and
 * `preview` keys are ignored.
 */
data class ShroudConfig(
    val version: Int,
    /** The composable Shroud runs; null means "detect it from the Activity's `setContent`". */
    val entry: EntryRef?,
    val apiSpecs: List<String>,
) {
    companion object {
        const val FILE_NAME = "shroud.yaml"
        const val CURRENT_VERSION = 2
        val SUPPORTED_VERSIONS = 1..CURRENT_VERSION

        /** What a repo without `shroud.yaml` gets. */
        val Default = ShroudConfig(CURRENT_VERSION, entry = null, apiSpecs = emptyList())
    }
}

/**
 * `entry:` in `shroud.yaml`: either a section with `file` (path from the repo root) and `function`
 * (a simple name), or one fully qualified name such as `com.example.App` ([file] null).
 */
data class EntryRef(
    val file: String?,
    val function: String,
)

sealed interface ConfigResult {
    data class Valid(val config: ShroudConfig) : ConfigResult

    data class Invalid(val diagnostics: List<Diagnostic>) : ConfigResult
}

internal object ShroudConfigParser {
    fun parse(text: String): ConfigResult {
        val root = try {
            MiniYaml.parse(text)
        } catch (e: YamlException) {
            return ConfigResult.Invalid(listOf(error(e.message.orEmpty(), e.line)))
        }
        val problems = mutableListOf<String>()
        val version = (root.entries["version"] as? YamlNode.Scalar)?.value?.toIntOrNull()
        when {
            version == null -> problems += "`version` must be a whole number"
            version !in ShroudConfig.SUPPORTED_VERSIONS ->
                problems += "`version` $version is not supported (expected ${ShroudConfig.CURRENT_VERSION})"
        }
        // v1's `subset` and `preview` (with its indented `entry`) were for the interpreter: ignored.
        val entry = entry(root.entries["entry"], problems)
        val apiSpecs = when (val specs = (root.entries["api"] as? YamlNode.Mapping)?.entries?.get("specs")) {
            null -> emptyList()
            is YamlNode.Sequence -> specs.items
            else -> emptyList<String>().also { problems += "`api.specs` must be a list" }
        }
        if (problems.isNotEmpty() || version == null) return ConfigResult.Invalid(problems.map { error(it, line = null) })
        return ConfigResult.Valid(ShroudConfig(version, entry, apiSpecs))
    }

    private fun entry(node: YamlNode?, problems: MutableList<String>): EntryRef? = when (node) {
        null -> null
        is YamlNode.Scalar ->
            if (QUALIFIED_NAME.matches(node.value)) {
                EntryRef(file = null, function = node.value)
            } else {
                null.also { problems += "`entry` must be a function name such as com.example.App, or a section with `file` and `function`" }
            }
        is YamlNode.Mapping -> {
            val file = (node.entries["file"] as? YamlNode.Scalar)?.value?.takeIf { it.isNotBlank() }
            val function = (node.entries["function"] as? YamlNode.Scalar)?.value?.takeIf { it.isNotBlank() }
            if (file == null) problems += "`entry.file` is missing"
            if (function == null) {
                problems += "`entry.function` is missing"
            } else if (!IDENTIFIER.matches(function)) {
                problems += "`entry.function` must be a function name"
            }
            if (file != null && function != null && IDENTIFIER.matches(function)) EntryRef(file, function) else null
        }
        is YamlNode.Sequence -> null.also { problems += "`entry` must not be a list" }
    }

    private fun error(message: String, line: Int?) = Diagnostic(
        severity = Severity.Error,
        message = "${ShroudConfig.FILE_NAME}: $message",
        range = line?.let { SourceRange(ShroudConfig.FILE_NAME, it, 1, it, 1) },
    )

    private val IDENTIFIER = Regex("[A-Za-z_][A-Za-z0-9_]*")
    private val QUALIFIED_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)*")
}
