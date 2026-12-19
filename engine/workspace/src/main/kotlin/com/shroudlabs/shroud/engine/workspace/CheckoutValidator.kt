package com.shroudlabs.shroud.engine.workspace

import com.shroudlabs.shroud.core.domain.Diagnostic
import com.shroudlabs.shroud.core.domain.Severity
import java.io.File

/**
 * Checks that a checkout is something Shroud can work with: a Gradle build, a valid
 * `shroud.yaml`, and a preview entry that exists where the file says.
 */
internal object CheckoutValidator {
    fun readConfig(root: File): ConfigResult {
        val file = File(root, ShroudConfig.FILE_NAME)
        if (!file.isFile) return ConfigResult.Invalid(listOf(error("${ShroudConfig.FILE_NAME} is missing")))
        return ShroudConfigParser.parse(file.readText())
    }

    fun validate(root: File): List<Diagnostic> {
        val problems = REQUIRED_FILES.filterNot { File(root, it).isFile }.map { error("$it is missing") }
        return when (val config = readConfig(root)) {
            is ConfigResult.Invalid -> problems + config.diagnostics
            is ConfigResult.Valid -> problems + previewProblems(root, config.config.preview)
        }
    }

    private fun previewProblems(root: File, preview: PreviewEntry): List<Diagnostic> {
        val path = preview.file
        val canonicalRoot = root.canonicalFile
        val file = File(canonicalRoot, path).canonicalFile
        return when {
            path.startsWith("/") || '\\' in path || !file.path.startsWith(canonicalRoot.path + File.separator) ->
                listOf(error("preview.file must be a path inside the project"))
            !path.endsWith("Content.kt") -> listOf(error("preview.file must be a *Content.kt file"))
            !file.isFile -> listOf(error("preview.file $path does not exist"))
            !Regex("""fun\s+${Regex.escape(preview.entry)}\s*\(\s*\)""").containsMatchIn(file.readText()) ->
                listOf(error("preview.entry ${preview.entry} is not a parameterless function in $path"))
            else -> emptyList()
        }
    }

    private fun error(message: String) = Diagnostic(Severity.Error, message, range = null)

    private val REQUIRED_FILES = listOf("settings.gradle.kts", "gradlew")
}
