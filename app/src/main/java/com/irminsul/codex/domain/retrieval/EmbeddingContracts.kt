package com.irminsul.codex.domain.retrieval

/**
 * Provider-neutral embedding boundary. Model identity is part of every vector so
 * vectors from different embedding spaces can never be compared accidentally.
 */
data class EmbeddingVector(
    val modelId: String,
    val values: List<Float>
) {
    init {
        require(modelId.isNotBlank()) { "Embedding model ID must not be blank." }
        require(values.isNotEmpty() && values.size <= MAX_DIMENSIONS) {
            "Embedding dimensions must be between 1 and $MAX_DIMENSIONS."
        }
        require(values.all(Float::isFinite)) { "Embedding values must be finite." }
        require(values.any { it != 0f }) { "Embedding vector must not be zero." }
    }

    fun cosineSimilarity(other: EmbeddingVector): Float {
        require(modelId == other.modelId) { "Embedding models must match." }
        require(values.size == other.values.size) { "Embedding dimensions must match." }
        val dot = values.indices.sumOf { (values[it] * other.values[it]).toDouble() }
        val leftNorm = kotlin.math.sqrt(values.sumOf { (it * it).toDouble() })
        val rightNorm = kotlin.math.sqrt(other.values.sumOf { (it * it).toDouble() })
        return (dot / (leftNorm * rightNorm)).toFloat().coerceIn(-1f, 1f)
    }

    companion object {
        const val MAX_DIMENSIONS = 4_096
    }
}

/** Text leaves the app only through an explicitly selected implementation. */
fun interface EmbeddingGenerator {
    suspend fun embed(texts: List<String>, modelId: String): List<EmbeddingVector>
}

data class SemanticIndexDocument(
    val evidence: RetrievalEvidence,
    val sourceRevision: String,
    val text: String
) {
    init {
        require(sourceRevision.isNotBlank()) { "Source revision must not be blank." }
        require(text.isNotBlank() && text.length <= MAX_DOCUMENT_TEXT_LENGTH) {
            "Semantic index text must be non-empty and bounded."
        }
    }

    companion object {
        const val MAX_DOCUMENT_TEXT_LENGTH = 8_000
    }
}

data class VectorIndexRecord(
    val evidence: RetrievalEvidence,
    val sourceRevision: String,
    val embedding: EmbeddingVector
) {
    init {
        require(sourceRevision.isNotBlank())
    }
}

data class VectorSearchRequest(
    val queryEmbedding: EmbeddingVector,
    val modelId: String,
    val allowedSources: Set<RetrievalSource>,
    val limit: Int
) {
    init {
        require(modelId.isNotBlank())
        require(queryEmbedding.modelId == modelId) {
            "Query embedding model does not match the requested index model."
        }
        require(limit in 1..RetrievalQuery.MAX_LIMIT)
    }
}

/** Vector indexes that expose canonical source revisions for stale-record rejection. */
interface RevisionAwareVectorIndex : VectorIndex {
    suspend fun searchRecords(request: VectorSearchRequest): List<VectorIndexRecord>
    suspend fun readSourceSnapshot(source: RetrievalSource, modelId: String): List<VectorIndexRecord>
}

/**
 * Optional transactional writer for indexes that can persist a replacement generation
 * in bounded batches while keeping the currently active generation readable.
 *
 * A staging ID is opaque and scoped to the index instance. Callers must abort it
 * after any failure or cancellation. commitSourceSnapshot is the only operation
 * that makes staged records visible to readers.
 */
interface StagedRevisionAwareVectorIndex : RevisionAwareVectorIndex {
    suspend fun beginSourceSnapshot(source: RetrievalSource, modelId: String): String
    suspend fun appendSourceSnapshot(stagingId: String, records: List<VectorIndexRecord>)
    suspend fun commitSourceSnapshot(stagingId: String)
    suspend fun abortSourceSnapshot(stagingId: String)
}

interface VectorIndex {
    /**
     * Atomically replaces one source/model snapshot. An empty list clears it.
     * Callers must only provide records from the named canonical source.
     */
    suspend fun replaceSourceSnapshot(
        source: RetrievalSource,
        modelId: String,
        records: List<VectorIndexRecord>
    )

    suspend fun search(request: VectorSearchRequest): List<RetrievalEvidence>

    suspend fun removeSource(source: RetrievalSource, modelId: String)
}

/**
 * Rebuilds derived vectors from canonical source documents. Embedding generation
 * completes before the index snapshot is replaced, so failures retain the prior
 * usable snapshot rather than leaving a partially indexed source.
 */
