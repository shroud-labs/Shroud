package com.shroudlabs.shroud.engine.compiler

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.os.Process
import android.os.RemoteException
import co.touchlab.kermit.Logger
import com.shroudlabs.shroud.core.data.ProjectStorage
import com.shroudlabs.shroud.core.domain.Diagnostic
import com.shroudlabs.shroud.core.domain.FailureReason
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.Severity
import com.shroudlabs.shroud.engine.libraries.LibrarySetup
import com.shroudlabs.shroud.engine.libraries.ProjectLibraries
import java.io.File
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Main-process side of [CompilerService]. Every way the compiler can break (process killed, OOM,
 * hang) comes back as [CompileOutcome.Failed]; nothing here throws for that.
 */
class CompilerClient(
    private val context: Context,
    private val storage: ProjectStorage,
    private val libraries: ProjectLibraries,
    private val ioDispatcher: CoroutineDispatcher,
    private val timeout: Duration = 3.minutes,
) {
    private val log = Logger.withTag("CompilerClient")
    private val service = MutableStateFlow<ICompilerService?>(null)
    private val bindLock = Mutex()
    private var bound = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service.value = ICompilerService.Stub.asInterface(binder)
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service.value = null
        }

        override fun onBindingDied(name: ComponentName) {
            service.value = null
            context.unbindService(this)
            bound = false
        }
    }

    /** Output (classes, dex, caches) lives next to the checkout, never inside it. */
    fun outputDir(projectId: ProjectId): File = File(storage.projectDir(projectId), "build")

    suspend fun compile(projectId: ProjectId): CompileOutcome = withContext(ioDispatcher) {
        val ready = when (val setup = libraries.prepare(projectId)) {
            is LibrarySetup.Ready -> setup
            is LibrarySetup.Blocked -> return@withContext CompileOutcome.Errors(
                setup.problems.map { Diagnostic(Severity.Error, it.message, null) },
                CompileTimings(0, 0, 0, 0, 0),
            )
            is LibrarySetup.DownloadFailed -> return@withContext CompileOutcome.Failed(FailureReason.Unexpected("Libraries: ${setup.detail}"))
        }
        val request = CompileProtocol.request(CompileProtocol.Request(storage.checkoutDir(projectId), outputDir(projectId), ready.jars))
        val compiler = connect() ?: return@withContext CompileOutcome.Failed(compilerFailure("the compiler service did not start"))
        val result = CompletableDeferred<Bundle?>()
        val death = IBinder.DeathRecipient { result.complete(null) }
        try {
            val pid = compiler.pid()
            compiler.asBinder().linkToDeath(death, 0)
            compiler.compile(
                request,
                object : ICompileCallback.Stub() {
                    override fun onResult(bundle: Bundle) {
                        result.complete(bundle)
                    }
                },
            )
            val finished = withTimeoutOrNull(timeout) { result.await() }
            when {
                finished != null -> CompileProtocol.outcome(finished).also {
                    if (CompileProtocol.needsRestart(finished)) {
                        log.w { "compiler ran out of memory, restarting pid $pid" }
                        Process.killProcess(pid)
                    }
                }.let { outcome ->
                    if (outcome is CompileOutcome.Compiled) outcome.copy(providers = ready.providers) else outcome
                }
                result.isCompleted -> died()
                else -> {
                    log.w { "compile timed out after $timeout, killing pid $pid" }
                    Process.killProcess(pid)
                    CompileOutcome.Failed(compilerFailure("timed out after $timeout"))
                }
            }
        } catch (e: RemoteException) {
            died()
        } finally {
            runCatching { compiler.asBinder().unlinkToDeath(death, 0) }
        }
    }

    private fun died(): CompileOutcome {
        log.w { "compiler process died during the compile" }
        return CompileOutcome.Failed(compilerFailure("the compiler process stopped during the compile"))
    }

    private suspend fun connect(): ICompilerService? {
        bindLock.withLock {
            if (!bound) {
                bound = context.bindService(Intent(context, CompilerService::class.java), connection, Context.BIND_AUTO_CREATE)
                if (!bound) return null
            }
        }
        // After a crash the old binder lingers until onServiceDisconnected; wait for the restarted one.
        return withTimeoutOrNull(BIND_TIMEOUT) { service.filterNotNull().first { it.asBinder().isBinderAlive } }
    }

    private companion object {
        val BIND_TIMEOUT = 30.seconds
    }
}
