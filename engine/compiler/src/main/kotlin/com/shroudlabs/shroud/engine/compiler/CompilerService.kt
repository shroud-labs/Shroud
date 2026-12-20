package com.shroudlabs.shroud.engine.compiler

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import android.os.Process
import android.os.RemoteException
import android.os.SystemClock
import co.touchlab.kermit.Logger
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Runs kotlinc + D8 in the `:compiler` process, one compile at a time. This process never starts
 * Koin, never reads secrets and never touches the network.
 */
class CompilerService : Service() {
    private val log = Logger.withTag("CompilerService")

    private var compiler: ProjectCompiler? = null
    /** Toolchain setup time not yet reported; only the first compile in a process pays it. */
    private var unreportedSetupMillis = 0L
    private val watchdog = MemoryWatchdog()

    private val binder = object : ICompilerService.Stub() {
        override fun compile(request: Bundle, callback: ICompileCallback) {
            CompilerThread.execute {
                val replied = AtomicBoolean(false)
                val once = { result: Bundle -> if (replied.compareAndSet(false, true)) reply(callback, result) }
                val result = watchdog.watch(onExhausted = { outOfMemory(once) }) { run(request) }
                once(result)
            }
        }

        override fun pid(): Int = Process.myPid()
    }

    override fun onBind(intent: Intent): IBinder = binder

    private fun run(bundle: Bundle): Bundle {
        val t0 = SystemClock.elapsedRealtime()
        return try {
            val request = CompileProtocol.request(bundle)
            val report = compiler().compile(request.checkout, request.outDir, request.libraries)
            val total = SystemClock.elapsedRealtime() - t0
            val setup = unreportedSetupMillis.also { unreportedSetupMillis = 0 }
            log.i { "compile ok=${report.ok} setup=${setup}ms kotlinc=${report.kotlincMillis}ms d8=${report.d8Millis}ms total=${total}ms" }
            CompileProtocol.result(report, setup, total)
        } catch (e: OutOfMemoryError) {
            // kotlinc's static caches and other threads may hold on to the heap; the client
            // restarts this process so the next compile starts clean.
            compiler = null
            log.e(e) { "compiler ran out of memory" }
            CompileProtocol.failure("out of memory", restart = true)
        } catch (e: Exception) {
            log.e(e) { "compile failed" }
            CompileProtocol.failure("${e.javaClass.simpleName}: ${e.message.orEmpty().take(MAX_DETAIL)}")
        } catch (e: LinkageError) {
            log.e(e) { "compiler class missing on ART" }
            CompileProtocol.failure("${e.javaClass.simpleName}: ${e.message.orEmpty().take(MAX_DETAIL)}")
        }
    }

    private fun compiler(): ProjectCompiler = compiler ?: run {
        val installed = ToolchainInstaller(this).install()
        unreportedSetupMillis = installed.millis
        log.i { "toolchain ready in ${installed.millis} ms, ${installed.toolchain.libraries.size} jars" }
        ProjectCompiler(installed.toolchain, installed.stamp).also { compiler = it }
    }

    /** The compile thread is stuck in GC and can't be interrupted: report it, then end the process. */
    private fun outOfMemory(reply: (Bundle) -> Unit) {
        log.e { "heap stayed full, the compile can't finish" }
        reply(CompileProtocol.failure("out of memory", restart = true))
        // The client kills this process when it gets the reply; this covers a client that is gone.
        SystemClock.sleep(SELF_KILL_DELAY_MILLIS)
        Process.killProcess(Process.myPid())
    }

    private fun reply(callback: ICompileCallback, result: Bundle) {
        try {
            callback.onResult(result)
        } catch (e: RemoteException) {
            log.w(e) { "client went away before the result" }
        }
    }

    private companion object {
        const val MAX_DETAIL = 500
        const val SELF_KILL_DELAY_MILLIS = 2_000L
    }
}
