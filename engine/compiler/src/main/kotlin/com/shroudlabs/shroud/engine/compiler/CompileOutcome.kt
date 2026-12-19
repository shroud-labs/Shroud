package com.shroudlabs.shroud.engine.compiler

import com.shroudlabs.shroud.core.domain.Diagnostic
import com.shroudlabs.shroud.core.domain.FailureReason
import java.io.File

sealed interface CompileOutcome {
    /** [modules] in dependency order; load their dex in this order. [warnings] never block. */
    data class Compiled(
        val modules: List<CompiledModule>,
        val warnings: List<Diagnostic>,
        val timings: CompileTimings,
    ) : CompileOutcome

    /** The code doesn't compile; [diagnostics] say where. */
    data class Errors(val diagnostics: List<Diagnostic>, val timings: CompileTimings) : CompileOutcome

    /** The compiler itself broke: its process died or hung, or the toolchain is missing. */
    data class Failed(val reason: FailureReason) : CompileOutcome
}

data class CompiledModule(val name: String, val dexFiles: List<File>)

data class CompileTimings(
    val setupMillis: Long,
    val kotlincMillis: Long,
    val d8Millis: Long,
    val totalMillis: Long,
    val cachedModules: Int,
)

internal fun compilerFailure(detail: String): FailureReason = FailureReason.Unexpected("On-device compiler: $detail")
