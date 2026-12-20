package com.shroudlabs.shroud.engine.apk

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.android.apksig.ApkSigner
import com.shroudlabs.shroud.core.domain.ProjectId
import java.io.File
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.Date
import javax.security.auth.x500.X500Principal
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days

/**
 * Signs app files with one key per project, created on first use in the Android Keystore (it never
 * leaves the phone). The same key signs every later build, so a new build installs as an update.
 * Uninstalling Shroud deletes the keys; the app then has to be uninstalled before a new build installs.
 */
class ApkSigning(private val clock: Clock) {
    fun sign(projectId: ProjectId, unsigned: File, signed: File, minSdk: Int) {
        val (key, certificate) = keyFor(projectId)
        val signer = ApkSigner.SignerConfig.Builder(SIGNER_NAME, key, listOf(certificate)).build()
        signed.delete()
        ApkSigner.Builder(listOf(signer))
            .setInputApk(unsigned)
            .setOutputApk(signed)
            .setMinSdkVersion(minSdk)
            .setV1SigningEnabled(false)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(true)
            .build()
            .sign()
    }

    private fun keyFor(projectId: ProjectId): Pair<PrivateKey, X509Certificate> {
        val alias = alias(projectId)
        val store = keyStore()
        if (!store.containsAlias(alias)) generate(alias)
        val entry = store.getEntry(alias, null) as KeyStore.PrivateKeyEntry
        return entry.privateKey to entry.certificate as X509Certificate
    }

    private fun generate(alias: String) {
        val now = clock.now()
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
            .setKeySize(KEY_BITS)
            .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA512)
            .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
            .setCertificateSubject(X500Principal("CN=Built with Shroud"))
            .setCertificateSerialNumber(BigInteger.valueOf(now.toEpochMilliseconds()))
            .setCertificateNotBefore(Date(now.toEpochMilliseconds()))
            .setCertificateNotAfter(Date((now + CERTIFICATE_VALIDITY).toEpochMilliseconds()))
            .build()
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, KEYSTORE).apply { initialize(spec) }.generateKeyPair()
    }

    private fun keyStore() = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    private fun alias(projectId: ProjectId) = "apk-signing-${projectId.value}"

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val SIGNER_NAME = "SHROUD"
        const val KEY_BITS = 2048
        val CERTIFICATE_VALIDITY = (25 * 365).days
    }
}
