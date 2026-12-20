package com.shroudlabs.shroud.engine.apk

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
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.Severity
import com.shroudlabs.shroud.engine.libraries.LibrarySetup
import com.shroudlabs.shroud.engine.libraries.ProjectLibraries
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class ApkProgress(val step: ApkBuildStep, val done: Int = 0, val total: Int = 0)

sealed interface ApkOutcome {
    /** A signed APK, ready for [AppInstaller]. */
    data class Built(val apk: File, val packageName: String) : ApkOutcome

    /** The app's code, resources or manifest don't build. */
    data class Errors(val diagnostics: List<Diagnostic>) : ApkOutcome

    data class Failed(val reason: ApkFailure) : ApkOutcome
}

enum class ApkFailure {
    /** No aapt2 for this phone's CPU. */
    UnsupportedDevice,

    /** Libraries the app needs aren't downloaded yet and the network is unavailable. */
    LibrariesMissing,

    /** The build process crashed, ran out of memory or took too long. */
    Crashed,
}

/**
 * Main-process side of [ApkBuildService]: prepares the project's downloaded libraries, runs the
 * build in `:compiler`, then signs the result with the project's key. Never throws for build
 * failures; they come back as [ApkOutcome].
 */
class ApkBuilder(
    private val context: Context,
    private val storage: ProjectStorage,
    private val libraries: ProjectLibraries,
    private val signing: ApkSigning,
    private val ioDispatcher: CoroutineDispatcher,
    private val timeout: Duration = 20.minutes,
) {
    private val log = Logger.withTag("ApkBuilder")

    suspend fun build(projectId: ProjectId, onProgress: (ApkProgress) -> Unit): ApkOutcome = withContext(ioDispatcher) {
        onProgress(ApkProgress(ApkBuildStep.Preparing))
        val jars = when (val setup = libraries.prepare(projectId)) {
            is LibrarySetup.Ready -> setup.jars
            is LibrarySetup.Blocked -> return@withContext ApkOutcome.Errors(setup.problems.map { Diagnostic(Severity.Error, it.message, null) })
            is LibrarySetup.DownloadFailed -> return@withContext ApkOutcome.Failed(ApkFailure.LibrariesMissing)
        }
        val outDir = File(storage.projectDir(projectId), "build")
        val request = ApkProtocol.Request(storage.checkoutDir(projectId), outDir, jars)
        when (val result = runService(request, onProgress)) {
            is ApkProtocol.Result.Errors -> ApkOutcome.Errors(result.diagnostics)
            is ApkProtocol.Result.Failed -> {
                log.w { "APK build failed: ${result.detail}" }
                ApkOutcome.Failed(if (result.detail == ApkBuildService.UNSUPPORTED_DEVICE) ApkFailure.UnsupportedDevice else ApkFailure.Crashed)
            }
            is ApkProtocol.Result.Built -> {
                onProgress(ApkProgress(ApkBuildStep.Signing))
                val signed = File(outDir, "apk/app.apk")
                try {
                    signing.sign(projectId, result.apk, signed, result.minSdk)
                    ApkOutcome.Built(signed, result.packageName)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log.e(e) { "signing failed" }
                    ApkOutcome.Failed(ApkFailure.Crashed)
                }
            }
        }
    }

    private suspend fun runService(request: ApkProtocol.Request, onProgress: (ApkProgress) -> Unit): ApkProtocol.Result {
        val binder = CompletableDeferred<IApkBuildService>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                binder.complete(IApkBuildService.Stub.asInterface(service))
            }

            override fun onServiceDisconnected(name: ComponentName) = Unit
        }
        if (!context.bindService(Intent(context, ApkBuildService::class.java), connection, Context.BIND_AUTO_CREATE)) {
            return ApkProtocol.Result.Failed("the build service did not start")
        }
        try {
            val service = withTimeoutOrNull(BIND_TIMEOUT) { binder.await() } ?: return ApkProtocol.Result.Failed("the build service did not connect")
            val result = CompletableDeferred<Bundle?>()
            val death = IBinder.DeathRecipient { result.complete(null) }
            val pid = service.pid()
            service.asBinder().linkToDeath(death, 0)
            service.build(
                ApkProtocol.request(request),
                object : IApkBuildCallback.Stub() {
                    override fun onProgress(step: Int, done: Int, total: Int) {
                        onProgress(ApkProgress(ApkBuildStep.entries[step], done, total))
                    }

                    override fun onResult(bundle: Bundle) {
                        result.complete(bundle)
                    }
                },
            )
            val bundle = withTimeoutOrNull(timeout) { result.await() }
            service.asBinder().unlinkToDeath(death, 0)
            return when {
                bundle != null -> ApkProtocol.decode(bundle)
                result.isCompleted -> ApkProtocol.Result.Failed("the build process died")
                else -> {
                    // A hung build blocks the compiler thread for every later compile too.
                    Process.killProcess(pid)
                    ApkProtocol.Result.Failed("the build took longer than $timeout")
                }
            }
        } catch (e: RemoteException) {
            return ApkProtocol.Result.Failed("the build process died: ${e.javaClass.simpleName}")
        } finally {
            context.unbindService(connection)
        }
    }

    private companion object {
        val BIND_TIMEOUT = 30.seconds
    }
}
