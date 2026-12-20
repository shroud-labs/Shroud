package com.shroudlabs.shroud.engine.workspace

import com.shroudlabs.shroud.core.domain.Diagnostic
import com.shroudlabs.shroud.core.domain.Severity
import java.io.File

/**
 * Checks that a checkout is something Shroud can work with: a Gradle build, a valid `shroud.yaml`
 * if there is one, and an entry composable Shroud can run.
 */
internal object CheckoutValidator {
    /** A missing `shroud.yaml` is fine: [ShroudConfig.Default]. */
    fun readConfig(root: File): ConfigResult {
        val file = File(root, ShroudConfig.FILE_NAME)
        if (!file.isFile) return ConfigResult.Valid(ShroudConfig.Default)
        return ShroudConfigParser.parse(file.readText())
    }

    fun validate(root: File): List<Diagnostic> {
        val problems = REQUIRED_FILES.filterNot { File(root, it).isFile }.map { error("$it is missing") }
        return when (val config = readConfig(root)) {
            is ConfigResult.Invalid -> problems + config.diagnostics
            is ConfigResult.Valid -> problems + entryProblems(root, config.config)
        }
    }

    private fun entryProblems(root: File, config: ShroudConfig): List<Diagnostic> =
        when (val result = EntryFinder.find(root, config)) {
            is EntryResult.Found -> emptyList()
            is EntryResult.NotFound -> listOf(error("The app's entry composable can't be found: ${result.detail}"))
        }

    private fun error(message: String) = Diagnostic(Severity.Error, message, range = null)

    private val REQUIRED_FILES = listOf("settings.gradle.kts", "gradlew")
}
