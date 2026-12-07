package com.irminsul.codex.integration.memory

import com.irminsul.codex.domain.memory.MemoryCategory
import com.irminsul.codex.domain.memory.MemoryProvenance
import com.irminsul.codex.domain.memory.MemoryRecord
import com.irminsul.codex.domain.memory.MemoryRevision
import com.irminsul.codex.domain.memory.MemorySourceType
import com.irminsul.codex.domain.memory.MemoryStatus
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Versioned, device-independent encrypted archive format for user-owned memory.
 *
 * The archive is encrypted as one authenticated AES-GCM payload. Its salt and
 * nonce are public envelope metadata; record content, provenance, and revision
 * history are never written in plaintext. The recovery key is supplied by the
 * user and is not retained by this codec.
 */
class MemoryArchiveCodec(
    private val random: SecureRandom = SecureRandom()
) {
    fun encode(
        records: List<MemoryRecord>,
        recoveryKey: CharArray,
        createdAtEpochMillis: Long
    ): ByteArray {
        requireRecoveryKey(recoveryKey)
        require(createdAtEpochMillis >= 0) { "Archive time must be a non-negative epoch timestamp." }
        require(records.size <= MAX_RECORDS) { "The archive contains too many records." }
        if (records.any { it.revisions.size !in 1..MAX_REVISIONS_PER_RECORD }) {
            throw MemoryArchiveException("A memory record has an unsupported revision count.")
        }
        require(records.map { it.id }.distinct().size == records.size) {
            "The archive contains duplicate memory IDs."
        }

        val plainText = serializeRecords(records).toByteArray(StandardCharsets.UTF_8)
        if (plainText.size > MAX_PLAINTEXT_BYTES) {
            throw MemoryArchiveException("The memory archive exceeds the supported size.")
        }

        val salt = ByteArray(SALT_LENGTH_BYTES).also(random::nextBytes)
        val nonce = ByteArray(NONCE_LENGTH_BYTES).also(random::nextBytes)
        val key = deriveKey(recoveryKey, salt)
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_LENGTH_BITS, nonce))
            cipher.updateAAD(associatedData(createdAtEpochMillis))
            val ciphertext = cipher.doFinal(plainText)
            val envelope = JSONObject().apply {
                put("format", FORMAT_ID)
                put("formatVersion", FORMAT_VERSION)
                put("createdAtEpochMillis", createdAtEpochMillis)
                put("kdf", KDF_ID)
                put("kdfIterations", KDF_ITERATIONS)
                put("salt", encodeBase64(salt))
                put("cipher", CIPHER_ID)
                put("nonce", encodeBase64(nonce))
                put("ciphertext", encodeBase64(ciphertext))
            }.toString().toByteArray(StandardCharsets.UTF_8)
            if (envelope.size > MAX_ARCHIVE_BYTES) {
                throw MemoryArchiveException("The encrypted archive exceeds the supported size.")
            }
            envelope
        } catch (error: GeneralSecurityException) {
            throw MemoryArchiveException("Could not encrypt the memory archive.", error)
        } finally {
            plainText.fill(0)
        }
    }

    fun decode(archive: ByteArray, recoveryKey: CharArray): List<MemoryRecord> {
        requireRecoveryKey(recoveryKey)
        if (archive.isEmpty() || archive.size > MAX_ARCHIVE_BYTES) {
            throw MemoryArchiveException("The archive is empty or exceeds the supported size.")
        }
        val envelope = try {
            JSONObject(String(archive, StandardCharsets.UTF_8))
        } catch (error: JSONException) {
            throw MemoryArchiveException("The memory archive is malformed.", error)
        }
        return try {
            if (envelope.getString("format") != FORMAT_ID ||
                envelope.getInt("formatVersion") != FORMAT_VERSION ||
                envelope.getString("kdf") != KDF_ID ||
                envelope.getInt("kdfIterations") != KDF_ITERATIONS ||
                envelope.getString("cipher") != CIPHER_ID
            ) {
                throw MemoryArchiveException("This memory archive format is not supported.")
            }
            val createdAt = envelope.getLong("createdAtEpochMillis")
            if (createdAt < 0) throw MemoryArchiveException("The archive timestamp is invalid.")
            val salt = decodeBase64(envelope.getString("salt"), SALT_LENGTH_BYTES)
            val nonce = decodeBase64(envelope.getString("nonce"), NONCE_LENGTH_BYTES)
            val ciphertext = decodeBase64(envelope.getString("ciphertext"), minimumBytes = TAG_LENGTH_BYTES + 1)
            val key = deriveKey(recoveryKey, salt)
            val plainText = try {
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_LENGTH_BITS, nonce))
                cipher.updateAAD(associatedData(createdAt))
                cipher.doFinal(ciphertext)
            } catch (error: AEADBadTagException) {
                throw MemoryArchiveException("The recovery key is incorrect or the archive was changed.", error)
            } catch (error: GeneralSecurityException) {
                throw MemoryArchiveException("The memory archive could not be authenticated.", error)
            }
            try {
                if (plainText.size > MAX_PLAINTEXT_BYTES) {
                    throw MemoryArchiveException("The decrypted archive exceeds the supported size.")
                }
                deserializeRecords(String(plainText, StandardCharsets.UTF_8))
            } finally {
                plainText.fill(0)
            }
        } catch (error: MemoryArchiveException) {
            throw error
        } catch (error: Exception) {
            throw MemoryArchiveException("The authenticated memory archive contains invalid data.", error)
        }
    }

    private fun serializeRecords(records: List<MemoryRecord>): String =
        JSONObject().apply {
            put("payloadVersion", PAYLOAD_VERSION)
            put("records", JSONArray().apply {
                records.sortedBy { it.id }.forEach { record ->
                    put(record.toJson())
                }
            })
        }.toString()

    private fun deserializeRecords(serialized: String): List<MemoryRecord> {
        val payload = JSONObject(serialized)
        if (payload.getInt("payloadVersion") != PAYLOAD_VERSION) {
            throw MemoryArchiveException("The memory archive payload version is not supported.")
        }
        val array = payload.getJSONArray("records")
        if (array.length() > MAX_RECORDS) {
            throw MemoryArchiveException("The archive contains too many records.")
        }
        val records = (0 until array.length()).map { index ->
            array.getJSONObject(index).toRecord()
        }
        if (records.map { it.id }.distinct().size != records.size) {
            throw MemoryArchiveException("The archive contains duplicate memory IDs.")
        }
        return records
    }

    private fun MemoryRecord.toJson() = JSONObject().apply {
        put("id", id)
        put("schemaVersion", schemaVersion)
        put("category", category.name)
        put("content", content)
        put("createdAtEpochMillis", createdAtEpochMillis)
        put("updatedAtEpochMillis", updatedAtEpochMillis)
        put("provenance", provenance.toJson())
        put("status", status.name)
        put("supersedesRecordId", supersedesRecordId ?: JSONObject.NULL)
        put("revisions", JSONArray().apply { revisions.forEach { put(it.toJson()) } })
    }

    private fun JSONObject.toRecord(): MemoryRecord {
        val revisionArray = getJSONArray("revisions")
        if (revisionArray.length() !in 1..MAX_REVISIONS_PER_RECORD) {
            throw MemoryArchiveException("A memory record has an invalid revision count.")
        }
        return MemoryRecord(
            id = getString("id"),
            schemaVersion = getInt("schemaVersion"),
            category = enumValueOf<MemoryCategory>(getString("category")),
            content = getString("content"),
            createdAtEpochMillis = getLong("createdAtEpochMillis"),
            updatedAtEpochMillis = getLong("updatedAtEpochMillis"),
            provenance = getJSONObject("provenance").toProvenance(),
            status = enumValueOf<MemoryStatus>(getString("status")),
            supersedesRecordId = nullableString("supersedesRecordId"),
            revisions = (0 until revisionArray.length()).map { revisionArray.getJSONObject(it).toRevision() }
        )
    }

    private fun MemoryRevision.toJson() = JSONObject().apply {
        put("revision", revision)
        put("content", content)
        put("recordedAtEpochMillis", recordedAtEpochMillis)
        put("provenance", provenance.toJson())
    }

    private fun JSONObject.toRevision() = MemoryRevision(
        revision = getInt("revision"),
        content = getString("content"),
        recordedAtEpochMillis = getLong("recordedAtEpochMillis"),
        provenance = getJSONObject("provenance").toProvenance()
    )

    private fun MemoryProvenance.toJson() = JSONObject().apply {
        put("sourceType", sourceType.name)
        put("sourceId", sourceId ?: JSONObject.NULL)
        put("capturedAtEpochMillis", capturedAtEpochMillis)
        put("effectiveAtEpochMillis", effectiveAtEpochMillis ?: JSONObject.NULL)
        put("confidence", confidence?.toDouble() ?: JSONObject.NULL)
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

    private fun deriveKey(password: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, KDF_ITERATIONS, KEY_LENGTH_BITS)
        return try {
            val encodedKey = SecretKeyFactory.getInstance(KDF_ID).generateSecret(spec).encoded
            try {
                SecretKeySpec(encodedKey, "AES")
            } finally {
                encodedKey.fill(0)
            }
        } catch (error: GeneralSecurityException) {
            throw MemoryArchiveException("The recovery-key encryption is unavailable on this device.", error)
        } finally {
            spec.clearPassword()
        }
    }

    private fun requireRecoveryKey(key: CharArray) {
        require(key.size >= MIN_RECOVERY_KEY_LENGTH && key.size <= MAX_RECOVERY_KEY_LENGTH) {
            "Use a recovery key between $MIN_RECOVERY_KEY_LENGTH and $MAX_RECOVERY_KEY_LENGTH characters."
        }
    }

    private fun associatedData(createdAtEpochMillis: Long) =
        "$FORMAT_ID:$FORMAT_VERSION:$createdAtEpochMillis".toByteArray(StandardCharsets.UTF_8)

    private fun encodeBase64(bytes: ByteArray) =
        java.util.Base64.getEncoder().encodeToString(bytes)

    private fun decodeBase64(value: String, expectedBytes: Int? = null, minimumBytes: Int = 0): ByteArray {
        val decoded = try {
            java.util.Base64.getDecoder().decode(value)
        } catch (error: IllegalArgumentException) {
            throw MemoryArchiveException("The archive contains invalid binary data.", error)
        }
        if ((expectedBytes != null && decoded.size != expectedBytes) || decoded.size < minimumBytes) {
            throw MemoryArchiveException("The archive contains invalid binary data.")
        }
        return decoded
    }

    companion object {
        const val FORMAT_ID = "irminsul-memory"
        const val FORMAT_VERSION = 1
        private const val PAYLOAD_VERSION = 1
        private const val KDF_ID = "PBKDF2WithHmacSHA256"
        private const val KDF_ITERATIONS = 210_000
        private const val CIPHER_ID = "AES-256-GCM"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val KEY_LENGTH_BITS = 256
        private const val TAG_LENGTH_BITS = 128
        private const val TAG_LENGTH_BYTES = TAG_LENGTH_BITS / 8
        private const val SALT_LENGTH_BYTES = 16
        private const val NONCE_LENGTH_BYTES = 12
        private const val MIN_RECOVERY_KEY_LENGTH = 12
        private const val MAX_RECOVERY_KEY_LENGTH = 256
        private const val MAX_RECORDS = 10_000
        private const val MAX_REVISIONS_PER_RECORD = 10_000
        private const val MAX_PLAINTEXT_BYTES = 24 * 1024 * 1024
        private const val MAX_ARCHIVE_BYTES = 32 * 1024 * 1024
    }
}

class MemoryArchiveException(message: String, cause: Throwable? = null) :
    IllegalArgumentException(message, cause)
