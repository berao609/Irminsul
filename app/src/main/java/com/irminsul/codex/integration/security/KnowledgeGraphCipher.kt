package com.irminsul.codex.integration.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.irminsul.codex.data.knowledge.KnowledgeRelationshipRecord
import com.irminsul.codex.domain.knowledge.KnowledgeEntity
import com.irminsul.codex.domain.knowledge.KnowledgeEntityType
import com.irminsul.codex.domain.knowledge.KnowledgeProvenance
import com.irminsul.codex.domain.knowledge.KnowledgeRelationship
import com.irminsul.codex.domain.knowledge.KnowledgeRelationshipStatus
import com.irminsul.codex.domain.knowledge.KnowledgeRelationshipType
import com.irminsul.codex.domain.knowledge.KnowledgeSourceType
import com.irminsul.codex.domain.knowledge.KnowledgeSourceFamily
import com.irminsul.codex.domain.knowledge.KnowledgeSourceReference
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
 * Encrypts entity descriptions, names, types, relationship semantics, and provenance.
 *
 * Stable IDs and indexed relationship endpoints remain relational metadata so
 * Room can enforce graph integrity and perform adjacency queries. AES-GCM
 * authenticates the payload together with its record identity and payload type.
 */
class KnowledgeGraphCipher(context: Context) {
    private val appContext = context.applicationContext

    fun encryptEntity(entity: KnowledgeEntity): String = synchronized(KEYSTORE_LOCK) {
        encrypt(
            associatedData(ENTITY_PAYLOAD, entity.id),
            entity.toPayload().toString()
        )
    }

    fun decryptEntity(
        id: String,
        updatedAtEpochMillis: Long,
        encryptedPayload: String
    ): KnowledgeEntity = synchronized(KEYSTORE_LOCK) {
        val payload = JSONObject(
            decrypt(associatedData(ENTITY_PAYLOAD, id), encryptedPayload)
        )
        val payloadVersion = checkPayloadVersion(payload)
        KnowledgeEntity(
            id = id,
            type = enumValueOf<KnowledgeEntityType>(payload.getString("type")),
            name = payload.getString("name"),
            description = payload.nullableString("description"),
            createdAtEpochMillis = payload.getLong("createdAtEpochMillis"),
            updatedAtEpochMillis = payload.getLong("updatedAtEpochMillis"),
            provenance = payload.getJSONObject("provenance").toProvenance(),
            sourceReferences = if (payloadVersion >= 2) {
                (payload.optJSONArray("sourceReferences")
                    ?: throw GeneralSecurityException("Knowledge source references are missing."))
                    .toSourceReferences()
            } else {
                emptyList()
            }
        ).also { entity ->
            if (entity.updatedAtEpochMillis != updatedAtEpochMillis) {
                throw GeneralSecurityException(
                    "Knowledge entity metadata does not match its encrypted payload."
                )
            }
        }
    }

    fun encryptRelationship(relationship: KnowledgeRelationship): String =
        synchronized(KEYSTORE_LOCK) {
            encrypt(
                associatedData(RELATIONSHIP_PAYLOAD, relationship.id, relationship.fromEntityId, relationship.toEntityId),
                relationship.toPayload().toString()
            )
        }

    fun decryptRelationship(record: KnowledgeRelationshipRecord): KnowledgeRelationship =
        synchronized(KEYSTORE_LOCK) {
            val payload = JSONObject(
                decrypt(
                    associatedData(RELATIONSHIP_PAYLOAD, record.id, record.fromEntityId, record.toEntityId),
                    record.encryptedPayload
                )
            )
            checkPayloadVersion(payload)
            val relationship = KnowledgeRelationship(
                id = record.id,
                fromEntityId = record.fromEntityId,
                toEntityId = record.toEntityId,
                type = enumValueOf<KnowledgeRelationshipType>(payload.getString("type")),
                status = enumValueOf<KnowledgeRelationshipStatus>(payload.getString("status")),
                provenance = payload.getJSONObject("provenance").toProvenance(),
                recordedAtEpochMillis = payload.getLong("recordedAtEpochMillis"),
                validFromEpochMillis = payload.getLong("validFromEpochMillis"),
                validUntilEpochMillis = payload.nullableLong("validUntilEpochMillis"),
                supersedesRelationshipId = payload.nullableString("supersedesRelationshipId")
            )
            if (
                relationship.recordedAtEpochMillis != record.recordedAtEpochMillis ||
                relationship.validFromEpochMillis != record.validFromEpochMillis ||
                relationship.validUntilEpochMillis != record.validUntilEpochMillis
            ) {
                throw GeneralSecurityException(
                    "Knowledge relationship metadata does not match its encrypted payload."
                )
            }
            relationship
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
            throw GeneralSecurityException("Unsupported knowledge encryption format.")
        }
        val payload = try {
            Base64.decode(storedValue.removePrefix(FORMAT_PREFIX), Base64.NO_WRAP)
        } catch (_: IllegalArgumentException) {
            throw GeneralSecurityException("Knowledge ciphertext is malformed.")
        }
        if (payload.size <= IV_LENGTH_BYTES + GCM_TAG_LENGTH_BYTES) {
            throw GeneralSecurityException("Knowledge ciphertext is incomplete.")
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
            ?: throw GeneralSecurityException("Irminsul knowledge encryption key is unavailable.")
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = loadKeyStore()
        val existingKey = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existingKey != null) return existingKey
        if (keyStore.containsAlias(KEY_ALIAS)) {
            throw GeneralSecurityException("Irminsul knowledge encryption key is invalid.")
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

    private fun associatedData(payloadType: String, vararg identityParts: String): ByteArray =
        (listOf(appContext.packageName, payloadType) + identityParts)
            .joinToString(ASSOCIATED_DATA_SEPARATOR)
            .toByteArray(StandardCharsets.UTF_8)

    private fun loadKeyStore(): KeyStore =
        KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }

