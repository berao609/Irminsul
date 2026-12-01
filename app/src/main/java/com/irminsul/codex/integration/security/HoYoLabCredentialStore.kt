package com.irminsul.codex.integration.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.irminsul.codex.domain.repository.CredentialStore
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores the HoYoLAB session cookie as authenticated ciphertext in a dedicated
 * preferences file. Existing encrypted and plaintext values in irminsul_prefs
 * are migrated without replacing a missing or invalid decryption key.
 *
 * All public methods perform blocking disk/Keystore work and must be called
 * from Dispatchers.IO. Keystore and migration operations are serialized.
 */
class HoYoLabCredentialStore(context: Context) : CredentialStore {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE
    )
    private val legacyPreferences = appContext.getSharedPreferences(
        LEGACY_PREFERENCES_NAME,
        Context.MODE_PRIVATE
    )

    override fun getCookie(): String? = synchronized(KEYSTORE_LOCK) {
        preferences.getString(ENCRYPTED_COOKIE_KEY, null)?.let(::decrypt)?.let { return@synchronized it }

        val legacyEncrypted = legacyPreferences.getString(ENCRYPTED_COOKIE_KEY, null)
        if (legacyEncrypted != null) {
            // Existing ciphertext must be decrypted with its existing key before
            // migration. A missing/invalid key is an explicit failure.
            val cookie = decrypt(legacyEncrypted)
            persistEncrypted(legacyEncrypted)
            check(legacyPreferences.edit()
                .remove(ENCRYPTED_COOKIE_KEY)
                .remove(LEGACY_COOKIE_KEY)
                .commit()) { "Could not finish migrating saved HoYoLAB credentials." }
            return@synchronized cookie
        }

        val legacyCookie = legacyPreferences.getString(LEGACY_COOKIE_KEY, null)
            ?: return@synchronized null
        if (legacyCookie.isBlank()) {
            check(legacyPreferences.edit().remove(LEGACY_COOKIE_KEY).commit()) {
                "Could not clear the empty legacy HoYoLAB credential."
            }
            return@synchronized null
        }

        val encrypted = encrypt(legacyCookie)
        persistEncrypted(encrypted)
        check(legacyPreferences.edit().remove(LEGACY_COOKIE_KEY).commit()) {
            "Could not finish migrating saved HoYoLAB credentials."
        }
        legacyCookie
    }

    override fun saveCookie(cookie: String) = synchronized(KEYSTORE_LOCK) {
        if (cookie.isBlank()) {
            clearCookie()
            return@synchronized
        }
        persistEncrypted(encrypt(cookie))
    }

    override fun clearCookie() = synchronized(KEYSTORE_LOCK) {
        check(preferences.edit()
            .remove(ENCRYPTED_COOKIE_KEY)
            .commit()) { "Could not clear saved HoYoLAB credentials." }
        check(legacyPreferences.edit()
            .remove(ENCRYPTED_COOKIE_KEY)
            .remove(LEGACY_COOKIE_KEY)
            .commit()) { "Could not clear legacy HoYoLAB credentials." }

        val keyStore = loadKeyStore()
        if (keyStore.containsAlias(KEY_ALIAS)) {
            keyStore.deleteEntry(KEY_ALIAS)
        }
    }

    private fun persistEncrypted(value: String) {
        check(preferences.edit().putString(ENCRYPTED_COOKIE_KEY, value).commit()) {
            "Could not durably save HoYoLAB credentials."
        }
    }

    private fun encrypt(plainText: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        cipher.updateAAD(appContext.packageName.toByteArray(StandardCharsets.UTF_8))
        val encrypted = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
        return FORMAT_PREFIX + Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)
    }

    private fun decrypt(storedValue: String): String {
        if (!storedValue.startsWith(FORMAT_PREFIX)) {
            throw GeneralSecurityException("Unsupported encrypted credential format")
        }
        val payload = Base64.decode(storedValue.removePrefix(FORMAT_PREFIX), Base64.NO_WRAP)
        if (payload.size <= IV_LENGTH_BYTES + GCM_TAG_LENGTH_BITS / 8) {
            throw GeneralSecurityException("Encrypted credential payload is incomplete")
        }
        val iv = payload.copyOfRange(0, IV_LENGTH_BYTES)
        val encrypted = payload.copyOfRange(IV_LENGTH_BYTES, payload.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            getExistingKey(),
            GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
        )
        cipher.updateAAD(appContext.packageName.toByteArray(StandardCharsets.UTF_8))
        return String(cipher.doFinal(encrypted), StandardCharsets.UTF_8)
    }

    private fun getExistingKey(): SecretKey {
        val keyStore = loadKeyStore()
        return keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            ?: throw GeneralSecurityException("HoYoLAB credential encryption key is unavailable.")
    }

    private fun getOrCreateKey(): SecretKey {
        getExistingKeyOrNull()?.let { return it }
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEY_STORE
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun getExistingKeyOrNull(): SecretKey? =
        loadKeyStore().getKey(KEY_ALIAS, null) as? SecretKey

    private fun loadKeyStore(): KeyStore =
        KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }

    private companion object {
        val KEYSTORE_LOCK = Any()
        const val PREFERENCES_NAME = "irminsul_hoyolab_credentials"
        const val LEGACY_PREFERENCES_NAME = "irminsul_prefs"
        const val LEGACY_COOKIE_KEY = "cookie"
        const val ENCRYPTED_COOKIE_KEY = "cookie_encrypted"
        const val KEY_ALIAS = "irminsul_hoyolab_cookie_aes_gcm_v1"
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val FORMAT_PREFIX = "v1:"
        const val IV_LENGTH_BYTES = 12
        const val GCM_TAG_LENGTH_BITS = 128
    }
}
