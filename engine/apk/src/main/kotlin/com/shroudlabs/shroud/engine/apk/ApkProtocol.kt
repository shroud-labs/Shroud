package com.shroudlabs.shroud.engine.apk

import android.os.Bundle
import com.shroudlabs.shroud.core.domain.Diagnostic
import com.shroudlabs.shroud.core.domain.Severity
import com.shroudlabs.shroud.core.domain.SourceRange
import java.io.File

/** Bundle encoding of [IApkBuildService] calls. The APK goes back as a path (same UID, binder size cap). */
internal object ApkProtocol {
    class Request(val checkout: File, val outDir: File, val libraries: List<File>)

    sealed interface Result {
        data class Built(val apk: File, val packageName: String, val minSdk: Int) : Result

        data class Errors(val diagnostics: List<Diagnostic>) : Result

        data class Failed(val detail: String) : Result
    }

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

    fun encode(result: Result) = Bundle().apply {
        when (result) {
            is Result.Built -> {
                putInt(STATUS, BUILT)
                putString(APK, result.apk.path)
                putString(PACKAGE, result.packageName)
                putInt(MIN_SDK, result.minSdk)
            }
            is Result.Errors -> {
                putInt(STATUS, ERRORS)
                putParcelableArrayList(DIAGNOSTICS, ArrayList(result.diagnostics.take(MAX_DIAGNOSTICS).map(::encode)))
            }
            is Result.Failed -> {
                putInt(STATUS, FAILED)
                putString(DETAIL, result.detail)
            }
        }
    }

    fun decode(bundle: Bundle): Result = when (bundle.getInt(STATUS, FAILED)) {
        BUILT -> Result.Built(File(bundle.getString(APK)!!), bundle.getString(PACKAGE)!!, bundle.getInt(MIN_SDK))
        ERRORS -> {
            @Suppress("DEPRECATION")
            Result.Errors(bundle.getParcelableArrayList<Bundle>(DIAGNOSTICS).orEmpty().map(::decodeDiagnostic))
        }
        else -> Result.Failed(bundle.getString(DETAIL) ?: "no detail")
    }

    private fun encode(d: Diagnostic) = Bundle().apply {
        putString("severity", d.severity.name)
        putString("message", d.message)
        d.range?.let { r ->
            putString("path", r.path)
            putIntArray("range", intArrayOf(r.startLine, r.startColumn, r.endLine, r.endColumn))
        }
    }

    private fun decodeDiagnostic(b: Bundle): Diagnostic {
        val path = b.getString("path")
        val range = b.getIntArray("range")
        return Diagnostic(
            severity = Severity.valueOf(b.getString("severity") ?: Severity.Error.name),
            message = b.getString("message").orEmpty(),
            range = if (path != null && range != null) SourceRange(path, range[0], range[1], range[2], range[3]) else null,
        )
    }

    private const val CHECKOUT = "checkout"
    private const val OUT = "out"
    private const val LIBRARIES = "libraries"
    private const val STATUS = "status"
    private const val APK = "apk"
    private const val PACKAGE = "package"
    private const val MIN_SDK = "minSdk"
    private const val DIAGNOSTICS = "diagnostics"
    private const val DETAIL = "detail"
    private const val BUILT = 0
    private const val ERRORS = 1
    private const val FAILED = 2
    private const val MAX_DIAGNOSTICS = 50
}
