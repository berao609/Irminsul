package com.irminsul.codex.domain.retrieval

import java.time.Clock
import java.util.concurrent.CancellationException

/**
 * Bounded, permission-aware fan-out over source-specific retrieval providers.
 * Ranking is deterministic after providers return normalized relevance scores.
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
        val evidence = mutableListOf<RetrievalEvidence>()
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
                val results = provider.retrieve(query)
                require(results.all { it.source == source }) {
                    "Retrieval provider returned evidence for a different source."
                }
                evidence += results.filter { item ->
                    (if (item.hasValidityInterval) {
                        query.timeRange.overlaps(item.effectiveAt ?: item.capturedAt, item.validUntil)
                    } else {
                        query.timeRange.contains(item.effectiveAt ?: item.capturedAt)
                    }) && (query.includeUnverified || item.state in TRUSTED_STATES)
                }
                outcomes += RetrievalSourceOutcome(
                    source = source,
                    state = RetrievalSourceState.SEARCHED,
                    resultCount = results.size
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

        val ranked = evidence
            .distinctBy { it.id }
            .sortedWith(
                compareByDescending<RetrievalEvidence> { it.score }
                    .thenByDescending { it.updatedAt ?: it.capturedAt }
                    .thenBy { it.source.ordinal }
                    .thenBy { it.id }
            )
            .take(query.limit)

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

    companion object {
        private val TRUSTED_STATES = setOf(
            RetrievalEvidenceState.USER_CONFIRMED,
            RetrievalEvidenceState.ACCEPTED,
            RetrievalEvidenceState.IMPORTED,
            RetrievalEvidenceState.HISTORICAL
        )
    }
}
