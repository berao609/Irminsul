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
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Durable encrypted vector index. Each source/model generation is stored as authenticated
 * chunks; an AtomicFile active manifest switches readers to a fully validated generation.
 * Source and model identifiers are encrypted; storage filenames are one-way hashes.
 */
class AndroidEncryptedVectorIndex(
    context: Context,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES
) : StagedRevisionAwareVectorIndex {
    private val appContext = context.applicationContext
    private val root = File(appContext.noBackupFilesDir, "semantic-vector-index").apply { mkdirs() }

    init {
        require(maxEntries in 1..MAX_ALLOWED_ENTRIES)
        synchronized(LOCK) { cleanupExpiredStages() }
    }

    override suspend fun replaceSourceSnapshot(
        source: RetrievalSource,
        modelId: String,
        records: List<VectorIndexRecord>
    ) {
        require(modelId.isNotBlank())
        require(records.size <= maxEntries)
        val stagingId = beginSourceSnapshot(source, modelId)
        try {
            records.chunked(MAX_CHUNK_RECORDS).forEach { appendSourceSnapshot(stagingId, it) }
            commitSourceSnapshot(stagingId)
        } catch (error: Throwable) {
            runCatching { abortSourceSnapshot(stagingId) }
            throw error
        }
    }

    override suspend fun beginSourceSnapshot(source: RetrievalSource, modelId: String): String =
        withContext(Dispatchers.IO) {
            require(modelId.isNotBlank())
            synchronized(LOCK) {
                val stageFile = stageManifestFile(source, modelId)
                check(!stageFile.exists()) { "A vector snapshot generation is already being staged for this source/model." }
                val id = UUID.randomUUID().toString()
                val manifest = JSONObject()
                    .put("version", GENERATION_VERSION)
                    .put("source", source.name)
                    .put("model", modelId)
                    .put("stagingId", id)
                    .put("generation", UUID.randomUUID().toString())
                    .put("chunks", 0)
                    .put("count", 0)
                    .put("dimension", -1)
                    .put("ids", JSONArray())
                    .put("createdAt", System.currentTimeMillis())
                writeEncryptedJson(stageFile, manifest, stageAadForFile(stageFile))
                id
            }
        }

    override suspend fun appendSourceSnapshot(stagingId: String, records: List<VectorIndexRecord>) =
        withContext(Dispatchers.IO) {
            require(records.size <= MAX_CHUNK_RECORDS) { "A staged vector chunk exceeds its record limit." }
            synchronized(LOCK) {
                val stage = findStage(stagingId)
                val source = enumValueOf<RetrievalSource>(stage.getString("source"))
                val model = stage.getString("model")
                require(records.all { it.evidence.source == source && it.embedding.modelId == model }) {
                    "A staged chunk cannot mix source or model identities."
                }
                val nextCount = stage.getInt("count") + records.size
                require(nextCount <= maxEntries) { "Staged vector generation exceeds the configured index capacity." }
                val incomingDimensions = records.map { it.embedding.values.size }.distinct()
                require(incomingDimensions.size <= 1) {
                    "A staged chunk cannot mix embedding dimensions."
                }
                val currentDimension = stage.optInt("dimension", -1)
                if (records.isNotEmpty() && currentDimension > 0) {
                    require(incomingDimensions.single() == currentDimension) {
                        "A staged generation cannot mix embedding dimensions."
                    }
                }
                val knownIds = stage.getJSONArray("ids")
                val incomingIds = records.map { it.evidence.id }
                require(incomingIds.distinct().size == incomingIds.size) {
                    "A staged chunk cannot contain duplicate evidence IDs."
                }
                val knownIdSet = (0 until knownIds.length()).map { knownIds.getString(it) }.toHashSet()
                require(incomingIds.none(knownIdSet::contains)) {
                    "A staged generation cannot contain duplicate evidence IDs."
                }
                val chunkIndex = stage.getInt("chunks")
                if (records.isNotEmpty()) {
                    val chunk = JSONObject().put("records", JSONArray().apply {
                        records.forEach { put(it.toJson()) }
                    })
                    writeEncryptedJson(
                        chunkFile(source, model, stage.getString("generation"), chunkIndex),
                        chunk,
                        generationAad(source, model, "${stage.getString("generation")}:$chunkIndex")
                    )
                    stage.put("chunks", chunkIndex + 1)
                    stage.put("count", nextCount)
                    if (currentDimension <= 0) stage.put("dimension", incomingDimensions.single())
                    incomingIds.forEach(knownIds::put)
                    writeEncryptedJson(stageManifestFile(source, model), stage, stageAadForFile(stageManifestFile(source, model)))
                }
            }
        }

    override suspend fun commitSourceSnapshot(stagingId: String) = withContext(Dispatchers.IO) {
        synchronized(LOCK) {
            val stage = findStage(stagingId)
            val source = enumValueOf<RetrievalSource>(stage.getString("source"))
            val model = stage.getString("model")
            val generation = stage.getString("generation")
            val chunks = stage.getInt("chunks")
            val count = stage.getInt("count")
            val records = readStagedChunks(stage).flatten()
            check(records.size == count) { "Staged generation record count does not match its manifest." }
            check(records.all { it.evidence.source == source && it.embedding.modelId == model })
            val active = JSONObject()
                .put("version", GENERATION_VERSION)
                .put("source", source.name)
                .put("model", model)
                .put("generation", generation)
                .put("chunks", chunks)
                .put("count", count)
                .put("activatedAt", System.currentTimeMillis())
            val activeFile = activeManifestFile(source, model)
            val previous = if (activeFile.exists()) {
                runCatching { readEncryptedJson(activeFile, generationAad(source, model, "active")) }.getOrNull()
            } else null
            writeEncryptedJson(activeFile, active, generationAad(source, model, "active"))
            AtomicFile(stageManifestFile(source, model)).delete()
            // The active pointer is durable before old generations are collected.
            previous?.optString("generation")?.takeIf { it.isNotBlank() && it != generation }?.let {
                deleteGeneration(source, model, it)
            }
            deleteLegacySnapshot(source, model)
            cleanupExpiredStages()
        }
    }

    override suspend fun abortSourceSnapshot(stagingId: String) = withContext(Dispatchers.IO) {
        synchronized(LOCK) {
            val stage = findStage(stagingId)
            val source = enumValueOf<RetrievalSource>(stage.getString("source"))
            val model = stage.getString("model")
            deleteGeneration(source, model, stage.getString("generation"))
            AtomicFile(stageManifestFile(source, model)).delete()
        }
    }

    override suspend fun readSourceSnapshot(source: RetrievalSource, modelId: String): List<VectorIndexRecord> =
        withContext(Dispatchers.IO) {
            synchronized(LOCK) {
                val activeFile = activeManifestFile(source, modelId)
                if (activeFile.exists() || File(activeFile.path + ".bak").exists()) {
                    val active = readEncryptedJson(AtomicFile(activeFile).openRead().use { it.readBytes() },
                        generationAad(source, modelId, "active"))
                    check(active.getString("source") == source.name && active.getString("model") == modelId)
                    val records = readGeneration(source, modelId, active)
                    check(records.size == active.getInt("count"))
                    records
                } else {
                    val legacy = snapshotFile(source, modelId)
                    if (!legacy.exists() && !File(legacy.path + ".bak").exists()) emptyList()
                    else readSnapshot(legacy).third
                }
            }
        }

    private fun readGeneration(
        source: RetrievalSource,
        modelId: String,
        manifest: JSONObject
    ): List<VectorIndexRecord> {
        require(manifest.getInt("version") == GENERATION_VERSION) {
            "Unsupported encrypted vector generation version."
        }
        check(manifest.getString("source") == source.name && manifest.getString("model") == modelId) {
            "Encrypted vector generation identity mismatch."
        }
        val generation = manifest.getString("generation").also {
            require(it.isNotBlank()) { "Encrypted vector generation ID is missing." }
        }
        val chunks = manifest.getInt("chunks")
        val count = manifest.getInt("count")
        require(chunks in 0..MAX_CHUNKS)
        require(count in 0..maxEntries) { "Encrypted vector generation exceeds configured capacity." }
        require((count == 0) == (chunks == 0)) {
            "Encrypted vector generation chunk/count metadata is inconsistent."
        }
        require(chunks <= count && count <= chunks * MAX_CHUNK_RECORDS) {
            "Encrypted vector generation chunk/count metadata is inconsistent."
        }
        val result = ArrayList<VectorIndexRecord>(count)
        repeat(chunks) { index ->
            val chunk = readEncryptedJson(
                chunkFile(source, modelId, generation, index),
                generationAad(source, modelId, "$generation:$index")
            )
            val array = chunk.getJSONArray("records")
            require(array.length() in 1..MAX_CHUNK_RECORDS)
            repeat(array.length()) { result += array.getJSONObject(it).toRecord() }
        }
        check(result.size == count) { "Encrypted vector generation record count mismatch." }
        check(result.all { it.evidence.source == source && it.embedding.modelId == modelId })
        check(result.map { it.evidence.id }.distinct().size == result.size)
        return result
    }

    private fun readStagedChunks(stage: JSONObject): List<List<VectorIndexRecord>> {
        val source = enumValueOf<RetrievalSource>(stage.getString("source"))
        val model = stage.getString("model")
        val generation = stage.getString("generation")
        return (0 until stage.getInt("chunks")).map { index ->
            val chunk = readEncryptedJson(
                chunkFile(source, model, generation, index),
                generationAad(source, model, "$generation:$index")
            )
            val array = chunk.getJSONArray("records")
            (0 until array.length()).map { array.getJSONObject(it).toRecord() }
        }
    }

    private fun findStage(stagingId: String): JSONObject {
        require(stagingId.isNotBlank())
        val stages = root.listFiles()?.filter { it.name.endsWith(STAGE_EXTENSION) }.orEmpty()
        val matches = stages.mapNotNull { file ->
            // A malformed or unauthenticated stage is not equivalent to an absent stage.
            // Fail closed instead of silently hiding corruption during stage discovery.
            val json = readEncryptedJson(file, stageAadForFile(file))
            require(json.getInt("version") == GENERATION_VERSION) {
                "Unsupported staged vector generation version."
            }
            val stageSource = enumValueOf<RetrievalSource>(json.getString("source"))
            val stageModel = json.getString("model")
            require(stageModel.isNotBlank())
            require(file.name == stageManifestFile(stageSource, stageModel).name) {
                "Staged vector generation filename identity mismatch."
            }
            require(json.getString("generation").isNotBlank())
            require(json.getString("stagingId").isNotBlank())
            val chunks = json.getInt("chunks")
            val count = json.getInt("count")
            require(chunks in 0..MAX_CHUNKS && count in 0..maxEntries)
            require((count == 0) == (chunks == 0))
            require(chunks <= count && count <= chunks * MAX_CHUNK_RECORDS)
            val ids = json.getJSONArray("ids")
            require(ids.length() == count) { "Staged vector generation ID/count mismatch." }
            require((0 until ids.length()).map { ids.getString(it) }.distinct().size == ids.length())
            val dimension = json.optInt("dimension", -1)
            require(if (count == 0) dimension == -1 else dimension > 0) {
                "Staged vector generation dimension/count metadata is inconsistent."
            }
            if (json.getString("stagingId") == stagingId) file to json else null
        }
        check(matches.size == 1) { "Staged vector generation is missing or ambiguous." }
        return matches.single().second
    }

    private fun generationAadFromStageFile(file: File): ByteArray {
        val json = readEncryptedJson(file, stageAadForFile(file))
        return generationAad(enumValueOf(json.getString("source")), json.getString("model"), "stage")
    }

    private fun stageAadForFile(file: File): ByteArray {
        // Stage identity is inside the authenticated payload; derive its AAD from the
        // filename hash only for discovery, then verify again with source/model AAD.
        return (appContext.packageName + "\u0000semantic-vector-index\u0000stage-discovery\u0000" + file.name)
            .toByteArray(StandardCharsets.UTF_8)
    }

    private fun stageManifestFile(source: RetrievalSource, modelId: String) =
        File(root, sha256("${source.name}\u0000$modelId") + STAGE_EXTENSION)

    private fun activeManifestFile(source: RetrievalSource, modelId: String) =
        File(root, sha256("${source.name}\u0000$modelId") + ACTIVE_EXTENSION)

    private fun chunkFile(source: RetrievalSource, modelId: String, generation: String, index: Int) =
        File(root, sha256("${source.name}\u0000$modelId") + ".$generation.$index$CHUNK_EXTENSION")

    private fun deleteGeneration(source: RetrievalSource, modelId: String, generation: String) {
        root.listFiles()?.filter {
            it.name.startsWith(sha256("${source.name}\u0000$modelId") + ".$generation.") &&
                it.name.endsWith(CHUNK_EXTENSION)
        }?.forEach { AtomicFile(it).delete() }
    }

    private fun deleteLegacySnapshot(source: RetrievalSource, modelId: String) {
        AtomicFile(snapshotFile(source, modelId)).delete()
    }

    private fun cleanupExpiredStages() {
        val cutoff = System.currentTimeMillis() - STAGE_TTL_MILLIS
        root.listFiles()?.filter { it.name.endsWith(STAGE_EXTENSION) }?.forEach { file ->
            runCatching {
                val stage = readEncryptedJson(file, stageAadForFile(file))
                if (stage.optLong("createdAt", Long.MAX_VALUE) < cutoff) {
                    val source = enumValueOf<RetrievalSource>(stage.getString("source"))
                    val model = stage.getString("model")
                    deleteGeneration(source, model, stage.getString("generation"))
                    AtomicFile(file).delete()
                }
            }
        }
    }

    private fun writeEncryptedJson(file: File, json: JSONObject, aad: ByteArray) =
        writeEncryptedBytes(file, json.toString().toByteArray(StandardCharsets.UTF_8), aad)

    private fun writeEncryptedBytes(file: File, plain: ByteArray, aad: ByteArray) {
        require(plain.size <= MAX_SNAPSHOT_BYTES)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        cipher.updateAAD(aad)
        val atomic = AtomicFile(file)
        val stream = atomic.startWrite()
        try {
            stream.write(cipher.iv)
            cipher.update(plain)?.let(stream::write)
            cipher.doFinal().let(stream::write)
            stream.flush()
            atomic.finishWrite(stream)
        } catch (error: Exception) {
            atomic.failWrite(stream)
            throw error
        }
    }

    private fun readEncryptedJson(file: File, aad: ByteArray): JSONObject =
        readEncryptedJson(AtomicFile(file).openRead().use { it.readBytes() }, aad)

    private fun readEncryptedJson(encrypted: ByteArray, aad: ByteArray): JSONObject {
        require(encrypted.size > IV_BYTES + TAG_BYTES && encrypted.size <= MAX_SNAPSHOT_BYTES + IV_BYTES + TAG_BYTES)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getExistingKey(),
            GCMParameterSpec(TAG_BITS, encrypted.copyOfRange(0, IV_BYTES)))
        cipher.updateAAD(aad)
        return JSONObject(String(cipher.doFinal(encrypted.copyOfRange(IV_BYTES, encrypted.size)), StandardCharsets.UTF_8))
    }

    private fun generationAad(source: RetrievalSource, modelId: String, generationPart: String) =
        "${appContext.packageName}\u0000semantic-vector-index\u0000generation\u0000${source.name}\u0000$modelId\u0000$generationPart"
            .toByteArray(StandardCharsets.UTF_8)

    override suspend fun search(request: VectorSearchRequest): List<RetrievalEvidence> =
        searchRecords(request).map { it.evidence }

    override suspend fun searchRecords(request: VectorSearchRequest): List<VectorIndexRecord> =
        withContext(Dispatchers.IO) {
            if (request.allowedSources.isEmpty()) return@withContext emptyList()
            val snapshots = request.allowedSources.map { source ->
                readSourceSnapshot(source, request.modelId)
            }
            snapshots.asSequence().flatten()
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

    suspend fun usage(): SemanticIndexUsage = withContext(Dispatchers.IO) {
        synchronized(LOCK) {
            val files = root.listFiles().orEmpty().filter { file ->
                val name = file.name.removeSuffix(".bak")
                name.endsWith(EXTENSION) || name.endsWith(ACTIVE_EXTENSION) ||
                    name.endsWith(STAGE_EXTENSION) || name.endsWith(CHUNK_EXTENSION)
            }
            SemanticIndexUsage(
                encryptedBytes = files.sumOf { it.length() },
                activeSnapshots = files.count { it.name.endsWith(ACTIVE_EXTENSION) },
                stagedSnapshots = files.count { it.name.endsWith(STAGE_EXTENSION) }
            )
        }
    }

    /** Removes every encrypted semantic generation, including abandoned stages and legacy snapshots. */
    suspend fun clearAllSnapshots() = withContext(Dispatchers.IO) {
        synchronized(LOCK) {
            val artifacts = root.listFiles()?.filter { file ->
                val name = file.name.removeSuffix(".bak")
                name.endsWith(EXTENSION) || name.endsWith(ACTIVE_EXTENSION) ||
                    name.endsWith(STAGE_EXTENSION) || name.endsWith(CHUNK_EXTENSION)
            }.orEmpty()
            artifacts.map { it.name.removeSuffix(".bak") }.distinct().forEach { name ->
                AtomicFile(File(root, name)).delete()
            }
            check(root.listFiles()?.none { file ->
                val name = file.name.removeSuffix(".bak")
                name.endsWith(EXTENSION) || name.endsWith(ACTIVE_EXTENSION) ||
                    name.endsWith(STAGE_EXTENSION) || name.endsWith(CHUNK_EXTENSION)
            } == true) { "Encrypted semantic index data could not be fully removed." }
        }
    }

    override suspend fun removeSource(source: RetrievalSource, modelId: String) =
        withContext(Dispatchers.IO) {
            synchronized(LOCK) {
                AtomicFile(snapshotFile(source, modelId)).delete()
                AtomicFile(activeManifestFile(source, modelId)).delete()
                AtomicFile(stageManifestFile(source, modelId)).delete()
                root.listFiles()?.filter {
                    it.name.startsWith(sha256("${source.name}\u0000$modelId") + ".") &&
                        it.name.endsWith(CHUNK_EXTENSION)
                }?.forEach { AtomicFile(it).delete() }
                Unit
            }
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
        private const val ACTIVE_EXTENSION = ".active"
        private const val STAGE_EXTENSION = ".stage"
        private const val CHUNK_EXTENSION = ".chunk"
        private const val GENERATION_VERSION = 1
        private const val MAX_CHUNK_RECORDS = 128
        private const val MAX_CHUNKS = 400
        private const val STAGE_TTL_MILLIS = 24L * 60L * 60L * 1000L
        private val LOCK = Any()
    }
}
