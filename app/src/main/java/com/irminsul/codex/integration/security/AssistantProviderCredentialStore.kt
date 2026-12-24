package com.irminsul.codex.integration.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores provider API keys as authenticated ciphertext in a dedicated preferences file.
 *
 * Each provider has an independent Android Keystore AES-256 key. Provider IDs are
 * canonical identifiers, not display names or URLs. No migration from general app
 * preferences is performed.
 *
 * All public methods perform blocking disk/Keystore work and must be called from
 * Dispatchers.IO. Keystore and preference operations are serialized.
 */
class AssistantProviderCredentialStore(context: Context) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE
    )

    fun getCredentialGenerationReference(providerId: String): String? = synchronized(KEYSTORE_LOCK) {
        generationReferenceLocked(providerId)
    }

    /** Resolves the key and its generation atomically, preventing rotation races. */
    fun getCredentialSnapshot(providerId: String): Pair<String, String>? = synchronized(KEYSTORE_LOCK) {
        val storedValue = preferences.getString(preferenceKey(providerId), null) ?: return@synchronized null
        val generation = generationReferenceLocked(providerId) ?: return@synchronized null
        decrypt(providerId, storedValue) to generation
    }

    private fun generationReferenceLocked(providerId: String): String? {
        val preferenceKey = preferenceKey(providerId)
        if (!preferences.contains(preferenceKey)) return null
        val generationKey = generationPreferenceKey(providerId)
        val existing = preferences.getString(generationKey, null)
        if (existing != null) {
            if (!GENERATION_PATTERN.matches(existing)) {
                throw GeneralSecurityException("Assistant credential generation metadata is malformed.")
            }
            return existing
        }
        // Existing encrypted credentials predate generation metadata. Bind them once;
        // subsequent rotations always replace this opaque reference.
        val generated = UUID.randomUUID().toString()
        check(preferences.edit().putString(generationKey, generated).commit()) {
            "Could not persist assistant credential generation metadata."
        }
        return generated
    }

    fun getApiKey(providerId: String): String? = synchronized(KEYSTORE_LOCK) {
        val preferenceKey = preferenceKey(providerId)
        val storedValue = preferences.getString(preferenceKey, null) ?: return@synchronized null
        decrypt(providerId, storedValue)
    }

    fun saveApiKey(providerId: String, apiKey: String) = synchronized(KEYSTORE_LOCK) {
        val preferenceKey = preferenceKey(providerId)
        require(apiKey.isNotBlank()) { "API key must not be blank." }
        val encrypted = encrypt(providerId, apiKey)
        val generation = UUID.randomUUID().toString()
        check(preferences.edit()
            .putString(preferenceKey, encrypted)
            .putString(generationPreferenceKey(providerId), generation)
            .commit()) {
            "Could not durably save assistant provider credentials."
        }
    }

    fun clearApiKey(providerId: String) = synchronized(KEYSTORE_LOCK) {
        val preferenceKey = preferenceKey(providerId)
        check(preferences.edit()
            .remove(preferenceKey)
            .remove(generationPreferenceKey(providerId))
            .commit()) {
            "Could not clear assistant provider credentials."
        }

        val keyStore = loadKeyStore()
        val alias = keyAlias(providerId)
        if (keyStore.containsAlias(alias)) {
            keyStore.deleteEntry(alias)
        }
    }

    private fun preferenceKey(providerId: String): String {
        validateProviderId(providerId)
        return CREDENTIAL_KEY_PREFIX + providerId
    }

    private fun encrypt(providerId: String, plainText: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey(providerId))
        cipher.updateAAD(associatedData(providerId))
        val encrypted = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
        return FORMAT_PREFIX + Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)
    }

    private fun decrypt(providerId: String, storedValue: String): String {
        if (!storedValue.startsWith(FORMAT_PREFIX)) {
            throw GeneralSecurityException("Unsupported assistant credential format.")
        }

        val payload = try {
            Base64.decode(storedValue.removePrefix(FORMAT_PREFIX), Base64.NO_WRAP)
        } catch (_: IllegalArgumentException) {
            throw GeneralSecurityException("Assistant credential payload is malformed.")
        }
        if (payload.size <= IV_LENGTH_BYTES + GCM_TAG_LENGTH_BYTES) {
            throw GeneralSecurityException("Assistant credential payload is incomplete.")
        }

        val iv = payload.copyOfRange(0, IV_LENGTH_BYTES)
        val encrypted = payload.copyOfRange(IV_LENGTH_BYTES, payload.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            getExistingKey(providerId),
            GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
        )
        cipher.updateAAD(associatedData(providerId))
        return String(cipher.doFinal(encrypted), StandardCharsets.UTF_8)
    }

    private fun getExistingKey(providerId: String): SecretKey {
        val keyStore = loadKeyStore()
        return keyStore.getKey(keyAlias(providerId), null) as? SecretKey
            ?: throw GeneralSecurityException("Assistant provider encryption key is unavailable.")
    }

    private fun getOrCreateKey(providerId: String): SecretKey {
        val keyStore = loadKeyStore()
        val alias = keyAlias(providerId)
        val existingKey = keyStore.getKey(alias, null) as? SecretKey
        if (existingKey != null) return existingKey
        if (keyStore.containsAlias(alias)) {
            throw GeneralSecurityException("Assistant provider encryption key is invalid.")
        }

        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEY_STORE
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setKeySize(KEY_SIZE_BITS)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun associatedData(providerId: String): ByteArray =
        (appContext.packageName + ASSOCIATED_DATA_SEPARATOR + providerId)
            .toByteArray(StandardCharsets.UTF_8)

    private fun keyAlias(providerId: String): String =
        KEY_ALIAS_PREFIX + providerId

    private fun generationPreferenceKey(providerId: String): String =
        GENERATION_KEY_PREFIX + providerId

    private fun validateProviderId(providerId: String) {
        require(PROVIDER_ID_PATTERN.matches(providerId)) {
            "Provider ID must be a canonical lowercase identifier."
        }
    }

    private fun loadKeyStore(): KeyStore =
        KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }

    private companion object {
        val KEYSTORE_LOCK = Any()
        const val PREFERENCES_NAME = "irminsul_assistant_provider_credentials"
        const val CREDENTIAL_KEY_PREFIX = "provider_api_key:"
        const val GENERATION_KEY_PREFIX = "provider_credential_generation:"
        const val KEY_ALIAS_PREFIX = "irminsul_assistant_api_key_aes_gcm_v1_"
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val FORMAT_PREFIX = "v1:"
        const val IV_LENGTH_BYTES = 12
        const val GCM_TAG_LENGTH_BITS = 128
        const val GCM_TAG_LENGTH_BYTES = GCM_TAG_LENGTH_BITS / 8
        const val KEY_SIZE_BITS = 256
        const val ASSOCIATED_DATA_SEPARATOR = "\u0000"
        val PROVIDER_ID_PATTERN = Regex("[a-z][a-z0-9_-]{0,47}")
        private val GENERATION_PATTERN = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    }
}
