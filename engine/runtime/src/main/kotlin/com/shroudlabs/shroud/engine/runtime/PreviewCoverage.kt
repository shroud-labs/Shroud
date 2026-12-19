package com.shroudlabs.shroud.engine.runtime

import com.shroudlabs.shroud.core.domain.Severity

/** How many of an app's composables the interpreter could render as they are written today. */
data class PreviewCoverage(
    val composables: Int,
    val previewable: Int,
) {
    /** 0–100, rounded down so the report never promises more than the interpreter can do. */
    val percent: Int get() = if (composables == 0) 0 else previewable * 100 / composables

    companion object {
        // Annotations and modifiers may sit between `@Composable` and `fun`; extension receivers before the name.
        private val DECLARED = Regex(
            "@Composable\\b(?:\\s*@\\w+(?:\\([^)]*\\))?)*\\s*" +
                "(?:(?:private|internal|public|inline|actual|override)\\s+)*" +
                "fun\\s+(?:<[^>]*>\\s*)?(?:[\\w.<>, ]+\\.)?([A-Za-z_]\\w*)\\s*\\(",
        )

        /**
         * A composable counts as previewable when the subset parser accepts it and the checker
         * reports no error inside it. Calls into other previewable composables resolve because all
         * [sources] are checked together.
         */
        fun measure(sources: List<SourceFile>): PreviewCoverage {
            val declared = sources.flatMap { source ->
                DECLARED.findAll(source.text).map { source.path to it.groupValues[1] }.toList()
            }.toSet()
            if (declared.isEmpty()) return PreviewCoverage(0, 0)
            val program = Program.compile(sources, entry = "")
            val errors = program.diagnostics.filter { it.severity == Severity.Error }.mapNotNull { it.range }
            val previewable = program.files.sumOf { file ->
                file.functions.count { fn ->
                    fn.isComposable && (file.path to fn.name) in declared &&
                        errors.none { it.path == file.path && it.startLine in fn.span.startLine..fn.span.endLine }
                }
            }
            return PreviewCoverage(declared.size, previewable.coerceAtMost(declared.size))
        }
    }
}
