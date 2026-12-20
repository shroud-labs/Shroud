package com.shroudlabs.shroud.engine.apk

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import android.os.Process
import android.os.RemoteException
import android.os.SystemClock
import co.touchlab.kermit.Logger
import com.shroudlabs.shroud.engine.compiler.CompilerThread
import com.shroudlabs.shroud.engine.compiler.ToolchainInstaller
import java.io.File

/**
 * Builds APKs in the `:compiler` process on the compiler's thread. Like CompilerService it never
 * starts Koin, reads secrets or uses the network; signing happens in the main process.
 */
class ApkBuildService : Service() {
    private val log = Logger.withTag("ApkBuildService")

    private val binder = object : IApkBuildService.Stub() {
        override fun build(request: Bundle, callback: IApkBuildCallback) {
            CompilerThread.execute { reply(callback, run(request, callback)) }
        }

        override fun pid(): Int = Process.myPid()
    }

    override fun onBind(intent: Intent): IBinder = binder

    private fun run(bundle: Bundle, callback: IApkBuildCallback): ApkProtocol.Result {
        val t0 = SystemClock.elapsedRealtime()
        return try {
            val request = ApkProtocol.request(bundle)
            val aapt2 = File(applicationInfo.nativeLibraryDir, "libaapt2.so")
            if (!aapt2.canExecute()) return ApkProtocol.Result.Failed(UNSUPPORTED_DEVICE)
            val installed = ToolchainInstaller(this).install()
            val assembler = ApkAssembler(
                installed.toolchain,
                installed.stamp,
                aapt2,
                PlatformDex(File(noBackupFilesDir, "platform-dex"), installed.toolchain, installed.stamp),
            )
            val report = assembler.build(request.checkout, request.outDir, request.libraries) { step, done, total ->
                try {
                    callback.onProgress(step.ordinal, done, total)
                } catch (e: RemoteException) {
                    log.w(e) { "client went away during the build" }
                }
            }
            log.i { "apk build ${report.javaClass.simpleName} in ${SystemClock.elapsedRealtime() - t0} ms" }
            when (report) {
                is ApkReport.Built -> ApkProtocol.Result.Built(report.unsignedApk, report.packageName, report.minSdk)
                is ApkReport.Errors -> ApkProtocol.Result.Errors(report.diagnostics)
            }
        } catch (e: OutOfMemoryError) {
            log.e(e) { "APK build ran out of memory" }
            ApkProtocol.Result.Failed("out of memory")
        } catch (e: Exception) {
            log.e(e) { "APK build failed" }
            ApkProtocol.Result.Failed("${e.javaClass.simpleName}: ${e.message.orEmpty().take(MAX_DETAIL)}")
        } catch (e: LinkageError) {
            log.e(e) { "APK build class missing on ART" }
            ApkProtocol.Result.Failed("${e.javaClass.simpleName}: ${e.message.orEmpty().take(MAX_DETAIL)}")
        }
    }

    private fun reply(callback: IApkBuildCallback, result: ApkProtocol.Result) {
        try {
            callback.onResult(ApkProtocol.encode(result))
        } catch (e: RemoteException) {
            log.w(e) { "client went away before the result" }
        }
    }

    internal companion object {
        /** Shroud ships aapt2 for arm64-v8a and x86_64 only. */
        const val UNSUPPORTED_DEVICE = "unsupported device"
        private const val MAX_DETAIL = 500
    }
}
