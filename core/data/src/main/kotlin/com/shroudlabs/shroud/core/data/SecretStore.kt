package com.shroudlabs.shroud.core.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import co.touchlab.kermit.Logger
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

enum class Secret(val storageKey: String) {
    AnthropicApiKey("anthropic_api_key"),
    GitHubToken("github_token"),
    GitHubUserToken("github_user_token"),
}

/**
 * Secrets entered at runtime, encrypted with an AES-GCM key that never leaves the Android
 * Keystore. Only ciphertext reaches [dataStore].
 */
class SecretStore(
    private val dataStore: DataStore<Preferences>,
    private val ioDispatcher: CoroutineDispatcher,
) {
    private val log = Logger.withTag("SecretStore")

    fun isSet(secret: Secret): Flow<Boolean> = dataStore.data.map { secret.key in it }

    suspend fun put(secret: Secret, value: String) {
        val sealed = withContext(ioDispatcher) { encrypt(value.encodeToByteArray()) }
        dataStore.edit { it[secret.key] = sealed }
    }

    /** Null when unset, or when the Keystore key was lost (e.g. data copied to a new device). */
    suspend fun get(secret: Secret): String? {
        val sealed = dataStore.data.first()[secret.key] ?: return null
        return try {
            withContext(ioDispatcher) { decrypt(sealed).decodeToString() }
        } catch (e: GeneralSecurityException) {
            log.w(e) { "Dropping undecryptable ${secret.name}" }
            remove(secret)
            null
        } catch (e: IllegalArgumentException) {
            log.w(e) { "Dropping malformed ${secret.name}" }
            remove(secret)
            null
        }
    }

    suspend fun remove(secret: Secret) {
        dataStore.edit { it.remove(secret.key) }
    }

    private val Secret.key: Preferences.Key<String> get() = stringPreferencesKey(storageKey)

    private fun encrypt(plain: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val payload = cipher.iv + cipher.doFinal(plain)
        return Base64.encodeToString(payload, Base64.NO_WRAP)
    }

    private fun decrypt(sealed: String): ByteArray {
        val payload = Base64.decode(sealed, Base64.NO_WRAP)
        require(payload.size > IV_BYTES) { "Ciphertext too short" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            key(),
            GCMParameterSpec(TAG_BITS, payload, 0, IV_BYTES),
        )
        return cipher.doFinal(payload, IV_BYTES, payload.size - IV_BYTES)
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "shroud_secrets_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
