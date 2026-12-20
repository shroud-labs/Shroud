package com.shroudlabs.shroud.engine.compiler

import android.os.Bundle
import com.shroudlabs.shroud.core.domain.Diagnostic
import com.shroudlabs.shroud.core.domain.Severity
import com.shroudlabs.shroud.core.domain.SourceRange
import java.io.File

/**
 * Bundle encoding of the binder calls. Dex goes back as file paths, not bytes: binder transactions
 * are capped at 1 MB, and both processes share Shroud's UID and files.
 */
internal object CompileProtocol {
    private const val CHECKOUT = "checkout"
    private const val OUT = "out"
    private const val LIBRARIES = "libraries"
    private const val STATUS = "status"
    private const val DETAIL = "detail"
    private const val RESTART = "restart"
    private const val DIAGNOSTICS = "diagnostics"
    private const val DEX = "dex"
    private const val MODULES = "modules"
    private const val RESOURCES = "resources"
    private const val CACHED = "cached"
    private const val SETUP_MS = "setupMs"
    private const val KOTLINC_MS = "kotlincMs"
    private const val D8_MS = "d8Ms"
    private const val TOTAL_MS = "totalMs"

    const val STATUS_COMPILED = 0
    const val STATUS_ERRORS = 1
    const val STATUS_FAILED = 2

    /** [libraries]: downloaded jars (C5) to compile against and dex next to the app. */
    class Request(val checkout: File, val outDir: File, val libraries: List<File> = emptyList())

    fun request(request: Request) = Bundle().apply {
        putString(CHECKOUT, request.checkout.path)
        putString(OUT, request.outDir.path)
        putStringArrayList(LIBRARIES, ArrayList(request.libraries.map { it.path }))
    }

    fun request(bundle: Bundle) = Request(
        File(bundle.getString(CHECKOUT)!!),
        File(bundle.getString(OUT)!!),
        bundle.getStringArrayList(LIBRARIES).orEmpty().map(::File),
    )

    fun result(report: CompileReport, setupMillis: Long, totalMillis: Long) = Bundle().apply {
        putInt(STATUS, if (report.ok) STATUS_COMPILED else STATUS_ERRORS)
        putParcelableArrayList(DIAGNOSTICS, ArrayList(report.diagnostics.map(::encode)))
        putStringArrayList(MODULES, ArrayList(report.modules.map { it.name }))
        putStringArrayList(DEX, ArrayList(report.modules.map { m -> m.dexFiles.joinToString(File.pathSeparator) { it.path } }))
        putString(RESOURCES, report.resources?.path)
        putInt(CACHED, report.modules.count { it.fromCache })
        putLong(SETUP_MS, setupMillis)
        putLong(KOTLINC_MS, report.kotlincMillis)
        putLong(D8_MS, report.d8Millis)
        putLong(TOTAL_MS, totalMillis)
    }

    /** [restart]: the `:compiler` process is no longer healthy (out of memory); the client kills it. */
    fun failure(detail: String, restart: Boolean = false) = Bundle().apply {
        putInt(STATUS, STATUS_FAILED)
        putString(DETAIL, detail)
        putBoolean(RESTART, restart)
    }

    fun needsRestart(bundle: Bundle): Boolean = bundle.getBoolean(RESTART)

    fun outcome(bundle: Bundle): CompileOutcome {
        val timings = CompileTimings(
            setupMillis = bundle.getLong(SETUP_MS),
            kotlincMillis = bundle.getLong(KOTLINC_MS),
            d8Millis = bundle.getLong(D8_MS),
            totalMillis = bundle.getLong(TOTAL_MS),
            cachedModules = bundle.getInt(CACHED),
        )
        @Suppress("DEPRECATION")
        val diagnostics = bundle.getParcelableArrayList<Bundle>(DIAGNOSTICS).orEmpty().map(::decode)
        return when (bundle.getInt(STATUS, STATUS_FAILED)) {
            STATUS_COMPILED -> {
                val names = bundle.getStringArrayList(MODULES).orEmpty()
                val dex = bundle.getStringArrayList(DEX).orEmpty()
                val modules = names.mapIndexed { i, name ->
                    CompiledModule(name, dex[i].split(File.pathSeparator).filter { it.isNotEmpty() }.map(::File))
                }
                CompileOutcome.Compiled(modules, diagnostics, timings, resources = bundle.getString(RESOURCES)?.let(::File))
            }
            STATUS_ERRORS -> CompileOutcome.Errors(diagnostics, timings)
            else -> CompileOutcome.Failed(compilerFailure(bundle.getString(DETAIL) ?: "no detail"))
        }
    }

    private fun encode(d: Diagnostic) = Bundle().apply {
        putString("severity", d.severity.name)
        putString("message", d.message)
        d.range?.let { r ->
            putString("path", r.path)
            putIntArray("range", intArrayOf(r.startLine, r.startColumn, r.endLine, r.endColumn))
        }
    }

    private fun decode(b: Bundle): Diagnostic {
        val path = b.getString("path")
        val range = b.getIntArray("range")
        return Diagnostic(
            severity = Severity.valueOf(b.getString("severity") ?: Severity.Error.name),
            message = b.getString("message").orEmpty(),
            range = if (path != null && range != null) SourceRange(path, range[0], range[1], range[2], range[3]) else null,
        )
    }
}
