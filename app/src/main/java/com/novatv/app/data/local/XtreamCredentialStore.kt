package com.novatv.app.data.local

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.novatv.app.data.model.XtreamCredentials
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface XtreamCredentialStore {
    fun load(): XtreamCredentials?
    fun save(credentials: XtreamCredentials)
    fun setEnabled(enabled: Boolean)
    fun clear()
}

/**
 * Hardware-backed AndroidKeyStore AES-256-GCM credential vault for Xtream Codes accounts.
 * Credentials are never written to Room SQL or plaintext SharedPreferences.
 */
class AndroidKeystoreXtreamCredentialStore(
    context: Context
) : XtreamCredentialStore {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val json = Json { ignoreUnknownKeys = true }

    override fun load(): XtreamCredentials? {
        val encodedPayload = prefs.getString(KEY_CIPHER_PAYLOAD, null) ?: return null
        return runCatching {
            val combined = Base64.decode(encodedPayload, Base64.NO_WRAP)
            if (combined.size <= GCM_IV_LENGTH_BYTES) return null
            val iv = combined.copyOfRange(0, GCM_IV_LENGTH_BYTES)
            val cipherBytes = combined.copyOfRange(GCM_IV_LENGTH_BYTES, combined.size)

            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            val plainJson = String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8)
            json.decodeFromString<XtreamCredentials>(plainJson)
        }.getOrNull()
    }

    override fun save(credentials: XtreamCredentials) {
        val plainBytes = json.encodeToString(credentials).toByteArray(StandardCharsets.UTF_8)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plainBytes)

        val combined = ByteArray(iv.size + encrypted.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)

        val encoded = Base64.encodeToString(combined, Base64.NO_WRAP)
        prefs.edit().putString(KEY_CIPHER_PAYLOAD, encoded).apply()
    }

    override fun setEnabled(enabled: Boolean) {
        val existing = load() ?: return
        save(existing.copy(isEnabled = enabled))
    }

    override fun clear() {
        prefs.edit().remove(KEY_CIPHER_PAYLOAD).apply()
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "nova_tv_xtream_aes_gcm_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_IV_LENGTH_BYTES = 12
        const val GCM_TAG_BITS = 128
        const val PREFS_NAME = "nova_tv_xtream_vault"
        const val KEY_CIPHER_PAYLOAD = "xtream_encrypted_credentials"
    }
}

class InMemoryXtreamCredentialStore(
    initial: XtreamCredentials? = null
) : XtreamCredentialStore {
    private var current: XtreamCredentials? = initial

    override fun load(): XtreamCredentials? = current

    override fun save(credentials: XtreamCredentials) {
        current = credentials
    }

    override fun setEnabled(enabled: Boolean) {
        current = current?.copy(isEnabled = enabled)
    }

    override fun clear() {
        current = null
    }
}
