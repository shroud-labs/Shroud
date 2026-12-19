@file:Suppress("OPT_IN_USAGE_ERROR", "OPT_IN_USAGE")

package com.shroud.spike.s2.parse

import com.shroud.spike.s2.ast.KFile
import android.util.Log
import org.jetbrains.kotlin.cli.common.CLIConfigurationKeys
import org.jetbrains.kotlin.cli.common.messages.CompilerMessageSeverity
import org.jetbrains.kotlin.cli.common.messages.CompilerMessageSourceLocation
import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.cli.extensionsStorage
import org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar
import org.jetbrains.kotlin.config.CommonConfigurationKeys
import org.jetbrains.kotlin.diagnostics.impl.DiagnosticsCollectorImpl
import org.jetbrains.kotlin.cli.jvm.compiler.EnvironmentConfigFiles
import org.jetbrains.kotlin.cli.jvm.compiler.KotlinCoreEnvironment
import org.jetbrains.kotlin.com.intellij.openapi.util.Disposer
import org.jetbrains.kotlin.com.intellij.psi.PsiFileFactory
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.idea.KotlinLanguage
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedFunction

/** Kotlin PSI from kotlin-compiler-embeddable. Measures whether it runs on ART at all; no AST conversion. */
class PsiParser : SourceParser {
    override val name = "kotlin-psi"

    private val factory: PsiFileFactory by lazy {
        val t0 = android.os.SystemClock.elapsedRealtime()
        val env = KotlinCoreEnvironment.createForProduction(
            Disposer.newDisposable(),
            CompilerConfiguration().apply {
                put(CLIConfigurationKeys.DIAGNOSTICS_COLLECTOR, DiagnosticsCollectorImpl())
                put(CommonConfigurationKeys.MESSAGE_COLLECTOR_KEY, LogMessageCollector)
                extensionsStorage = CompilerPluginRegistrar.ExtensionStorage()
            },
            EnvironmentConfigFiles.JVM_CONFIG_FILES,
        )
        PsiFileFactory.getInstance(env.project).also {
            Log.i("S2", "psi environment created in ${android.os.SystemClock.elapsedRealtime() - t0} ms")
        }
    }

    override fun parse(file: String, source: String): KFile {
        val kt = factory.createFileFromText(file, KotlinLanguage.INSTANCE, source) as KtFile
        kt.declarations.filterIsInstance<KtNamedFunction>().forEach { it.bodyBlockExpression?.statements }
        return KFile(emptyList())
    }

    override fun dump(source: String): String {
        val kt = factory.createFileFromText("dump.kt", KotlinLanguage.INSTANCE, source) as KtFile
        return kt.declarations.joinToString { it.name.orEmpty() }
    }
}

private object LogMessageCollector : MessageCollector {
    private var errors = false
    override fun clear() { errors = false }
    override fun hasErrors() = errors
    override fun report(severity: CompilerMessageSeverity, message: String, location: CompilerMessageSourceLocation?) {
        if (severity.isError) errors = true
        Log.w("S2", "kotlinc $severity: $message")
    }
}
