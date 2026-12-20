package com.shroudlabs.shroud.engine.compiler

import com.shroudlabs.shroud.core.domain.Diagnostic
import com.shroudlabs.shroud.core.domain.Severity
import com.shroudlabs.shroud.core.domain.SourceRange
import org.jetbrains.kotlin.cli.common.ExitCode
import org.jetbrains.kotlin.cli.common.arguments.K2JVMCompilerArguments
import org.jetbrains.kotlin.cli.common.arguments.parseCommandLineArguments
import org.jetbrains.kotlin.cli.common.messages.CompilerMessageSeverity
import org.jetbrains.kotlin.cli.common.messages.CompilerMessageSourceLocation
import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler
import org.jetbrains.kotlin.config.Services
import java.io.File

/** The jars and files every compile needs, already on disk. */
data class Toolchain(
    val kotlinHome: File,
    val libraries: List<File>,
    val androidJar: File?,
    /** kotlinc plugin jars (Compose, kotlinx-serialization); their classes are in Shroud's dex. */
    val plugins: List<File> = emptyList(),
    /** `resources.arsc` + manifest of the framework, for aapt2 `-I` (APK build). */
    val androidResources: File? = null,
    /** Platform AARs' compiled resources, manifests and `R.txt` (APK build). */
    val libraryResources: File? = null,
)

/**
 * One kotlinc (K2) run for one module. A multiplatform module compiles as two fragments, `common`
 * and `android` refining it, so `expect`/`actual` pairs resolve inside the module the way the KMP
 * Gradle plugin does it.
 */
object KotlinCompilation {
    class Result(val ok: Boolean, val diagnostics: List<Diagnostic>)

    fun run(
        module: SourceModule,
        checkout: File,
        classpath: List<File>,
        toolchain: Toolchain,
        classesDir: File,
    ): Result {
        val common = module.sources(module.commonRoots)
        val platform = module.sources(module.platformRoots)
        val collector = Collector(checkout)
        val arguments = K2JVMCompilerArguments()
        parseCommandLineArguments(arguments(module, common, platform, classpath, toolchain, classesDir), arguments)
        val exit = try {
            K2JVMCompiler().exec(collector, Services.EMPTY, arguments)
        } catch (e: StackOverflowError) {
            collector.internal("The compiler ran out of stack: ${e.javaClass.simpleName}")
            ExitCode.INTERNAL_ERROR
        }
        // kotlinc catches its own OutOfMemoryError and reports it as an exception message; it is
        // not a mistake in the code, so it must not go back to the agent as a compile error.
        if (collector.outOfMemory) throw OutOfMemoryError("kotlinc ran out of memory")
        return Result(exit == ExitCode.OK && collector.diagnostics.none { it.severity == Severity.Error }, collector.diagnostics)
    }

    fun arguments(
        module: SourceModule,
        common: List<File>,
        platform: List<File>,
        classpath: List<File>,
        toolchain: Toolchain,
        classesDir: File,
    ): List<String> = buildList {
        addAll((common + platform).map { it.path })
        add("-d"); add(classesDir.path)
        add("-classpath"); add((listOfNotNull(toolchain.androidJar) + toolchain.libraries + classpath).joinToString(File.pathSeparator))
        addAll(listOf("-no-jdk", "-no-reflect", "-no-stdlib", "-jvm-target", "17"))
        add("-module-name"); add(module.name.removePrefix(":").replace(':', '_'))
        // Without it the CLI looks for its own jar on disk, which doesn't exist inside an APK (S4).
        add("-kotlin-home"); add(toolchain.kotlinHome.path)
        add("-Xdisable-default-scripting-plugin")
        toolchain.plugins.forEach { add("-Xplugin=${it.path}") }
        if (module.isMultiplatform) {
            add("-Xmulti-platform")
            add("-Xexpect-actual-classes")
            add("-Xfragments=common,android")
            add("-Xfragment-refines=android:common")
            add("-Xfragment-sources=" + (common.map { "common:${it.path}" } + platform.map { "android:${it.path}" }).joinToString(","))
        }
    }

    private class Collector(private val checkout: File) : MessageCollector {
        val diagnostics = mutableListOf<Diagnostic>()
        var outOfMemory = false

        override fun clear() = diagnostics.clear()

        override fun hasErrors(): Boolean = diagnostics.any { it.severity == Severity.Error }

        override fun report(severity: CompilerMessageSeverity, message: String, location: CompilerMessageSourceLocation?) {
            val mapped = when (severity) {
                CompilerMessageSeverity.EXCEPTION, CompilerMessageSeverity.ERROR -> Severity.Error
                CompilerMessageSeverity.WARNING, CompilerMessageSeverity.STRONG_WARNING -> Severity.Warning
                else -> return
            }
            if (severity == CompilerMessageSeverity.EXCEPTION && OUT_OF_MEMORY in message) outOfMemory = true
            // Android's NIO has no direct-buffer unmapping; kotlinc warns once per run (S4 gotcha 9).
            if (location == null && mapped == Severity.Warning) return
            val text = if (severity == CompilerMessageSeverity.EXCEPTION) message.lineSequence().take(MAX_TRACE_LINES).joinToString("\n") else message
            diagnostics += Diagnostic(mapped, text, location?.let(::range))
        }

        fun internal(message: String) {
            diagnostics += Diagnostic(Severity.Error, message, null)
        }

        private fun range(location: CompilerMessageSourceLocation): SourceRange {
            val file = File(location.path)
            val path = file.relativeToOrNull(checkout)?.invariantSeparatorsPath ?: file.name
            return SourceRange(
                path = path,
                startLine = location.line,
                startColumn = location.column,
                endLine = location.lineEnd.takeIf { it > 0 } ?: location.line,
                endColumn = location.columnEnd.takeIf { it > 0 } ?: location.column,
            )
        }
    }

    private const val MAX_TRACE_LINES = 20
    private const val OUT_OF_MEMORY = "OutOfMemoryError"
}
