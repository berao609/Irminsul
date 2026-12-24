package com.irminsul.codex.domain.retrieval

import java.time.Clock
import java.util.concurrent.CancellationException

/**
 * Bounded, permission-aware fan-out over source-specific retrieval providers.
 *
 * Providers return source-local rankings. The graph provider may also contribute
 * exact linked records under their authorized target source. The coordinator
 * partitions those records by actual source, applies per-source bounds, and does
 * not compare raw scores across providers. Reciprocal-rank fusion uses each
 * source-local order and a deterministic source/id tie-break.
 */
class DefaultRetrievalService(
    providers: Iterable<RetrievalProvider>,
    private val clock: Clock = Clock.systemUTC()
) : RetrievalService {
    private val providersBySource = providers.associateBy { it.source }.also { indexed ->
        require(indexed.size == providers.count()) {
            "Only one retrieval provider may be registered for each source."
        }
    }

    override suspend fun retrieve(query: RetrievalQuery): RetrievalResponse {
        val nativeCandidates = mutableMapOf<RetrievalSource, MutableList<RetrievalEvidence>>()
        val linkedCandidates = mutableMapOf<RetrievalSource, MutableList<RetrievalEvidence>>()
        val outcomes = mutableListOf<RetrievalSourceOutcome>()

        query.allowedSources.sortedBy { it.ordinal }.forEach { source ->
            val provider = providersBySource[source]
            if (provider == null) {
                outcomes += RetrievalSourceOutcome(
                    source = source,
                    state = RetrievalSourceState.UNAVAILABLE
                )
                return@forEach
            }

            try {
                // Enforce the per-source budget at the service boundary. A provider
                // cannot consume the full global budget before other sources run.
                val providerAllowedSources = if (source == RetrievalSource.KNOWLEDGE_GRAPH) {
                    query.allowedSources
                } else {
                    setOf(source)
                }
                val providerQuery = query.copy(
                    // The graph adapter may inspect links only to source families
                    // already authorized for this turn. All other adapters remain
                    // restricted to their own source family.
                    allowedSources = providerAllowedSources,
                    selectedRecordIdsBySource = query.selectedRecordIdsBySource
                        .filterKeys { it in providerAllowedSources },
                    limit = query.perSourceLimit,
                    perSourceLimit = query.perSourceLimit
                )
                val results = provider.retrieve(providerQuery)
                require(results.all { item ->
                    (item.source == source ||
                        (source == RetrievalSource.KNOWLEDGE_GRAPH && item.source in query.allowedSources)) &&
                        (!item.graphLinked || source == RetrievalSource.KNOWLEDGE_GRAPH)
                }) {
                    "Retrieval provider returned evidence outside its authorized source scope."
                }
                val eligible = results.filter { item ->
                    val selectedIds = query.selectedRecordIdsBySource[item.source]
                    item.source in query.allowedSources &&
                        (selectedIds == null || item.sourceRecordId in selectedIds) &&
                        (if (item.hasValidityInterval) {
                            query.timeRange.overlaps(item.effectiveAt ?: item.capturedAt, item.validUntil)
                        } else {
                            query.timeRange.contains(item.effectiveAt ?: item.capturedAt)
                        }) && (query.includeUnverified || item.state in TRUSTED_STATES)
                }
                eligible.forEach { item ->
                    val destination = if (item.source == source && !item.graphLinked) nativeCandidates else linkedCandidates
                    destination.getOrPut(item.source) { mutableListOf() }.add(item)
                }
                outcomes += RetrievalSourceOutcome(
                    source = source,
                    state = RetrievalSourceState.SEARCHED,
                    resultCount = eligible.size
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Do not expose exception text: repository errors can contain record data.
                outcomes += RetrievalSourceOutcome(
                    source = source,
                    state = RetrievalSourceState.FAILED,
                    message = "This source could not be searched."
                )
            }
        }

        // Rank each source independently. Native lexical/structured matches
        // retain priority over graph-linked exact lookups within that source.
        val candidates = query.allowedSources.sortedBy { it.ordinal }.flatMap { source ->
            val native = nativeCandidates[source].orEmpty().distinctBy { it.id }
            val linked = linkedCandidates[source].orEmpty().distinctBy { it.id }
            // Reserve one slot for graph evidence when a source has a linked
            // record. This keeps graph context visible without displacing the
            // target source's strongest native match.
            val rankedNative = HybridRetrievalRanker.rank(native)
            val rankedLinked = HybridRetrievalRanker.rank(linked)
            val merged = if (rankedLinked.isNotEmpty() && query.perSourceLimit > 1) {
                (rankedNative.take(query.perSourceLimit - 1) + rankedLinked.take(1))
                    .distinctBy { it.id }
                    .take(query.perSourceLimit)
            } else {
                HybridRetrievalRanker.rank(rankedNative + rankedLinked)
                    .take(query.perSourceLimit)
            }
            merged.mapIndexed { index, evidence ->
                RankedCandidate(
                    evidence = evidence,
                    fusionScore = (RRF_CONSTANT + 1f) / (RRF_CONSTANT + index + 1f)
                )
            }
        }
        val ranked = candidates
            .sortedWith(
                compareByDescending<RankedCandidate> { it.fusionScore }
                    .thenBy { it.evidence.source.ordinal }
                    .thenBy { it.evidence.id }
            )
            .distinctBy { it.evidence.id }
            .take(query.limit)
            .map { it.evidence }

        val returnedCounts = ranked.groupingBy { it.source }.eachCount()
        val finalizedOutcomes = outcomes.map { outcome ->
            if (outcome.state == RetrievalSourceState.SEARCHED) {
                outcome.copy(resultCount = returnedCounts[outcome.source] ?: 0)
            } else {
                outcome
            }
        }

        return RetrievalResponse(
            query = query.text,
            generatedAt = clock.instant(),
            evidence = ranked,
            sourceOutcomes = finalizedOutcomes
        )
    }

    private data class RankedCandidate(
        val evidence: RetrievalEvidence,
        val fusionScore: Float
    )

    companion object {
        private const val RRF_CONSTANT = 60f
        private val TRUSTED_STATES = setOf(
            RetrievalEvidenceState.USER_CONFIRMED,
            RetrievalEvidenceState.ACCEPTED,
            RetrievalEvidenceState.IMPORTED,
            RetrievalEvidenceState.HISTORICAL
        )
    }
}
