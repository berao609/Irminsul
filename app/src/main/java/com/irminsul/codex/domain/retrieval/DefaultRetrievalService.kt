package com.irminsul.codex.domain.retrieval

import java.time.Clock
import java.util.concurrent.CancellationException

/**
 * Bounded, permission-aware fan-out over source-specific retrieval providers.
 *
 * Providers return source-local rankings. Their raw scores are not assumed to be
 * comparable. Reciprocal-rank fusion interleaves candidates by their rank within
 * each source, then applies a deterministic source/id tie-break.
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
        val candidates = mutableListOf<RankedCandidate>()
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
                val providerQuery = query.copy(
                    // The graph adapter may inspect links only to source families
                    // already authorized for this turn. All other adapters remain
                    // restricted to their own source family.
                    allowedSources = if (source == RetrievalSource.KNOWLEDGE_GRAPH) {
                        query.allowedSources
                    } else {
                        setOf(source)
                    },
                    limit = query.perSourceLimit,
                    perSourceLimit = query.perSourceLimit
                )
                val results = provider.retrieve(providerQuery)
                require(results.all { it.source == source }) {
                    "Retrieval provider returned evidence for a different source."
                }
                val eligible = results.filter { item ->
                    (if (item.hasValidityInterval) {
                        query.timeRange.overlaps(item.effectiveAt ?: item.capturedAt, item.validUntil)
                    } else {
                        query.timeRange.contains(item.effectiveAt ?: item.capturedAt)
                    }) && (query.includeUnverified || item.state in TRUSTED_STATES)
                }.take(query.perSourceLimit)

                eligible.forEachIndexed { index, item ->
                    candidates += RankedCandidate(
                        evidence = item,
                        fusionScore = (RRF_CONSTANT + 1f) / (RRF_CONSTANT + index + 1f)
                    )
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
