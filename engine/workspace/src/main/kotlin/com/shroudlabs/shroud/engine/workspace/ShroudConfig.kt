package com.shroudlabs.shroud.engine.workspace

import com.shroudlabs.shroud.core.domain.Diagnostic
import com.shroudlabs.shroud.core.domain.Severity
import com.shroudlabs.shroud.core.domain.SourceRange

/** The parsed `shroud.yaml` at the root of a wrapped app. */
data class ShroudConfig(
    val version: Int,
    val subset: Int,
    val preview: PreviewEntry,
    val apiSpecs: List<String>,
) {
    companion object {
        const val FILE_NAME = "shroud.yaml"
        const val SUPPORTED_VERSION = 1
    }
}

/** A file and a parameterless `@Composable` in it that the live preview renders. */
data class PreviewEntry(
    val file: String,
    val entry: String,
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
        val version = root.int("version", problems)
        val subset = root.int("subset", problems)
        val preview = root.entries["preview"] as? YamlNode.Mapping
        if (preview == null) problems += "`preview` must be a section with `file` and `entry`"
        val file = preview?.string("preview.file", "file", problems)
        val entry = preview?.string("preview.entry", "entry", problems)
        val apiSpecs = when (val specs = (root.entries["api"] as? YamlNode.Mapping)?.entries?.get("specs")) {
            null -> emptyList()
            is YamlNode.Sequence -> specs.items
            else -> emptyList<String>().also { problems += "`api.specs` must be a list" }
        }
        if (version != null && version != ShroudConfig.SUPPORTED_VERSION) {
            problems += "`version` $version is not supported (expected ${ShroudConfig.SUPPORTED_VERSION})"
        }
        if (subset != null && subset < 0) problems += "`subset` must not be negative"
        if (entry != null && !KOTLIN_IDENTIFIER.matches(entry)) problems += "`preview.entry` must be a function name"
        if (problems.isNotEmpty() || version == null || subset == null || file == null || entry == null) {
            return ConfigResult.Invalid(problems.map { error(it, line = null) })
        }
        return ConfigResult.Valid(ShroudConfig(version, subset, PreviewEntry(file, entry), apiSpecs))
    }

    private fun YamlNode.Mapping.int(key: String, problems: MutableList<String>): Int? {
        val value = (entries[key] as? YamlNode.Scalar)?.value?.toIntOrNull()
        if (value == null) problems += "`$key` must be a whole number"
        return value
    }

    private fun YamlNode.Mapping.string(label: String, key: String, problems: MutableList<String>): String? {
        val value = (entries[key] as? YamlNode.Scalar)?.value?.takeIf { it.isNotBlank() }
        if (value == null) problems += "`$label` is missing"
        return value
    }

    private fun error(message: String, line: Int?) = Diagnostic(
        severity = Severity.Error,
        message = "${ShroudConfig.FILE_NAME}: $message",
        range = line?.let { SourceRange(ShroudConfig.FILE_NAME, it, 1, it, 1) },
    )

    private val KOTLIN_IDENTIFIER = Regex("[A-Za-z_][A-Za-z0-9_]*")
}
