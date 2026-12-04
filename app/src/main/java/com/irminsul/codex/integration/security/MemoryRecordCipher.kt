package com.irminsul.codex.integration.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.irminsul.codex.data.memory.MemoryRecordEntity
import com.irminsul.codex.data.memory.MemoryRecordWithRevisions
import com.irminsul.codex.data.memory.MemoryRevisionEntity
import com.irminsul.codex.domain.memory.MemoryCategory
import com.irminsul.codex.domain.memory.MemoryProvenance
import com.irminsul.codex.domain.memory.MemoryRecord
import com.irminsul.codex.domain.memory.MemoryRevision
import com.irminsul.codex.domain.memory.MemorySourceType
import com.irminsul.codex.domain.memory.MemoryStatus
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts complete memory payloads with an Android Keystore AES-GCM key.
 *
 * Only opaque record IDs, update timestamps, and revision numbers remain as
 * Room metadata. Content and provenance stay inside authenticated ciphertext.
 * Calls perform blocking Keystore and crypto work; repositories must use IO.
 */
class MemoryRecordCipher(context: Context) {
    private val appContext = context.applicationContext

    fun encryptRecord(record: MemoryRecord): String = synchronized(KEYSTORE_LOCK) {
        encrypt(
            associatedData(record.id, RECORD_PAYLOAD),
            record.toPayload().toString()
        )
    }

    fun encryptRevision(recordId: String, revision: MemoryRevision): String =
        synchronized(KEYSTORE_LOCK) {
            encrypt(
                associatedData(recordId, revisionPayload(revision.revision)),
                revision.toPayload().toString()
            )
        }

    fun decrypt(record: MemoryRecordWithRevisions): MemoryRecord =
        synchronized(KEYSTORE_LOCK) {
            val payload = JSONObject(
                decrypt(
                    associatedData(record.record.id, RECORD_PAYLOAD),
                    record.record.encryptedPayload
                )
            )
            checkPayloadVersion(payload)
            val revisions = record.revisions
                .sortedBy { it.revision }
                .map { revision ->
                    decryptRevision(record.record.id, revision)
                }
            val updatedAt = payload.getLong("updatedAtEpochMillis")
            if (updatedAt != record.record.updatedAtEpochMillis) {
                throw GeneralSecurityException("Memory record metadata does not match its encrypted payload.")
            }

            MemoryRecord(
                id = record.record.id,
                schemaVersion = payload.getInt("schemaVersion"),
                category = enumValueOf<MemoryCategory>(payload.getString("category")),
                content = payload.getString("content"),
                createdAtEpochMillis = payload.getLong("createdAtEpochMillis"),
                updatedAtEpochMillis = updatedAt,
                provenance = payload.getJSONObject("provenance").toProvenance(),
                status = enumValueOf<MemoryStatus>(payload.getString("status")),
                supersedesRecordId = payload.nullableString("supersedesRecordId"),
                revisions = revisions
            )
        }

    fun decryptRevision(recordId: String, revision: MemoryRevisionEntity): MemoryRevision =
        synchronized(KEYSTORE_LOCK) {
            if (revision.recordId != recordId) {
                throw GeneralSecurityException("Memory revision belongs to a different record.")
            }
            val payload = JSONObject(
                decrypt(
                    associatedData(recordId, revisionPayload(revision.revision)),
                    revision.encryptedPayload
                )
            )
            checkPayloadVersion(payload)
            val decryptedRevision = MemoryRevision(
                revision = payload.getInt("revision"),
                content = payload.getString("content"),
                recordedAtEpochMillis = payload.getLong("recordedAtEpochMillis"),
                provenance = payload.getJSONObject("provenance").toProvenance()
            )
            if (decryptedRevision.revision != revision.revision) {
                throw GeneralSecurityException("Memory revision metadata does not match its encrypted payload.")
            }
            decryptedRevision
        }

