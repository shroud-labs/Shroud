package com.shroudlabs.shroud.di

import android.content.Context
import android.content.pm.ApplicationInfo
import co.touchlab.kermit.Logger
import com.shroudlabs.shroud.core.data.Secret
import com.shroudlabs.shroud.core.data.SecretStore
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Dev flavor, debuggable builds only: moves secrets that a developer piped into
 * `files/dev_secrets/<storage key>` with `adb shell run-as` into the encrypted [SecretStore], then
 * deletes the files. Lets device tests run before the settings screen (P4) exists. The plain-text
 * file lives only in app-private storage and only until the next start.
 */
class DevSecretsImporter(
    private val context: Context,
    private val secrets: SecretStore,
) {
    private val log = Logger.withTag("DevSecretsImporter")

    fun importOnce() {
        if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        val dir = File(context.filesDir, DIR)
        if (!dir.isDirectory) return
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            Secret.entries.forEach { secret ->
                val file = File(dir, secret.storageKey)
                if (!file.isFile) return@forEach
                val value = file.readText().trim()
                file.delete()
                if (value.isNotEmpty()) {
                    secrets.put(secret, value)
                    log.i { "Imported ${secret.name}" }
                }
            }
            dir.delete()
        }
    }

    private companion object {
        const val DIR = "dev_secrets"
    }
}
