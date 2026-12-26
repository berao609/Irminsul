package com.irminsul.codex.domain.retrieval

/**
 * Bounded, rebuildable vector-index implementation for tests and process-local
 * experiments. It is not durable storage and must not be treated as the
 * production encrypted index.
 */
class InMemoryVectorIndex(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES
) : StagedRevisionAwareVectorIndex {
    private val lock = Any()
    private val records = linkedMapOf<String, VectorIndexRecord>()
    private val staged = linkedMapOf<String, Triple<RetrievalSource, String, MutableList<VectorIndexRecord>>>()

    init {
        require(maxEntries in 1..MAX_ALLOWED_ENTRIES)
    }

    override suspend fun replaceSourceSnapshot(
        source: RetrievalSource,
        modelId: String,
        records: List<VectorIndexRecord>
    ) {
        require(modelId.isNotBlank())
        require(records.size <= maxEntries)
        require(records.all { it.evidence.source == source && it.embedding.modelId == modelId }) {
            "Vector snapshot contains a record outside its source or model scope."
        }
        require(records.map { it.evidence.id }.distinct().size == records.size) {
            "Vector snapshot contains duplicate evidence IDs."
        }
        val dimensions = records.map { it.embedding.values.size }.distinct()
        require(dimensions.size <= 1) { "Vector snapshot contains mixed embedding dimensions." }

        synchronized(lock) {
            val retained = this.records.filterValues {
                it.evidence.source != source || it.embedding.modelId != modelId
            }
            require(retained.size + records.size <= maxEntries) {
                "Vector index capacity would be exceeded."
            }
            this.records.clear()
            this.records.putAll(retained)
            records.forEach { record ->
                this.records[key(record.evidence.source, modelId, record.evidence.id)] = record
            }
        }
    }

    override suspend fun beginSourceSnapshot(source: RetrievalSource, modelId: String): String {
        require(modelId.isNotBlank())
        val id = java.util.UUID.randomUUID().toString()
        synchronized(lock) { staged[id] = Triple(source, modelId, mutableListOf()) }
        return id
    }

    override suspend fun appendSourceSnapshot(stagingId: String, records: List<VectorIndexRecord>) {
        synchronized(lock) {
            val (source, modelId, pending) = staged[stagingId]
                ?: throw IllegalArgumentException("Unknown vector snapshot staging ID.")
            require(pending.size + records.size <= maxEntries)
            require(records.all { it.evidence.source == source && it.embedding.modelId == modelId })
            require(records.map { it.evidence.id }.distinct().size == records.size)
            require((pending.map { it.evidence.id } + records.map { it.evidence.id }).distinct().size ==
                pending.size + records.size)
            val dimensions = (pending + records).map { it.embedding.values.size }.distinct()
            require(dimensions.size <= 1)
            pending.addAll(records)
        }
    }

    override suspend fun commitSourceSnapshot(stagingId: String) {
        val snapshot = synchronized(lock) {
            staged.remove(stagingId) ?: throw IllegalArgumentException("Unknown vector snapshot staging ID.")
        }
        replaceSourceSnapshot(snapshot.first, snapshot.second, snapshot.third.toList())
    }

    override suspend fun abortSourceSnapshot(stagingId: String) {
        synchronized(lock) { staged.remove(stagingId) }
    }

    override suspend fun readSourceSnapshot(source: RetrievalSource, modelId: String): List<VectorIndexRecord> =
        synchronized(lock) {
            records.values.filter { it.evidence.source == source && it.embedding.modelId == modelId }
        }

    override suspend fun search(request: VectorSearchRequest): List<RetrievalEvidence> =
        searchRecords(request).map { it.evidence }

    override suspend fun searchRecords(request: VectorSearchRequest): List<VectorIndexRecord> {
        if (request.allowedSources.isEmpty()) return emptyList()
        val snapshot = synchronized(lock) { records.values.toList() }
        return snapshot.asSequence()
            .filter { it.embedding.modelId == request.modelId }
            .filter { it.evidence.source in request.allowedSources }
            .filter { it.embedding.values.size == request.queryEmbedding.values.size }
            .mapNotNull { record ->
                val similarity = request.queryEmbedding.cosineSimilarity(record.embedding)
                    .coerceAtLeast(0f)
                if (similarity <= 0f) null
                else record.copy(evidence = record.evidence.copy(method = RetrievalMethod.SEMANTIC, score = similarity))
            }
            .sortedWith(
                compareByDescending<VectorIndexRecord> { it.evidence.score }
                    .thenBy { it.evidence.source.ordinal }
                    .thenBy { it.evidence.id }
            )
            .take(request.limit)
            .toList()
    }

    override suspend fun removeSource(source: RetrievalSource, modelId: String) {
        synchronized(lock) {
            val retained = records.filterValues {
                it.evidence.source != source || it.embedding.modelId != modelId
            }
            records.clear()
            records.putAll(retained)
        }
    }

    fun size(): Int = synchronized(lock) { records.size }

    private fun key(source: RetrievalSource, modelId: String, evidenceId: String) =
        "${source.name}:$modelId:$evidenceId"

    companion object {
        const val DEFAULT_MAX_ENTRIES = 2_000
        const val MAX_ALLOWED_ENTRIES = 20_000
    }
}

/** A source-specific adapter over the shared, permission-filtered vector index. */
class SemanticRetrievalProvider(
    override val source: RetrievalSource,
    private val embedder: EmbeddingGenerator,
    private val index: RevisionAwareVectorIndex,
    private val modelId: String,
    /** Returns the current canonical revision, or null when the source record was deleted/unavailable. */
    private val currentRevision: suspend (sourceRecordId: String) -> String?
) : RetrievalProvider {
    init {
        require(modelId.isNotBlank())
    }

    override suspend fun retrieve(query: RetrievalQuery): List<RetrievalEvidence> {
        if (source !in query.allowedSources) return emptyList()
        val vectors = embedder.embed(listOf(query.text), modelId)
        require(vectors.size == 1 && vectors.single().modelId == modelId) {
            "Embedding provider returned an invalid query vector."
        }
        val candidates = index.searchRecords(
            VectorSearchRequest(
                queryEmbedding = vectors.single(),
                modelId = modelId,
                allowedSources = setOf(source),
                limit = query.limit
            )
        )
        // A semantic hit is never served solely because it remains in the index.
        // Deleted records and changed canonical revisions are excluded until reindexed.
        return candidates.filter { record ->
            currentRevision(record.evidence.sourceRecordId) == record.sourceRevision
        }.map { it.evidence }
    }
}