class SemanticIndexingService(
    private val embedder: EmbeddingGenerator,
    private val index: RevisionAwareVectorIndex
) {
    suspend fun rebuild(
        source: RetrievalSource,
        modelId: String,
        documents: List<SemanticIndexDocument>
    ) {
        validateDocuments(source, modelId, documents)
        val staged = index as? StagedRevisionAwareVectorIndex
        if (staged == null) {
            val records = mutableListOf<VectorIndexRecord>()
            documents.chunked(MAX_EMBEDDING_BATCH_SIZE).forEach { batch ->
                records += embedBatch(batch, modelId)
            }
            index.replaceSourceSnapshot(source, modelId, records)
            return
        }

        val stagingId = staged.beginSourceSnapshot(source, modelId)
        try {
            documents.chunked(MAX_EMBEDDING_BATCH_SIZE).forEach { batch ->
                staged.appendSourceSnapshot(stagingId, embedBatch(batch, modelId))
            }
            staged.commitSourceSnapshot(stagingId)
        } catch (error: Throwable) {
            runCatching { staged.abortSourceSnapshot(stagingId) }
            throw error
        }
    }

    /** Re-embeds only changed records and atomically removes deleted records. */
    suspend fun rebuildIncrementally(
        source: RetrievalSource,
        modelId: String,
        documents: List<SemanticIndexDocument>
    ) {
        validateDocuments(source, modelId, documents)
        val existing = index.readSourceSnapshot(source, modelId).associateBy { it.evidence.id }
        val changed = documents.filter { existing[it.evidence.id]?.sourceRevision != it.sourceRevision }
        val existingDimensions = existing.values.map { it.embedding.values.size }.distinct()
        val changedVectors = mutableMapOf<String, VectorIndexRecord>()
        val mustRebuildAll = existingDimensions.size > 1

        if (!mustRebuildAll) {
            changed.chunked(MAX_EMBEDDING_BATCH_SIZE).forEach { batch ->
                embedBatch(batch, modelId).forEach { changedVectors[it.evidence.id] = it }
            }
        }

        val staged = index as? StagedRevisionAwareVectorIndex
        if (staged != null) {
            val stagingId = staged.beginSourceSnapshot(source, modelId)
            try {
                if (mustRebuildAll) {
                    documents.chunked(MAX_EMBEDDING_BATCH_SIZE).forEach { batch ->
                        staged.appendSourceSnapshot(stagingId, embedBatch(batch, modelId))
                    }
                } else {
                    documents.chunked(MAX_EMBEDDING_BATCH_SIZE).forEach { batch ->
                        val records = batch.map { document ->
                            changedVectors[document.evidence.id]
                                ?: existing[document.evidence.id]
                                ?: throw IllegalStateException(
                                    "A canonical document has no matching indexed record or replacement embedding."
                                )
                        }
                        staged.appendSourceSnapshot(stagingId, records)
                    }
                }
                staged.commitSourceSnapshot(stagingId)
            } catch (error: Throwable) {
                runCatching { staged.abortSourceSnapshot(stagingId) }
                throw error
            }
            return
        }

        val finalRecords = if (mustRebuildAll) {
            documents.chunked(MAX_EMBEDDING_BATCH_SIZE).flatMap { embedBatch(it, modelId) }
        } else {
            documents.map { document ->
                changedVectors[document.evidence.id]
                    ?: existing[document.evidence.id]
                    ?: throw IllegalStateException(
                        "A canonical document has no matching indexed record or replacement embedding."
                    )
            }
        }
        index.replaceSourceSnapshot(source, modelId, finalRecords)
    }

    private suspend fun embedBatch(
        batch: List<SemanticIndexDocument>,
        modelId: String
    ): List<VectorIndexRecord> {
        if (batch.isEmpty()) return emptyList()
        val vectors = embedder.embed(batch.map { it.text }, modelId)
        require(vectors.size == batch.size && vectors.all { it.modelId == modelId }) {
            "Embedding provider returned an invalid batch."
        }
        return batch.zip(vectors).map { (document, vector) ->
            VectorIndexRecord(document.evidence, document.sourceRevision, vector)
        }
    }

    private fun validateDocuments(
        source: RetrievalSource,
        modelId: String,
        documents: List<SemanticIndexDocument>
    ) {
        require(modelId.isNotBlank())
        require(documents.size <= MAX_DOCUMENTS_PER_REBUILD)
        require(documents.all { it.evidence.source == source }) {
            "A source rebuild cannot contain evidence from another source."
        }
        require(documents.map { it.evidence.id }.distinct().size == documents.size) {
            "A source rebuild cannot contain duplicate evidence IDs."
        }
    }

    companion object {
        const val MAX_DOCUMENTS_PER_REBUILD = 10_000
        const val MAX_EMBEDDING_BATCH_SIZE = 32
    }
}
