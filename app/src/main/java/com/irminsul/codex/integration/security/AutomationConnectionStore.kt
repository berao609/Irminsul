package com.irminsul.codex.integration.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface AutomationConnectionCredentials {
    fun baseUrl(): String?
    fun accessToken(): String?
    fun saveBaseUrl(value: String)
    fun saveAccessToken(value: String)
    fun clear()
}

/** Stores the backend URL as non-secret settings and the device bearer token as Keystore ciphertext. */
class AutomationConnectionStore(context: Context) : AutomationConnectionCredentials {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    override fun baseUrl(): String? = preferences.getString(KEY_BASE_URL, null)

    override fun accessToken(): String? = synchronized(LOCK) {
        val stored = preferences.getString(KEY_TOKEN, null) ?: return@synchronized null
        decrypt(stored)
    }

    override fun saveBaseUrl(value: String) {
        check(preferences.edit().putString(KEY_BASE_URL, value.trim().trimEnd('/')).commit()) {
            "Could not save automation service address."
        }
    }

    override fun saveAccessToken(value: String) = synchronized(LOCK) {
        require(value.isNotBlank()) { "Device access token must not be blank." }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        cipher.updateAAD(associatedData())
        val encrypted = cipher.doFinal(value.toByteArray(StandardCharsets.UTF_8))
        val stored = PREFIX + Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)
        check(preferences.edit().putString(KEY_TOKEN, stored).commit()) {
            "Could not securely save the automation device credential."
        }
    }

    override fun clear() = synchronized(LOCK) {
        check(preferences.edit().remove(KEY_TOKEN).remove(KEY_BASE_URL).commit()) {
            "Could not clear the automation connection."
        }
        val keyStore = loadKeyStore()
        if (keyStore.containsAlias(KEY_ALIAS)) keyStore.deleteEntry(KEY_ALIAS)
    }

    private fun decrypt(stored: String): String {
        if (!stored.startsWith(PREFIX)) throw GeneralSecurityException("Unsupported automation credential format.")
        val payload = try {
            Base64.decode(stored.removePrefix(PREFIX), Base64.NO_WRAP)
        } catch (_: IllegalArgumentException) {
            throw GeneralSecurityException("Automation credential is malformed.")
        }
        if (payload.size <= IV_BYTES + TAG_BYTES) throw GeneralSecurityException("Automation credential is incomplete.")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getExistingKey(), GCMParameterSpec(TAG_BITS, payload.copyOfRange(0, IV_BYTES)))
        cipher.updateAAD(associatedData())
        return String(cipher.doFinal(payload.copyOfRange(IV_BYTES, payload.size)), StandardCharsets.UTF_8)
    }

    private fun getExistingKey(): SecretKey =
        loadKeyStore().getKey(KEY_ALIAS, null) as? SecretKey
            ?: throw GeneralSecurityException("Automation credential encryption key is unavailable.")

    private fun getOrCreateKey(): SecretKey {
        val store = loadKeyStore()
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        if (store.containsAlias(KEY_ALIAS)) throw GeneralSecurityException("Automation credential key is invalid.")
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE).apply {
            init(KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build())
        }.generateKey()
    }

    private fun loadKeyStore() = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
    private fun associatedData() = (appContext.packageName + "\u0000automation-device-token-v1").toByteArray(StandardCharsets.UTF_8)

    private companion object {
        val LOCK = Any()
        const val PREFERENCES = "irminsul_automation_connection"
        const val KEY_BASE_URL = "base_url"
        const val KEY_TOKEN = "device_token"
        const val KEY_ALIAS = "irminsul_automation_device_token_aes_gcm_v1"
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val PREFIX = "v1:"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        const val TAG_BYTES = TAG_BITS / 8
    }
}
