package com.irminsul.codex.integration.retrieval

import com.irminsul.codex.domain.retrieval.EmbeddingGenerator
import com.irminsul.codex.domain.retrieval.HybridRetrievalRanker
import com.irminsul.codex.domain.retrieval.RetrievalEvidence
import com.irminsul.codex.domain.retrieval.RetrievalService
import com.irminsul.codex.domain.retrieval.RetrievalSource
import com.irminsul.codex.domain.retrieval.RetrievalSourceOutcome
import com.irminsul.codex.domain.retrieval.RetrievalSourceState
import com.irminsul.codex.domain.retrieval.RetrievalResponse
import com.irminsul.codex.domain.retrieval.RetrievalQuery
import com.irminsul.codex.domain.retrieval.RevisionAwareVectorIndex
import com.irminsul.codex.domain.retrieval.SemanticIndexingService
import com.irminsul.codex.domain.retrieval.VectorSearchRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock

/**
 * Reconciles opted-in canonical sources before semantic search, then fuses fresh
 * semantic hits with the existing lexical/structured/graph retrieval response.
 */
class HybridGraphRetrievalService(
    private val lexical: RetrievalService,
    private val embedder: EmbeddingGenerator,
    private val index: RevisionAwareVectorIndex,
    private val indexing: CanonicalSemanticIndexCoordinator,
    private val configuration: suspend () -> EmbeddingEndpointConfiguration?,
    private val clock: Clock = Clock.systemUTC(),
    private val accessLock: Mutex = Mutex()
) : RetrievalService {
    override suspend fun retrieve(query: RetrievalQuery): RetrievalResponse {
        // An empty allowlist is explicit default-deny. Do not invoke any source
        // provider (including lexical retrieval) when the user selected none.
        if (query.allowedSources.isEmpty()) {
            return RetrievalResponse(
                query = query.text,
                generatedAt = clock.instant(),
                evidence = emptyList(),
                sourceOutcomes = emptyList()
            )
        }
        val lexicalResponse = lexical.retrieve(query)
        // Apply the exact-record allowlist again at the hybrid boundary. The
        // lexical coordinator enforces it too, but this layer must not trust a
        // provider or a previously-built response to have done so.
        val lexicalEvidence = lexicalResponse.evidence.filter { evidence ->
            isSelectedForQuery(evidence, query)
        }
        val semantic = try {
            accessLock.withLock {
                val config = configuration() ?: return@withLock emptyList()
                indexing.reconcile(
                    query.allowedSources,
                    config.indexModelId,
                    query.selectedRecordIdsBySource
                )
                val vectors = embedder.embed(listOf(query.text), config.indexModelId)
                require(vectors.size == 1 && vectors.single().modelId == config.indexModelId)
                val candidates = index.searchRecords(
                    VectorSearchRequest(
                        queryEmbedding = vectors.single(),
                        modelId = config.indexModelId,
                        allowedSources = query.allowedSources,
                        limit = RetrievalQuery.MAX_LIMIT
                    )
                ).filter { record ->
                    val evidence = record.evidence
                    if (evidence.source !in query.allowedSources) return@filter false
                    if (!isSelectedForQuery(evidence, query)) return@filter false
                    val inTimeRange = if (evidence.hasValidityInterval) {
                        query.timeRange.overlaps(evidence.effectiveAt ?: evidence.capturedAt, evidence.validUntil)
                    } else {
                        query.timeRange.contains(evidence.effectiveAt ?: evidence.capturedAt)
                    }
                    inTimeRange && (query.includeUnverified || evidence.state in TRUSTED_STATES)
                }
                val currentRevisions = candidates.groupBy { it.evidence.source }.flatMap { (source, records) ->
                    indexing.currentRevisions(
                        source,
                        records.map { it.evidence.sourceRecordId }.toSet()
                    ).map { (recordId, revision) -> (source to recordId) to revision }
                }.toMap()
                candidates.filter { record ->
                    currentRevisions[record.evidence.source to record.evidence.sourceRecordId] ==
                        record.sourceRevision
                }.map { it.evidence }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Semantic indexing is derived and optional. A provider/index outage
            // must never make the canonical lexical retrieval unavailable.
            emptyList()
        }

        val rankedBySource = query.allowedSources.sortedBy { it.ordinal }.flatMap { source ->
            val candidates = lexicalEvidence.filter { it.source == source }
                .sortedByDescending { it.score } +
                semantic.filter { it.source == source }.sortedByDescending { it.score }
            HybridRetrievalRanker.rank(candidates)
                .take(query.perSourceLimit)
                .mapIndexed { index, evidence ->
                    RankedEvidence(
                        evidence = evidence,
                        fusionScore = (RRF_CONSTANT + 1f) / (RRF_CONSTANT + index + 1f)
                    )
                }
        }
        val fused = rankedBySource
            .sortedWith(
                compareByDescending<RankedEvidence> { it.fusionScore }
                    .thenBy { it.evidence.source.ordinal }
                    .thenBy { it.evidence.id }
            )
            .distinctBy { it.evidence.id }
            .take(query.limit)
        val counts = fused.groupingBy { it.evidence.source }.eachCount()
        val outcomes = lexicalResponse.sourceOutcomes.filter { it.source in query.allowedSources }.map { outcome ->
            if (outcome.state == RetrievalSourceState.SEARCHED) {
                outcome.copy(resultCount = counts[outcome.source] ?: 0)
            } else outcome
        }
        return RetrievalResponse(
            query = lexicalResponse.query,
            generatedAt = clock.instant(),
            evidence = fused.map { it.evidence },
            sourceOutcomes = outcomes
        )
    }

    private fun isSelectedForQuery(
        evidence: RetrievalEvidence,
        query: RetrievalQuery
    ): Boolean = query.selectedRecordIdsBySource[evidence.source]
        ?.contains(evidence.sourceRecordId) ?: true

    private data class RankedEvidence(
        val evidence: RetrievalEvidence,
        val fusionScore: Float
    )

    private companion object {
        const val RRF_CONSTANT = 60
        val TRUSTED_STATES = setOf(
            com.irminsul.codex.domain.retrieval.RetrievalEvidenceState.USER_CONFIRMED,
            com.irminsul.codex.domain.retrieval.RetrievalEvidenceState.ACCEPTED,
            com.irminsul.codex.domain.retrieval.RetrievalEvidenceState.IMPORTED
        )
    }
}

class CanonicalSemanticIndexCoordinator(
    sources: Iterable<CanonicalSemanticIndexSource>,
    embedder: EmbeddingGenerator,
    private val index: RevisionAwareVectorIndex
) {
    private val sourcesByType = sources.associateBy { it.source }.also {
        require(it.size == sources.count()) { "Only one canonical semantic source may be registered per source family." }
    }
    private val indexingService = SemanticIndexingService(embedder, index)

    suspend fun reconcile(
        allowedSources: Set<RetrievalSource>,
        modelId: String,
        selectedRecordIdsBySource: Map<RetrievalSource, Set<String>> = emptyMap()
    ) {
        allowedSources.sortedBy { it.ordinal }.forEach { source ->
            val adapter = sourcesByType[source] ?: return@forEach
            try {
                val canonicalSnapshot = adapter.snapshot()
                // Exact Library selections constrain what is sent to the embedding
                // provider, not merely what is returned after vector search.
                val selectedIds = selectedRecordIdsBySource[source]
                val eligibleSnapshot = if (selectedIds == null) canonicalSnapshot else {
                    canonicalSnapshot.filter { it.evidence.sourceRecordId in selectedIds }
                }
                indexingService.rebuildIncrementally(source, modelId, eligibleSnapshot)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A failed source rebuild leaves its previous atomic snapshot intact.
            }
        }
    }

    suspend fun currentRevision(source: RetrievalSource, sourceRecordId: String): String? =
        sourcesByType[source]?.currentRevision(sourceRecordId)

    suspend fun currentRevisions(
        source: RetrievalSource,
        sourceRecordIds: Set<String>
    ): Map<String, String> = sourcesByType[source]?.currentRevisions(sourceRecordIds).orEmpty()
}
