package com.shroudlabs.shroud.engine.apk

import com.shroudlabs.shroud.core.domain.Diagnostic
import com.shroudlabs.shroud.core.domain.Severity
import com.shroudlabs.shroud.core.domain.SourceRange
import java.io.File
import java.util.concurrent.TimeUnit

/** Runs the aapt2 executable shipped as `libaapt2.so` in Shroud's native library dir. */
class Aapt2(private val binary: File, private val checkout: File) {
    class Result(val ok: Boolean, val diagnostics: List<Diagnostic>)

    fun compile(resDir: File, out: File): Result = run(listOf("compile", "--dir", resDir.path, "-o", out.path))

    fun link(args: List<String>): Result = run(listOf("link") + args)

    private fun run(args: List<String>): Result {
        val process = ProcessBuilder(listOf(binary.path) + args).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        if (!process.waitFor(TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
            process.destroyForcibly()
            return Result(false, listOf(Diagnostic(Severity.Error, "aapt2 did not finish", null)))
        }
        val ok = process.exitValue() == 0
        val diagnostics = parse(output)
        return Result(ok, if (!ok && diagnostics.none { it.severity == Severity.Error }) diagnostics + generic(output) else diagnostics)
    }

    internal fun parse(output: String): List<Diagnostic> = output.lineSequence().mapNotNull { line ->
        val match = LINE.find(line) ?: return@mapNotNull null
        val (path, lineNumber, kind, message) = match.destructured
        val severity = if (kind == "error") Severity.Error else Severity.Warning
        val file = File(path)
        val relative = file.relativeToOrNull(checkout)?.takeUnless { it.path.startsWith("..") }?.invariantSeparatorsPath
        val number = lineNumber.toIntOrNull()
        Diagnostic(
            severity,
            message.trim(),
            if (relative != null && number != null) SourceRange(relative, number, 1, number, 1) else null,
        )
    }.filter { it.severity == Severity.Error || it.range != null }.toList()

    private fun generic(output: String) = Diagnostic(Severity.Error, "aapt2: " + output.lines().takeLast(MAX_LINES).joinToString("\n").take(MAX_CHARS), null)

    private companion object {
        const val TIMEOUT_MINUTES = 5L
        const val MAX_LINES = 10
        const val MAX_CHARS = 1_000
        val LINE = Regex("""^(.+?):(\d+)?:?\s*(error|warn|warning):\s*(.*)$""")
    }
}
