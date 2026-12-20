package com.shroudlabs.shroud.engine.apk

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.ContextCompat
import co.touchlab.kermit.Logger
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

sealed interface InstallResult {
    data class Installed(val packageName: String) : InstallResult

    /** The person closed Android's install dialog or didn't allow installs from Shroud. */
    data object Cancelled : InstallResult

    /** An app with the same id but a different signature is installed (e.g. a CI build). */
    data object Conflict : InstallResult

    data object NoSpace : InstallResult

    data class Failed(val status: Int, val message: String?) : InstallResult
}

/**
 * Installs an APK with [PackageInstaller]. Android shows its own confirmation (and, the first time,
 * asks to allow installs from Shroud); updates of apps Shroud installed skip it where Android allows.
 */
class AppInstaller(private val context: Context, private val ioDispatcher: CoroutineDispatcher) {
    private val log = Logger.withTag("AppInstaller")

    suspend fun install(apk: File, packageName: String): InstallResult {
        val installer = context.packageManager.packageInstaller
        val sessionId = withContext(ioDispatcher) {
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(packageName)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            val id = installer.createSession(params)
            installer.openSession(id).use { session ->
                session.openWrite("app.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
            }
            id
        }
        val action = "$ACTION_PREFIX$sessionId"
        return callbackFlow {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                    if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                        @Suppress("DEPRECATION")
                        val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                        confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let(context::startActivity)
                        return
                    }
                    trySend(result(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE), packageName))
                }
            }
            ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
            val callback = PendingIntent.getBroadcast(
                context,
                sessionId,
                Intent(action).setPackage(context.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            installer.openSession(sessionId).use { it.commit(callback.intentSender) }
            awaitClose { context.unregisterReceiver(receiver) }
        }.first()
    }

    /** Starts the installed app; false if it isn't installed (any more). */
    fun open(packageName: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    private fun result(status: Int, message: String?, packageName: String): InstallResult {
        log.i { "install status $status: $message" }
        return when (status) {
            PackageInstaller.STATUS_SUCCESS -> InstallResult.Installed(packageName)
            PackageInstaller.STATUS_FAILURE_ABORTED -> InstallResult.Cancelled
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> InstallResult.Conflict
            PackageInstaller.STATUS_FAILURE_STORAGE -> InstallResult.NoSpace
            else -> InstallResult.Failed(status, message)
        }
    }

    private companion object {
        const val ACTION_PREFIX = "com.shroudlabs.shroud.engine.apk.INSTALL_RESULT."
    }
}
