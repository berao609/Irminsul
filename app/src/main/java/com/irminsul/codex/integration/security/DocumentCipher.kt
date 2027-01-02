package com.irminsul.codex.integration.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.irminsul.codex.domain.document.DocumentPassage
import com.irminsul.codex.domain.document.DocumentRecord
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts document title, MIME type, source URI, and every extracted passage.
 * Room retains only the opaque ID, import timestamp, and authenticated ciphertext.
 */
class DocumentCipher(context: Context) {
    private val appContext = context.applicationContext

    fun encrypt(document: DocumentRecord): String = synchronized(KEYSTORE_LOCK) {
        val payload = JSONObject().apply {
            put("payloadVersion", PAYLOAD_VERSION)
            put("id", document.id)
            put("title", document.title)
            put("mediaType", document.mediaType)
            put("sourceUri", document.sourceUri)
            put("importedAtEpochMillis", document.importedAtEpochMillis)
            put("originalByteCount", document.originalByteCount)
            put("passages", JSONArray().apply {
                document.passages.forEach { passage ->
                    put(JSONObject().apply {
                        put("ordinal", passage.ordinal)
                        put("text", passage.text)
                        passage.page?.let { put("page", it) }
                        passage.semanticRole?.let { put("semanticRole", it) }
                        passage.latex?.let { put("latex", it) }
                        passage.sourceSelector?.let { put("sourceSelector", it) }
                        passage.recognitionConfidence?.let { put("recognitionConfidence", it) }
                    })
                }
            })
            document.extractionState?.let { put("extractionState", it) }
            document.extractionHandler?.let { put("extractionHandler", it) }
            document.extractionVersion?.let { put("extractionVersion", it) }
            document.sourceRevision?.let { put("sourceRevision", it) }
            put("extractionWarnings", JSONArray().apply { document.extractionWarnings.forEach(::put) })
        }
        encryptPayload(document.id, payload.toString())
    }

    fun decrypt(id: String, importedAtEpochMillis: Long, encryptedPayload: String): DocumentRecord =
        synchronized(KEYSTORE_LOCK) {
            val payload = JSONObject(decryptPayload(id, encryptedPayload))
            val payloadVersion = payload.optInt("payloadVersion", 1)
            if (payloadVersion !in 1..PAYLOAD_VERSION || payload.getString("id") != id) {
                throw GeneralSecurityException("Document payload metadata is invalid.")
            }
            val passages = payload.getJSONArray("passages")
            val document = DocumentRecord(
                id = id,
                title = payload.getString("title"),
                mediaType = payload.getString("mediaType"),
                sourceUri = payload.getString("sourceUri"),
                importedAtEpochMillis = payload.getLong("importedAtEpochMillis"),
                originalByteCount = payload.getInt("originalByteCount"),
                passages = (0 until passages.length()).map { index ->
                    val item = passages.getJSONObject(index)
                    DocumentPassage(
                        ordinal = item.getInt("ordinal"),
                        text = item.getString("text"),
                        page = if (item.has("page")) item.optInt("page").takeIf { it > 0 } else null,
                        semanticRole = item.optString("semanticRole").takeIf { it.isNotBlank() },
                        latex = item.optString("latex").takeIf { it.isNotBlank() },
                        recognitionConfidence = if (item.has("recognitionConfidence")) item.optDouble("recognitionConfidence", Double.NaN).takeIf { it.isFinite() && it in 0.0..1.0 } else null,
                        sourceSelector = item.optString("sourceSelector")
                            .takeIf { it.isNotBlank() && it.length <= DocumentPassage.MAX_SOURCE_SELECTOR_CHARACTERS &&
                                it.none(Char::isISOControl) }
                    )
                },
                extractionState = payload.optString("extractionState").takeIf { it.isNotBlank() },
                extractionHandler = payload.optString("extractionHandler").takeIf { it.isNotBlank() },
                extractionVersion = payload.optString("extractionVersion").takeIf { it.isNotBlank() },
                sourceRevision = payload.optString("sourceRevision").takeIf { it.isNotBlank() },
                extractionWarnings = payload.optJSONArray("extractionWarnings")?.let { values ->
                    (0 until values.length()).map { values.getString(it) }
                } ?: emptyList()
            )
            if (document.importedAtEpochMillis != importedAtEpochMillis) {
                throw GeneralSecurityException("Document metadata does not match its encrypted payload.")
            }
            document
        }

    private fun encryptPayload(id: String, plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        cipher.updateAAD(associatedData(id))
        val encrypted = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        return FORMAT_PREFIX + Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)
    }

    private fun decryptPayload(id: String, stored: String): String {
        if (!stored.startsWith(FORMAT_PREFIX)) {
            throw GeneralSecurityException("Unsupported document encryption format.")
        }
        val bytes = try {
            Base64.decode(stored.removePrefix(FORMAT_PREFIX), Base64.NO_WRAP)
        } catch (_: IllegalArgumentException) {
            throw GeneralSecurityException("Document ciphertext is malformed.")
        }
        if (bytes.size <= IV_LENGTH_BYTES + GCM_TAG_LENGTH_BYTES) {
            throw GeneralSecurityException("Document ciphertext is incomplete.")
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            getExistingKey(),
            GCMParameterSpec(GCM_TAG_LENGTH_BITS, bytes.copyOfRange(0, IV_LENGTH_BYTES))
        )
        cipher.updateAAD(associatedData(id))
        return String(cipher.doFinal(bytes.copyOfRange(IV_LENGTH_BYTES, bytes.size)), StandardCharsets.UTF_8)
    }

    private fun associatedData(id: String) =
        listOf(appContext.packageName, PAYLOAD_TYPE, id)
            .joinToString("\u0000")
            .toByteArray(StandardCharsets.UTF_8)

    private fun loadKeyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }

    private fun getExistingKey(): SecretKey =
        loadKeyStore().getKey(KEY_ALIAS, null) as? SecretKey
            ?: throw GeneralSecurityException("Irminsul document encryption key is unavailable.")

    private fun getOrCreateKey(): SecretKey {
        val store = loadKeyStore()
        val existing = store.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        if (store.containsAlias(KEY_ALIAS)) {
            throw GeneralSecurityException("Irminsul document encryption key is invalid.")
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    companion object {
        const val KEY_ALIAS = "irminsul_documents_aes_gcm_v1"
        private const val ANDROID_KEY_STORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val FORMAT_PREFIX = "v1:"
        private const val PAYLOAD_VERSION = 4
        private const val PAYLOAD_TYPE = "document"
        private const val IV_LENGTH_BYTES = 12
        private const val GCM_TAG_LENGTH_BITS = 128
        private const val GCM_TAG_LENGTH_BYTES = GCM_TAG_LENGTH_BITS / 8
        private val KEYSTORE_LOCK = Any()
    }
}
