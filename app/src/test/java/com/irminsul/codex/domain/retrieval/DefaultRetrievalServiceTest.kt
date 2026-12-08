package com.irminsul.codex.domain.retrieval

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultRetrievalServiceTest {
    private val now = Instant.parse("2026-12-08T08:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)

    @Test
    fun onlyInvokesExplicitlyAllowedSources() = runBlocking {
        var memoryCalls = 0
        var graphCalls = 0
        val service = DefaultRetrievalService(
            listOf(
                provider(RetrievalSource.MEMORY) { memoryCalls++; listOf(evidence("m1")) },
                provider(RetrievalSource.KNOWLEDGE_GRAPH) { graphCalls++; listOf(evidence("g1", RetrievalSource.KNOWLEDGE_GRAPH)) }
            ),
            clock
        )

        val result = service.retrieve(query(setOf(RetrievalSource.MEMORY)))

        assertEquals(1, memoryCalls)
        assertEquals(0, graphCalls)
        assertEquals(listOf("m1"), result.evidence.map { it.id })
        assertEquals(listOf(RetrievalSource.MEMORY), result.sourceOutcomes.map { it.source })
    }

    @Test
    fun ranksDeduplicatesAndAppliesGlobalLimitDeterministically() = runBlocking {
        val service = DefaultRetrievalService(
            listOf(
                provider(RetrievalSource.MEMORY) {
                    listOf(evidence("same", score = 0.8f), evidence("memory-low", score = 0.4f))
                },
                provider(RetrievalSource.KNOWLEDGE_GRAPH) {
                    listOf(
                        evidence("same", RetrievalSource.KNOWLEDGE_GRAPH, score = 0.9f),
                        evidence("graph-high", RetrievalSource.KNOWLEDGE_GRAPH, score = 0.7f)
                    )
                }
            ),
            clock
        )

        val result = service.retrieve(query(
            setOf(RetrievalSource.MEMORY, RetrievalSource.KNOWLEDGE_GRAPH),
            limit = 2
        ))

        assertEquals(listOf("same", "graph-high"), result.evidence.map { it.id })
        assertEquals(listOf(1, 1), result.sourceOutcomes.map { it.resultCount })
    }

    @Test
    fun excludesUnverifiedAndOutOfRangeEvidenceByDefault() = runBlocking {
        val service = DefaultRetrievalService(
            listOf(provider(RetrievalSource.MEMORY) {
                listOf(
                    evidence("accepted"),
                    evidence("inferred", state = RetrievalEvidenceState.INFERRED),
                    evidence("old", capturedAt = now.minusSeconds(3600))
                )
            }),
            clock
        )

        val result = service.retrieve(
            query(
                setOf(RetrievalSource.MEMORY),
                timeRange = RetrievalTimeRange(fromInclusive = now.minusSeconds(60))
            )
        )

        assertEquals(listOf("accepted"), result.evidence.map { it.id })
    }

    @Test
    fun intervalEvidenceUsesOverlapRatherThanOnlyItsStartTimestamp() = runBlocking {
        val service = DefaultRetrievalService(
            listOf(provider(RetrievalSource.KNOWLEDGE_GRAPH) {
                listOf(
                    evidence(
                        "relationship",
                        RetrievalSource.KNOWLEDGE_GRAPH,
                        effectiveAt = now.minusSeconds(3600),
                        validUntil = now.plusSeconds(3600),
                        hasValidityInterval = true
                    )
                )
            }),
            clock
        )

        val overlapping = service.retrieve(
            query(
                setOf(RetrievalSource.KNOWLEDGE_GRAPH),
                timeRange = RetrievalTimeRange(
                    fromInclusive = now.minusSeconds(60),
                    untilExclusive = now.plusSeconds(60)
                )
            )
        )
        val adjacentButNotOverlapping = service.retrieve(
            query(
                setOf(RetrievalSource.KNOWLEDGE_GRAPH),
                timeRange = RetrievalTimeRange(
                    fromInclusive = now.plusSeconds(3600),
                    untilExclusive = now.plusSeconds(7200)
                )
            )
        )

        assertEquals(listOf("relationship"), overlapping.evidence.map { it.id })
        assertTrue(adjacentButNotOverlapping.evidence.isEmpty())
    }

    @Test
    fun openEndedIntervalEvidenceRemainsValidAfterItsStart() = runBlocking {
        val service = DefaultRetrievalService(
            listOf(provider(RetrievalSource.KNOWLEDGE_GRAPH) {
                listOf(
                    evidence(
                        "open-relationship",
                        RetrievalSource.KNOWLEDGE_GRAPH,
                        effectiveAt = now.minusSeconds(86_400),
                        hasValidityInterval = true
                    )
                )
            }),
            clock
        )

        val result = service.retrieve(
            query(
                setOf(RetrievalSource.KNOWLEDGE_GRAPH),
                timeRange = RetrievalTimeRange(fromInclusive = now.minusSeconds(60))
            )
        )

        assertEquals(listOf("open-relationship"), result.evidence.map { it.id })
    }

    @Test
    fun includeUnverifiedAllowsInferredEvidence() = runBlocking {
        val service = DefaultRetrievalService(
            listOf(provider(RetrievalSource.MEMORY) {
                listOf(evidence("inferred", state = RetrievalEvidenceState.INFERRED))
            }),
            clock
        )

        val result = service.retrieve(query(setOf(RetrievalSource.MEMORY), includeUnverified = true))

        assertEquals(listOf("inferred"), result.evidence.map { it.id })
    }

    @Test
    fun missingProviderIsReportedWithoutFailingOtherSources() = runBlocking {
        val service = DefaultRetrievalService(
            listOf(provider(RetrievalSource.MEMORY) { listOf(evidence("m1")) }),
            clock
        )

        val result = service.retrieve(
            query(setOf(RetrievalSource.MEMORY, RetrievalSource.DOCUMENTS))
        )

        assertEquals(RetrievalSourceState.SEARCHED, result.sourceOutcomes[0].state)
        assertEquals(RetrievalSourceState.UNAVAILABLE, result.sourceOutcomes[1].state)
        assertEquals(listOf("m1"), result.evidence.map { it.id })
    }

    @Test
    fun providerFailureDoesNotExposeExceptionTextOrBlockOtherSources() = runBlocking {
        val service = DefaultRetrievalService(
            listOf(
                provider(RetrievalSource.MEMORY) { throw IllegalStateException("private record content") },
                provider(RetrievalSource.KNOWLEDGE_GRAPH) {
                    listOf(evidence("g1", RetrievalSource.KNOWLEDGE_GRAPH))
                }
            ),
            clock
        )

        val result = service.retrieve(
            query(setOf(RetrievalSource.MEMORY, RetrievalSource.KNOWLEDGE_GRAPH))
        )

        assertEquals(RetrievalSourceState.FAILED, result.sourceOutcomes[0].state)
        assertFalse(result.sourceOutcomes[0].message.orEmpty().contains("private record content"))
        assertEquals(listOf("g1"), result.evidence.map { it.id })
    }

    @Test(expected = CancellationException::class)
    fun cancellationIsNeverConvertedIntoPartialFailure() = runBlocking {
        DefaultRetrievalService(
            listOf(provider(RetrievalSource.MEMORY) { throw CancellationException("cancel") }),
            clock
        ).retrieve(query(setOf(RetrievalSource.MEMORY)))
        Unit
    }

    @Test
    fun queryRejectsBlankTextAndUnboundedLimits() {
        assertIllegalArgument { RetrievalQuery(" ", setOf(RetrievalSource.MEMORY)) }
        assertIllegalArgument { RetrievalQuery("valid", setOf(RetrievalSource.MEMORY), limit = 0) }
        assertIllegalArgument { RetrievalQuery("x".repeat(501), setOf(RetrievalSource.MEMORY)) }
        assertTrue(RetrievalQuery("valid", emptySet()).allowedSources.isEmpty())
    }

    private fun query(
        sources: Set<RetrievalSource>,
        limit: Int = 10,
        timeRange: RetrievalTimeRange = RetrievalTimeRange(),
        includeUnverified: Boolean = false
    ) = RetrievalQuery(
        text = "project decision",
        allowedSources = sources,
        limit = limit,
        timeRange = timeRange,
        includeUnverified = includeUnverified
    )

    private fun provider(
        source: RetrievalSource,
        block: suspend () -> List<RetrievalEvidence>
    ) = object : RetrievalProvider {
        override val source = source
        override suspend fun retrieve(query: RetrievalQuery) = block()
    }

    private fun evidence(
        id: String,
        source: RetrievalSource = RetrievalSource.MEMORY,
        score: Float = 0.8f,
        state: RetrievalEvidenceState = RetrievalEvidenceState.ACCEPTED,
        capturedAt: Instant? = now,
        effectiveAt: Instant? = null,
        validUntil: Instant? = null,
        hasValidityInterval: Boolean = false
    ) = RetrievalEvidence(
        id = id,
        source = source,
        sourceRecordId = id,
        title = "Evidence $id",
        excerpt = "Relevant evidence",
        method = RetrievalMethod.LEXICAL,
        score = score,
        state = state,
        capturedAt = capturedAt,
        effectiveAt = effectiveAt,
        validUntil = validUntil,
        hasValidityInterval = hasValidityInterval,
        updatedAt = capturedAt,
        provenance = "unit test"
    )

    private fun assertIllegalArgument(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected IllegalArgumentException.")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }
}
