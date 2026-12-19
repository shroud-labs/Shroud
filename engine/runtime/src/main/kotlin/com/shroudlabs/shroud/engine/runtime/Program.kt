package com.shroudlabs.shroud.engine.runtime

import com.shroudlabs.shroud.core.domain.Diagnostic
import com.shroudlabs.shroud.core.domain.NodeId
import com.shroudlabs.shroud.core.domain.Severity
import com.shroudlabs.shroud.engine.runtime.ast.DataClassDecl
import com.shroudlabs.shroud.engine.runtime.ast.FunDecl
import com.shroudlabs.shroud.engine.runtime.ast.KFile
import com.shroudlabs.shroud.engine.runtime.ast.Span
import com.shroudlabs.shroud.engine.runtime.check.NodeIds
import com.shroudlabs.shroud.engine.runtime.check.SubsetChecker
import com.shroudlabs.shroud.engine.runtime.parse.Parser

class SourceFile(val path: String, val text: String)

/**
 * The parsed and checked interpreted files of one project. Built off the main thread; immutable,
 * so a new edit produces a new program while the old one keeps rendering.
 */
class Program private constructor(
    val files: List<KFile>,
    val entry: String,
    val diagnostics: List<Diagnostic>,
    /** Every `Modifier.shroudId("...")` literal and the call it decorates. */
    val nodeIds: Map<NodeId, Span>,
) {
    private val functions: Map<String, FunDecl> = files.flatMap { it.functions }.associateBy { it.name }
    private val dataClasses: Map<String, DataClassDecl> = files.flatMap { it.dataClasses }.associateBy { it.name }

    fun function(name: String): FunDecl? = functions[name]

    fun dataClass(name: String): DataClassDecl? = dataClasses[name]

    val entryFunction: FunDecl? get() = functions[entry]?.takeIf { it.isComposable && it.params.isEmpty() }

    /** Renderable when the entry exists. Errors elsewhere show as placeholders on the affected nodes. */
    val canRender: Boolean get() = entryFunction != null

    val hasErrors: Boolean get() = diagnostics.any { it.severity == Severity.Error }

    /** The same program with [extra] diagnostics found outside the sources, e.g. a missing file. */
    fun withExtra(extra: List<Diagnostic>): Program =
        if (extra.isEmpty()) this else Program(files, entry, diagnostics + extra, nodeIds)

    companion object {
        /** Highest `subset` value in `shroud.yaml` this interpreter understands. */
        const val SUBSET_VERSION = 1

        fun compile(sources: List<SourceFile>, entry: String, subset: Int = SUBSET_VERSION): Program {
            val diagnostics = mutableListOf<Diagnostic>()
            if (subset > SUBSET_VERSION) {
                diagnostics += Diagnostic(
                    Severity.Error,
                    "This app needs preview subset $subset, but this Shroud supports up to $SUBSET_VERSION",
                    null,
                )
            }
            val files = sources.map { source ->
                val result = Parser.parse(source.path, source.text)
                result.errors.forEach { diagnostics += Diagnostic(Severity.Error, it.message.orEmpty(), it.span.toSourceRange()) }
                result.file
            }
            val program = Program(files, entry, emptyList(), NodeIds.collect(files))
            diagnostics += SubsetChecker(program).check()
            return Program(files, entry, diagnostics, program.nodeIds)
        }
    }
}