    private fun encrypt(associatedData: ByteArray, plainText: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        cipher.updateAAD(associatedData)
        val encrypted = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
        return FORMAT_PREFIX + Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)
    }

    private fun decrypt(associatedData: ByteArray, storedValue: String): String {
        if (!storedValue.startsWith(FORMAT_PREFIX)) {
            throw GeneralSecurityException("Unsupported memory encryption format.")
        }
        val payload = try {
            Base64.decode(storedValue.removePrefix(FORMAT_PREFIX), Base64.NO_WRAP)
        } catch (_: IllegalArgumentException) {
            throw GeneralSecurityException("Memory ciphertext is malformed.")
        }
        if (payload.size <= IV_LENGTH_BYTES + GCM_TAG_LENGTH_BYTES) {
            throw GeneralSecurityException("Memory ciphertext is incomplete.")
        }

        val iv = payload.copyOfRange(0, IV_LENGTH_BYTES)
        val encrypted = payload.copyOfRange(IV_LENGTH_BYTES, payload.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            getExistingKey(),
            GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
        )
        cipher.updateAAD(associatedData)
        return String(cipher.doFinal(encrypted), StandardCharsets.UTF_8)
    }

    private fun getExistingKey(): SecretKey {
        val keyStore = loadKeyStore()
        return keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            ?: throw GeneralSecurityException("Irminsul memory encryption key is unavailable.")
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = loadKeyStore()
        val existingKey = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existingKey != null) return existingKey
        if (keyStore.containsAlias(KEY_ALIAS)) {
            throw GeneralSecurityException("Irminsul memory encryption key is invalid.")
        }

        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEY_STORE
        )
        generator.init(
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
        return generator.generateKey()
    }

    private fun associatedData(recordId: String, payloadType: String): ByteArray =
        listOf(appContext.packageName, payloadType, recordId)
            .joinToString(ASSOCIATED_DATA_SEPARATOR)
            .toByteArray(StandardCharsets.UTF_8)

    private fun revisionPayload(revision: Int) = "revision:$revision"

    private fun loadKeyStore(): KeyStore =
        KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }

    private fun checkPayloadVersion(payload: JSONObject) {
        if (payload.optInt("payloadVersion") != PAYLOAD_VERSION) {
            throw GeneralSecurityException("Unsupported memory payload version.")
        }
    }

    private fun MemoryRecord.toPayload() = JSONObject().apply {
        put("payloadVersion", PAYLOAD_VERSION)
        put("schemaVersion", schemaVersion)
        put("category", category.name)
        put("content", content)
        put("createdAtEpochMillis", createdAtEpochMillis)
        put("updatedAtEpochMillis", updatedAtEpochMillis)
        put("provenance", provenance.toPayload())
        put("status", status.name)
        put("supersedesRecordId", supersedesRecordId ?: JSONObject.NULL)
    }

    private fun MemoryRevision.toPayload() = JSONObject().apply {
        put("payloadVersion", PAYLOAD_VERSION)
        put("revision", revision)
        put("content", content)
        put("recordedAtEpochMillis", recordedAtEpochMillis)
        put("provenance", provenance.toPayload())
    }

    private fun MemoryProvenance.toPayload() = JSONObject().apply {
        put("sourceType", sourceType.name)
        put("sourceId", sourceId ?: JSONObject.NULL)
        put("capturedAtEpochMillis", capturedAtEpochMillis)
        put("effectiveAtEpochMillis", effectiveAtEpochMillis ?: JSONObject.NULL)
        put("confidence", confidence ?: JSONObject.NULL)
    }

    private fun JSONObject.toProvenance() = MemoryProvenance(
        sourceType = enumValueOf<MemorySourceType>(getString("sourceType")),
        sourceId = nullableString("sourceId"),
        capturedAtEpochMillis = getLong("capturedAtEpochMillis"),
        effectiveAtEpochMillis = nullableLong("effectiveAtEpochMillis"),
        confidence = nullableDouble("confidence")?.toFloat()
    )

    private fun JSONObject.nullableString(name: String): String? =
        if (isNull(name)) null else getString(name)

    private fun JSONObject.nullableLong(name: String): Long? =
        if (isNull(name)) null else getLong(name)

    private fun JSONObject.nullableDouble(name: String): Double? =
        if (isNull(name)) null else getDouble(name)

    companion object {
        const val KEY_ALIAS = "irminsul_memory_records_aes_gcm_v1"
        private const val ANDROID_KEY_STORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val FORMAT_PREFIX = "v1:"
        private const val PAYLOAD_VERSION = 1
        private const val IV_LENGTH_BYTES = 12
        private const val GCM_TAG_LENGTH_BITS = 128
        private const val GCM_TAG_LENGTH_BYTES = GCM_TAG_LENGTH_BITS / 8
        private const val KEY_SIZE_BITS = 256
        private const val RECORD_PAYLOAD = "record"
        private const val ASSOCIATED_DATA_SEPARATOR = "\u0000"
        private val KEYSTORE_LOCK = Any()
    }
}