    private fun checkPayloadVersion(payload: JSONObject): Int {
        val version = payload.optInt("payloadVersion", -1)
        if (version !in MIN_SUPPORTED_PAYLOAD_VERSION..PAYLOAD_VERSION) {
            throw GeneralSecurityException("Unsupported knowledge payload version.")
        }
        return version
    }

    private fun KnowledgeEntity.toPayload() = JSONObject().apply {
        put("payloadVersion", PAYLOAD_VERSION)
        put("type", type.name)
        put("name", name)
        put("description", description ?: JSONObject.NULL)
        put("createdAtEpochMillis", createdAtEpochMillis)
        put("updatedAtEpochMillis", updatedAtEpochMillis)
        put("provenance", provenance.toPayload())
        put("sourceReferences", JSONArray().apply {
            sourceReferences.forEach { reference -> put(reference.toPayload()) }
        })
    }

    private fun KnowledgeSourceReference.toPayload() = JSONObject().apply {
        put("source", source.name)
        put("recordId", recordId)
        put("revision", revision ?: JSONObject.NULL)
        put("sourceScopeId", sourceScopeId ?: JSONObject.NULL)
    }

    private fun JSONArray.toSourceReferences(): List<KnowledgeSourceReference> {
        val references = this
        return buildList {
            for (index in 0 until references.length()) {
                val reference = references.getJSONObject(index)
                add(
                    KnowledgeSourceReference(
                        source = enumValueOf<KnowledgeSourceFamily>(reference.getString("source")),
                        recordId = reference.getString("recordId"),
                        revision = reference.nullableString("revision"),
                        sourceScopeId = reference.nullableString("sourceScopeId")
                    )
                )
            }
        }
    }

    private fun KnowledgeRelationship.toPayload() = JSONObject().apply {
        put("payloadVersion", PAYLOAD_VERSION)
        put("type", type.name)
        put("status", status.name)
        put("recordedAtEpochMillis", recordedAtEpochMillis)
        put("validFromEpochMillis", validFromEpochMillis)
        put("validUntilEpochMillis", validUntilEpochMillis ?: JSONObject.NULL)
        put("supersedesRelationshipId", supersedesRelationshipId ?: JSONObject.NULL)
        put("provenance", provenance.toPayload())
    }

    private fun KnowledgeProvenance.toPayload() = JSONObject().apply {
        put("sourceType", sourceType.name)
        put("sourceId", sourceId ?: JSONObject.NULL)
        put("capturedAtEpochMillis", capturedAtEpochMillis)
        put("confidence", confidence ?: JSONObject.NULL)
    }

    private fun JSONObject.toProvenance() = KnowledgeProvenance(
        sourceType = enumValueOf<KnowledgeSourceType>(getString("sourceType")),
        sourceId = nullableString("sourceId"),
        capturedAtEpochMillis = getLong("capturedAtEpochMillis"),
        confidence = nullableDouble("confidence")?.toFloat()
    )

    private fun JSONObject.nullableString(name: String): String? =
        if (isNull(name)) null else getString(name)

    private fun JSONObject.nullableLong(name: String): Long? =
        if (isNull(name)) null else getLong(name)

    private fun JSONObject.nullableDouble(name: String): Double? =
        if (isNull(name)) null else getDouble(name)

    companion object {
        const val KEY_ALIAS = "irminsul_knowledge_graph_aes_gcm_v1"
        private const val ANDROID_KEY_STORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val FORMAT_PREFIX = "v1:"
        private const val MIN_SUPPORTED_PAYLOAD_VERSION = 1
        private const val PAYLOAD_VERSION = 2
        private const val IV_LENGTH_BYTES = 12
        private const val GCM_TAG_LENGTH_BITS = 128
        private const val GCM_TAG_LENGTH_BYTES = GCM_TAG_LENGTH_BITS / 8
        private const val KEY_SIZE_BITS = 256
        private const val ENTITY_PAYLOAD = "knowledge-entity"
        private const val RELATIONSHIP_PAYLOAD = "knowledge-relationship"
        private const val ASSOCIATED_DATA_SEPARATOR = "\u0000"
        private val KEYSTORE_LOCK = Any()
    }
}
