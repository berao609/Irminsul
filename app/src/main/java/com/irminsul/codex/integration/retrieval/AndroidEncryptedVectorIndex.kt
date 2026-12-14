package com.irminsul.codex.integration.retrieval

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import com.irminsul.codex.domain.model.StructuredData
import com.irminsul.codex.domain.retrieval.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Durable encrypted vector index. Each source/model snapshot is an independently
 * authenticated AtomicFile. A failed replacement leaves the prior snapshot intact.
 * Source and model identifiers are inside ciphertext; filenames are one-way hashes.
 */
class AndroidEncryptedVectorIndex(
    context: Context,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES
) : RevisionAwareVectorIndex {
    private val appContext = context.applicationContext
    private val root = File(appContext.noBackupFilesDir, "semantic-vector-index").apply { mkdirs() }

    init { require(maxEntries in 1..MAX_ALLOWED_ENTRIES) }

    override suspend fun replaceSourceSnapshot(
        source: RetrievalSource,
        modelId: String,
        records: List<VectorIndexRecord>
    ) = withContext(Dispatchers.IO) {
        require(modelId.isNotBlank())
        require(records.size <= maxEntries)
        require(records.all { it.evidence.source == source && it.embedding.modelId == modelId })
        require(records.map { it.evidence.id }.distinct().size == records.size)
        require(records.map { it.embedding.values.size }.distinct().size <= 1)
        synchronized(LOCK) {
            val file = snapshotFile(source, modelId)
            if (records.isEmpty()) {
                AtomicFile(file).delete()
            } else {
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
                cipher.updateAAD(aad())
                val atomic = AtomicFile(file)
                val stream = atomic.startWrite()
                try {
                    // Stream one JSON record at a time through GCM. This avoids
                    // simultaneously holding the full JSON tree, plaintext byte
                    // array, and encrypted byte array for a large source snapshot.
                    stream.write(cipher.iv)
                    var plainBytes = 0
                    fun writePlain(value: String) {
                        val bytes = value.toByteArray(StandardCharsets.UTF_8)
                        plainBytes += bytes.size
                        require(plainBytes <= MAX_SNAPSHOT_BYTES) {
                            "Semantic index snapshot exceeds the size limit."
                        }
                        cipher.update(bytes)?.let(stream::write)
                    }

                    val header = JSONObject().put("version", VERSION)
                        .put("source", source.name).put("model", modelId)
                    val headerText = header.toString().dropLast(1) + "," + 34.toChar() + "records" + 34.toChar() + ":["
                    writePlain(headerText)
                    records.forEachIndexed { position, record ->
                        if (position > 0) writePlain(",")
                        writePlain(record.toJson().toString())
                    }
                    writePlain("]}")
                    cipher.doFinal().let(stream::write)
                    stream.flush()
                    atomic.finishWrite(stream)
                } catch (error: Exception) {
                    atomic.failWrite(stream)
                    throw error
                }
            }
        }
    }

    override suspend fun readSourceSnapshot(source: RetrievalSource, modelId: String): List<VectorIndexRecord> =
        withContext(Dispatchers.IO) {
            synchronized(LOCK) {
                val file = snapshotFile(source, modelId)
                if (!file.exists() && !File(file.path + ".bak").exists()) emptyList() else readSnapshot(file).third
            }
        }

    override suspend fun search(request: VectorSearchRequest): List<RetrievalEvidence> =
        searchRecords(request).map { it.evidence }

    override suspend fun searchRecords(request: VectorSearchRequest): List<VectorIndexRecord> =
        withContext(Dispatchers.IO) {
            if (request.allowedSources.isEmpty()) return@withContext emptyList()
            val snapshots = synchronized(LOCK) {
                root.listFiles()?.filter { it.isFile && it.name.endsWith(EXTENSION) }
                    .orEmpty().map(::readSnapshot)
            }
            snapshots.asSequence()
                .filter { it.first in request.allowedSources && it.second == request.modelId }
                .flatMap { it.third.asSequence() }
                .filter { it.embedding.values.size == request.queryEmbedding.values.size }
                .mapNotNull { record ->
                    val similarity = request.queryEmbedding.cosineSimilarity(record.embedding).coerceAtLeast(0f)
                    if (similarity <= 0f) null
                    else record.copy(evidence = record.evidence.copy(method = RetrievalMethod.SEMANTIC, score = similarity))
                }
                .sortedWith(compareByDescending<VectorIndexRecord> { it.evidence.score }
                    .thenBy { it.evidence.source.ordinal }.thenBy { it.evidence.id })
                .take(request.limit).toList()
        }

    override suspend fun removeSource(source: RetrievalSource, modelId: String) =
        withContext(Dispatchers.IO) {
            synchronized(LOCK) { AtomicFile(snapshotFile(source, modelId)).delete() }
        }

    private fun readSnapshot(file: File): Triple<RetrievalSource, String, List<VectorIndexRecord>> {
        val encrypted = AtomicFile(file).openRead().use { it.readBytes() }
        if (encrypted.size <= IV_BYTES + TAG_BYTES || encrypted.size > MAX_SNAPSHOT_BYTES + IV_BYTES + TAG_BYTES) {
            throw GeneralSecurityException("Encrypted semantic index snapshot is invalid.")
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getExistingKey(),
            GCMParameterSpec(TAG_BITS, encrypted.copyOfRange(0, IV_BYTES)))
        cipher.updateAAD(aad())
        val json = JSONObject(String(cipher.doFinal(encrypted.copyOfRange(IV_BYTES, encrypted.size)), StandardCharsets.UTF_8))
        check(json.getInt("version") == VERSION)
        val source = enumValueOf<RetrievalSource>(json.getString("source"))
        val model = json.getString("model")
        check(file.name == snapshotFile(source, model).name) { "Semantic index snapshot identity mismatch." }
        val array = json.getJSONArray("records")
        require(array.length() <= maxEntries)
        val records = (0 until array.length()).map { array.getJSONObject(it).toRecord() }
        check(records.all { it.evidence.source == source && it.embedding.modelId == model })
        check(records.map { it.evidence.id }.distinct().size == records.size)
        return Triple(source, model, records)
    }

    private fun VectorIndexRecord.toJson() = JSONObject()
        .put("revision", sourceRevision)
        .put("model", embedding.modelId)
        .put("vector", JSONArray().apply { embedding.values.forEach { put(it.toDouble()) } })
        .put("evidence", evidence.toJson())

    private fun JSONObject.toRecord(): VectorIndexRecord {
        val vector = getJSONArray("vector")
        return VectorIndexRecord(
            evidence = getJSONObject("evidence").toEvidence(),
            sourceRevision = getString("revision"),
            embedding = EmbeddingVector(getString("model"), (0 until vector.length()).map { vector.getDouble(it).toFloat() })
        )
    }

    private fun RetrievalEvidence.toJson() = JSONObject().apply {
        put("id", id); put("source", source.name); put("recordId", sourceRecordId)
        put("title", title); put("excerpt", excerpt); put("method", method.name)
        put("score", score.toDouble()); put("state", state.name)
        put("capturedAt", capturedAt?.toString() ?: JSONObject.NULL)
        put("effectiveAt", effectiveAt?.toString() ?: JSONObject.NULL)
        put("validUntil", validUntil?.toString() ?: JSONObject.NULL)
        put("hasValidityInterval", hasValidityInterval)
        put("updatedAt", updatedAt?.toString() ?: JSONObject.NULL)
        put("provenance", provenance); put("graphLinked", graphLinked)
        put("payload", payload?.toJson() ?: JSONObject.NULL)
    }

    private fun JSONObject.toEvidence() = RetrievalEvidence(
        id = getString("id"),
        source = enumValueOf(getString("source")),
        sourceRecordId = getString("recordId"),
        title = getString("title"),
        excerpt = getString("excerpt"),
        method = enumValueOf(getString("method")),
        score = getDouble("score").toFloat(),
        state = enumValueOf(getString("state")),
        capturedAt = nullableInstant("capturedAt"),
        effectiveAt = nullableInstant("effectiveAt"),
        validUntil = nullableInstant("validUntil"),
        hasValidityInterval = getBoolean("hasValidityInterval"),
        updatedAt = nullableInstant("updatedAt"),
        provenance = getString("provenance"),
        payload = if (isNull("payload")) null else getJSONObject("payload").toStructuredObject(),
        graphLinked = getBoolean("graphLinked")
    )

    private fun JSONObject.nullableInstant(key: String) =
        if (isNull(key)) null else java.time.Instant.parse(getString(key))

    private fun StructuredData.ObjectValue.toJson() = JSONObject().apply {
        fields.forEach { (key, value) -> put(key, value.toJsonValue()) }
    }

    private fun StructuredData.toJsonValue(): Any = when (this) {
        is StructuredData.ObjectValue -> toJson()
        is StructuredData.ArrayValue -> JSONArray().apply { items.forEach { put(it.toJsonValue()) } }
        is StructuredData.StringValue -> value
        is StructuredData.NumberValue -> value.toBigDecimalOrNull() ?: throw IllegalArgumentException("Invalid structured number.")
        is StructuredData.BooleanValue -> value
        StructuredData.NullValue -> JSONObject.NULL
    }

    private fun JSONObject.toStructuredObject() = StructuredData.ObjectValue(
        keys().asSequence().associateWith { get(it).toStructured() }
    )

    private fun Any?.toStructured(): StructuredData = when (this) {
        null, JSONObject.NULL -> StructuredData.NullValue
        is JSONObject -> toStructuredObject()
        is JSONArray -> StructuredData.ArrayValue((0 until length()).map { get(it).toStructured() })
        is String -> StructuredData.StringValue(this)
        is Number -> StructuredData.NumberValue(toString())
        is Boolean -> StructuredData.BooleanValue(this)
        else -> throw GeneralSecurityException("Unsupported semantic index payload.")
    }

    private fun snapshotFile(source: RetrievalSource, modelId: String): File =
        File(root, sha256("${source.name}\u0000$modelId") + EXTENSION)

    private fun aad() = "${appContext.packageName}\u0000semantic-vector-index\u0000$VERSION"
        .toByteArray(StandardCharsets.UTF_8)

    private fun getExistingKey(): SecretKey = keyStore().getKey(KEY_ALIAS, null) as? SecretKey
        ?: throw GeneralSecurityException("Semantic index encryption key is unavailable.")

    private fun getOrCreateKey(): SecretKey {
        val store = keyStore()
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        if (store.containsAlias(KEY_ALIAS)) throw GeneralSecurityException("Semantic index encryption key is invalid.")
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true).build())
        }.generateKey()
    }

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun sha256(value: String) = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(StandardCharsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 0xff) }

    companion object {
        private const val KEY_ALIAS = "irminsul_semantic_vectors_aes_gcm_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val VERSION = 1
        private const val IV_BYTES = 12
        private const val TAG_BITS = 128
        private const val TAG_BYTES = TAG_BITS / 8
        private const val MAX_SNAPSHOT_BYTES = 32 * 1024 * 1024
        private const val DEFAULT_MAX_ENTRIES = 10_000
        private const val MAX_ALLOWED_ENTRIES = 50_000
        private const val EXTENSION = ".vec"
        private val LOCK = Any()
    }
}
