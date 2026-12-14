package com.irminsul.codex.integration.assistant

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.irminsul.codex.domain.assistant.AssistantMcpCredentialStore
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores MCP bearer tokens as AES-GCM ciphertext in app-private preferences.
 * The key is non-exportable Android Keystore material. The reference and package
 * name are authenticated as AAD so ciphertext cannot be moved between credentials.
 */
class AndroidAssistantMcpCredentialStore(context: Context) : AssistantMcpCredentialStore {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    override fun save(reference: String, bearerToken: String) = synchronized(LOCK) {
        require(reference.matches(REFERENCE_PATTERN))
        require(bearerToken.isNotBlank() && bearerToken.length <= MAX_TOKEN_CHARS)
        require(bearerToken.none(Char::isISOControl))
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        cipher.updateAAD(aad(reference))
        val ciphertext = cipher.iv + cipher.doFinal(bearerToken.toByteArray(StandardCharsets.UTF_8))
        check(preferences.edit().putString(key(reference), Base64.encodeToString(ciphertext, Base64.NO_WRAP)).commit()) {
            "MCP credential could not be saved."
        }
    }

    override fun resolve(reference: String): String? = synchronized(LOCK) {
        require(reference.matches(REFERENCE_PATTERN))
        val encoded = preferences.getString(key(reference), null) ?: return@synchronized null
        val bytes = try { Base64.decode(encoded, Base64.NO_WRAP) }
        catch (_: IllegalArgumentException) { throw GeneralSecurityException("Stored MCP credential is malformed.") }
        if (bytes.size <= IV_BYTES + TAG_BYTES) throw GeneralSecurityException("Stored MCP credential is incomplete.")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getExistingKey(), GCMParameterSpec(TAG_BITS, bytes.copyOfRange(0, IV_BYTES)))
        cipher.updateAAD(aad(reference))
        String(cipher.doFinal(bytes.copyOfRange(IV_BYTES, bytes.size)), StandardCharsets.UTF_8)
    }

    override fun hasCredential(reference: String): Boolean = synchronized(LOCK) {
        require(reference.matches(REFERENCE_PATTERN))
        preferences.contains(key(reference))
    }

    override fun delete(reference: String) = synchronized(LOCK) {
        require(reference.matches(REFERENCE_PATTERN))
        check(preferences.edit().remove(key(reference)).commit()) { "MCP credential could not be removed." }
    }

    private fun key(reference: String) = "credential_" + Base64.encodeToString(
        reference.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP or Base64.URL_SAFE or Base64.NO_PADDING
    )

    private fun aad(reference: String) =
        "${appContext.packageName}\u0000mcp-bearer\u0000$reference".toByteArray(StandardCharsets.UTF_8)

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun getExistingKey(): SecretKey =
        keyStore().getKey(KEY_ALIAS, null) as? SecretKey
            ?: throw GeneralSecurityException("MCP credential encryption key is unavailable.")

    private fun getOrCreateKey(): SecretKey {
        val store = keyStore()
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        if (store.containsAlias(KEY_ALIAS)) throw GeneralSecurityException("MCP credential encryption key is invalid.")
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build())
        }.generateKey()
    }

    companion object {
        private const val PREFERENCES = "irminsul_mcp_credentials"
        private const val KEY_ALIAS = "irminsul_mcp_credentials_aes_gcm_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_BYTES = 12
        private const val TAG_BITS = 128
        private const val TAG_BYTES = TAG_BITS / 8
        private const val MAX_TOKEN_CHARS = 8_192
        private val REFERENCE_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}")
        private val LOCK = Any()
    }
}
