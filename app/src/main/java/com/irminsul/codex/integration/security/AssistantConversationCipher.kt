package com.irminsul.codex.integration.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.irminsul.codex.domain.assistant.StoredAssistantConversation
import com.irminsul.codex.domain.assistant.StoredAssistantMessage
import com.irminsul.codex.domain.assistant.StoredAssistantMessageRole
import com.irminsul.codex.domain.assistant.StoredAssistantMessageState
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts assistant conversation titles and message bodies with a dedicated
 * Android Keystore AES-GCM key. Record identifiers and ordering metadata remain
 * in Room; user-authored text and message state remain authenticated ciphertext.
 */
class AssistantConversationCipher(context: Context) {
    private val appContext = context.applicationContext

    fun encryptConversation(id: String, title: String, createdAt: Long): String =
        synchronized(KEYSTORE_LOCK) {
            require(id.isNotBlank() && title.isNotBlank() && createdAt > 0)
            encrypt(aad(CONVERSATION_TYPE, id), JSONObject().apply {
                put("version", PAYLOAD_VERSION)
                put("title", title)
                put("createdAt", createdAt)
            }.toString())
        }

    fun decryptConversation(id: String, ciphertext: String): DecryptedConversation =
        synchronized(KEYSTORE_LOCK) {
            val payload = JSONObject(decrypt(aad(CONVERSATION_TYPE, id), ciphertext))
            checkVersion(payload)
            DecryptedConversation(
                title = payload.getString("title"),
                createdAtEpochMillis = payload.getLong("createdAt")
            )
        }

    fun encryptMessage(
        conversationId: String,
        sequence: Int,
        message: StoredAssistantMessage
    ): String = synchronized(KEYSTORE_LOCK) {
            require(sequence > 0)
            encrypt(aad(MESSAGE_TYPE, message.id, conversationId, sequence.toString()), JSONObject().apply {
                put("version", PAYLOAD_VERSION)
                put("role", message.role.name)
                put("text", message.text)
                put("createdAt", message.createdAtEpochMillis)
                put("state", message.state.name)
            }.toString())
        }

    fun decryptMessage(
        conversationId: String,
        messageId: String,
        sequence: Int,
        ciphertext: String
    ): StoredAssistantMessage = synchronized(KEYSTORE_LOCK) {
        require(sequence > 0)
        val payload = JSONObject(
            decrypt(aad(MESSAGE_TYPE, messageId, conversationId, sequence.toString()), ciphertext)
        )
        checkVersion(payload)
        StoredAssistantMessage(
            id = messageId,
            role = enumValueOf<StoredAssistantMessageRole>(payload.getString("role")),
            text = payload.getString("text"),
            createdAtEpochMillis = payload.getLong("createdAt"),
            state = enumValueOf<StoredAssistantMessageState>(payload.getString("state"))
        )
    }

    private fun encrypt(associatedData: ByteArray, plainText: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        cipher.updateAAD(associatedData)
        return FORMAT_PREFIX + Base64.encodeToString(
            cipher.iv + cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8)),
            Base64.NO_WRAP
        )
    }

    private fun decrypt(associatedData: ByteArray, storedValue: String): String {
        if (!storedValue.startsWith(FORMAT_PREFIX)) {
            throw GeneralSecurityException("Unsupported conversation encryption format.")
        }
        val bytes = try {
            Base64.decode(storedValue.removePrefix(FORMAT_PREFIX), Base64.NO_WRAP)
        } catch (_: IllegalArgumentException) {
            throw GeneralSecurityException("Conversation ciphertext is malformed.")
        }
        if (bytes.size <= IV_LENGTH_BYTES + GCM_TAG_LENGTH_BYTES) {
            throw GeneralSecurityException("Conversation ciphertext is incomplete.")
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            getExistingKey(),
            GCMParameterSpec(GCM_TAG_LENGTH_BITS, bytes.copyOfRange(0, IV_LENGTH_BYTES))
        )
        cipher.updateAAD(associatedData)
        return String(
            cipher.doFinal(bytes.copyOfRange(IV_LENGTH_BYTES, bytes.size)),
            StandardCharsets.UTF_8
        )
    }

    private fun getExistingKey(): SecretKey =
        loadKeyStore().getKey(KEY_ALIAS, null) as? SecretKey
            ?: throw GeneralSecurityException("Irminsul conversation encryption key is unavailable.")

    private fun getOrCreateKey(): SecretKey {
        val store = loadKeyStore()
        val existing = store.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        if (store.containsAlias(KEY_ALIAS)) {
            throw GeneralSecurityException("Irminsul conversation encryption key is invalid.")
        }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE).apply {
            init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setKeySize(KEY_SIZE_BITS)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .build()
            )
        }.generateKey()
    }

    private fun loadKeyStore(): KeyStore =
        KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }

    private fun aad(vararg values: String): ByteArray =
        (listOf(appContext.packageName) + values)
            .joinToString(ASSOCIATED_DATA_SEPARATOR)
            .toByteArray(StandardCharsets.UTF_8)

    private fun checkVersion(payload: JSONObject) {
        if (payload.optInt("version") != PAYLOAD_VERSION) {
            throw GeneralSecurityException("Unsupported conversation payload version.")
        }
    }

    data class DecryptedConversation(
        val title: String,
        val createdAtEpochMillis: Long
    )

    companion object {
        const val KEY_ALIAS = "irminsul_assistant_conversations_aes_gcm_v1"
        private const val ANDROID_KEY_STORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val FORMAT_PREFIX = "v1:"
        private const val PAYLOAD_VERSION = 1
        private const val KEY_SIZE_BITS = 256
        private const val IV_LENGTH_BYTES = 12
        private const val GCM_TAG_LENGTH_BITS = 128
        private const val GCM_TAG_LENGTH_BYTES = GCM_TAG_LENGTH_BITS / 8
        private const val CONVERSATION_TYPE = "conversation"
        private const val MESSAGE_TYPE = "message"
        private const val ASSOCIATED_DATA_SEPARATOR = "\u0000"
        private val KEYSTORE_LOCK = Any()
    }
}
