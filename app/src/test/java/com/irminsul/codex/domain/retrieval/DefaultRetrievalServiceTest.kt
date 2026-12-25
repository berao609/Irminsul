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
    fun onlyGraphProviderReceivesTheAlreadyAuthorizedCrossSourceScope() = runBlocking {
        var graphScope = emptySet<RetrievalSource>()
        var memoryScope = emptySet<RetrievalSource>()
        val service = DefaultRetrievalService(
            listOf(
                provider(RetrievalSource.KNOWLEDGE_GRAPH) {
                    listOf()
                }.let { delegate ->
                    object : RetrievalProvider {
                        override val source = RetrievalSource.KNOWLEDGE_GRAPH
                        override suspend fun retrieve(query: RetrievalQuery): List<RetrievalEvidence> {
                            graphScope = query.allowedSources
                            return delegate.retrieve(query)
                        }
                    }
                },
                object : RetrievalProvider {
                    override val source = RetrievalSource.MEMORY
                    override suspend fun retrieve(query: RetrievalQuery): List<RetrievalEvidence> {
                        memoryScope = query.allowedSources
                        return emptyList()
                    }
                }
            ),
            clock
        )
        val allowed = setOf(
            RetrievalSource.KNOWLEDGE_GRAPH,
            RetrievalSource.MEMORY,
            RetrievalSource.PROJECTS
        )

        service.retrieve(query(allowed))

        assertEquals(allowed, graphScope)
        assertEquals(setOf(RetrievalSource.MEMORY), memoryScope)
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

        assertEquals(listOf("same", "memory-low"), result.evidence.map { it.id })
        assertEquals(listOf(2, 0), result.sourceOutcomes.map { it.resultCount })
    }

    @Test
    fun reciprocalRankFusionInterleavesSourceLocalRankings() = runBlocking {
        val service = DefaultRetrievalService(
            listOf(
                provider(RetrievalSource.MEMORY) {
                    listOf(
                        evidence("memory-first", score = 0.2f),
                        evidence("memory-second", score = 1.0f)
                    )
                },
                provider(RetrievalSource.KNOWLEDGE_GRAPH) {
                    listOf(
                        evidence("graph-first", RetrievalSource.KNOWLEDGE_GRAPH, score = 1.0f),
                        evidence("graph-second", RetrievalSource.KNOWLEDGE_GRAPH, score = 0.1f)
                    )
                }
            ),
            clock
        )

        val result = service.retrieve(
            query(
                setOf(RetrievalSource.MEMORY, RetrievalSource.KNOWLEDGE_GRAPH),
                limit = 4,
                perSourceLimit = 2
            )
        )

        assertEquals(
            listOf("memory-first", "graph-first", "memory-second", "graph-second"),
            result.evidence.map { it.id }
        )
    }

    @Test
    fun enforcesPerSourceCandidateBudgetBeforeGlobalRanking() = runBlocking {
        var receivedLimit = 0
        var receivedSources = emptySet<RetrievalSource>()
        val observingProvider = object : RetrievalProvider {
            override val source = RetrievalSource.MEMORY
            override suspend fun retrieve(query: RetrievalQuery): List<RetrievalEvidence> {
                receivedLimit = query.limit
                receivedSources = query.allowedSources
                return listOf(evidence("one"), evidence("two"), evidence("three"))
            }
        }
        val observedService = DefaultRetrievalService(listOf(observingProvider), clock)

        val result = observedService.retrieve(
            query(setOf(RetrievalSource.MEMORY), limit = 10, perSourceLimit = 2)
        )

        assertEquals(2, receivedLimit)
        assertEquals(setOf(RetrievalSource.MEMORY), receivedSources)
        assertEquals(listOf("one", "two"), result.evidence.map { it.id })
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
        assertIllegalArgument { RetrievalQuery("valid", setOf(RetrievalSource.MEMORY), limit = 2, perSourceLimit = 3) }
        assertIllegalArgument { RetrievalQuery("x".repeat(501), setOf(RetrievalSource.MEMORY)) }
        assertTrue(RetrievalQuery("valid", emptySet()).allowedSources.isEmpty())
    }

    private fun query(
        sources: Set<RetrievalSource>,
        limit: Int = 10,
        timeRange: RetrievalTimeRange = RetrievalTimeRange(),
        includeUnverified: Boolean = false,
        perSourceLimit: Int = limit
    ) = RetrievalQuery(
        text = "project decision",
        allowedSources = sources,
        limit = limit,
        perSourceLimit = perSourceLimit,
        timeRange = timeRange,
        includeUnverified = includeUnverified
    )

    @Test
    fun acceptsGraphLinkedEvidenceOnlyForAuthorizedSourcesAndRanksItAfterNativeEvidence() = runBlocking {
        val service = DefaultRetrievalService(
            listOf(
                provider(RetrievalSource.MEMORY) {
                    listOf(evidence("memory-native", RetrievalSource.MEMORY))
                },
                object : RetrievalProvider {
                    override val source = RetrievalSource.KNOWLEDGE_GRAPH
                    override suspend fun retrieve(query: RetrievalQuery): List<RetrievalEvidence> =
                        buildList {
                            add(evidence("graph-node", RetrievalSource.KNOWLEDGE_GRAPH))
                            if (RetrievalSource.MEMORY in query.allowedSources) {
                                add(evidence("memory-linked", RetrievalSource.MEMORY, score = 0.99f))
                            }
                            if (RetrievalSource.DOCUMENTS in query.allowedSources) {
                                add(evidence("document-linked", RetrievalSource.DOCUMENTS))
                            }
                        }
                }
            ),
            clock
        )

        val authorized = service.retrieve(
            query(
                setOf(RetrievalSource.MEMORY, RetrievalSource.KNOWLEDGE_GRAPH),
                limit = 5,
                perSourceLimit = 5
            )
        )
        assertEquals(
            listOf("memory-native", "graph-node", "memory-linked"),
            authorized.evidence.map { it.id }
        )
        assertTrue(authorized.evidence.none { it.id == "document-linked" })

        val unauthorized = service.retrieve(
            query(setOf(RetrievalSource.KNOWLEDGE_GRAPH), limit = 5)
        )
        assertEquals(listOf("graph-node"), unauthorized.evidence.map { it.id })
    }

    @Test
    fun reservesOnePerSourceSlotForGraphLinkedEvidence() = runBlocking {
        val service = DefaultRetrievalService(
            listOf(
                provider(RetrievalSource.MEMORY) {
                    (1..5).map { evidence("native-$it", RetrievalSource.MEMORY) }
                },
                provider(RetrievalSource.KNOWLEDGE_GRAPH) {
                    listOf(
                        evidence("graph-node", RetrievalSource.KNOWLEDGE_GRAPH),
                        evidence("memory-linked", RetrievalSource.MEMORY)
                    )
                }
            ),
            clock
        )

        val result = service.retrieve(
            query(
                setOf(RetrievalSource.MEMORY, RetrievalSource.KNOWLEDGE_GRAPH),
                limit = 10,
                perSourceLimit = 5
            )
        )

        assertEquals(5, result.evidence.count { it.source == RetrievalSource.MEMORY })
        assertTrue(result.evidence.any { it.id == "memory-linked" })
        assertFalse(result.evidence.any { it.id == "native-5" })
    }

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
    @Test
    fun exactRecordAllowlistFiltersGraphLinkedEvidenceAtCoordinatorBoundary() = runBlocking {
        val graphProvider = object : RetrievalProvider {
            override val source = RetrievalSource.KNOWLEDGE_GRAPH
            override suspend fun retrieve(query: RetrievalQuery): List<RetrievalEvidence> = listOf(
                evidence("selected-doc", RetrievalSource.DOCUMENTS).copy(
                    sourceRecordId = "doc-1", graphLinked = true
                ),
                evidence("other-doc", RetrievalSource.DOCUMENTS).copy(
                    sourceRecordId = "doc-2", graphLinked = true
                )
            )
        }
        val service = DefaultRetrievalService(listOf(graphProvider), clock)
        val response = service.retrieve(
            RetrievalQuery(
                text = "selected material",
                allowedSources = setOf(RetrievalSource.KNOWLEDGE_GRAPH, RetrievalSource.DOCUMENTS),
                selectedRecordIdsBySource = mapOf(RetrievalSource.DOCUMENTS to setOf("doc-1"))
            )
        )
        assertEquals(listOf("selected-doc"), response.evidence.map { it.id })
    }

    @Test
    fun queryRejectsExactSelectionsOutsideAllowedSourcesAndOversizedSets() {
        assertIllegalArgument {
            RetrievalQuery(
                text = "study",
                allowedSources = setOf(RetrievalSource.DOCUMENTS),
                selectedRecordIdsBySource = mapOf(RetrievalSource.VAULT to setOf("vault-note"))
            )
        }
        assertIllegalArgument {
            RetrievalQuery(
                text = "study",
                allowedSources = setOf(RetrievalSource.DOCUMENTS),
                selectedRecordIdsBySource = mapOf(
                    RetrievalSource.DOCUMENTS to (1..101).map { "doc-$it" }.toSet()
                )
            )
        }
        assertIllegalArgument {
            RetrievalQuery(
                text = "study",
                allowedSources = setOf(RetrievalSource.DOCUMENTS),
                selectedRecordIdsBySource = mapOf(RetrievalSource.DOCUMENTS to setOf(" "))
            )
        }
    }

    @Test
    fun exactDocumentAllowlistFiltersNativeLibraryEvidenceAtCoordinatorBoundary() = runBlocking {
        val documents = provider(RetrievalSource.DOCUMENTS) {
            listOf(
                evidence("library-selected", RetrievalSource.DOCUMENTS).copy(sourceRecordId = "document-1"),
                evidence("library-unselected", RetrievalSource.DOCUMENTS).copy(sourceRecordId = "document-2")
            )
        }
        val service = DefaultRetrievalService(listOf(documents), clock)
        val response = service.retrieve(
            RetrievalQuery(
                text = "selected Library record",
                allowedSources = setOf(RetrievalSource.DOCUMENTS),
                selectedRecordIdsBySource = mapOf(RetrievalSource.DOCUMENTS to setOf("document-1"))
            )
        )
        assertEquals(listOf("library-selected"), response.evidence.map { it.id })
    }


}
