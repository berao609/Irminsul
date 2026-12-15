package com.irminsul.codex.domain.retrieval

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HybridGraphRagFoundationTest {
    @Test
    fun vectorIndexRanksByCosineAndFiltersUnauthorizedSources() = runBlocking {
        val index = InMemoryVectorIndex()
        index.replaceSourceSnapshot(
            RetrievalSource.MEMORY,
            "embed-v1",
            listOf(
                record("memory:close", RetrievalSource.MEMORY, listOf(1f, 0f)),
                record("memory:orthogonal", RetrievalSource.MEMORY, listOf(0f, 1f))
            )
        )
        index.replaceSourceSnapshot(
            RetrievalSource.VAULT,
            "embed-v1",
            listOf(record("vault:match", RetrievalSource.VAULT, listOf(1f, 0f)))
        )

        val results = index.search(
            VectorSearchRequest(
                queryEmbedding = EmbeddingVector("embed-v1", listOf(1f, 0f)),
                modelId = "embed-v1",
                allowedSources = setOf(RetrievalSource.MEMORY),
                limit = 5
            )
        )

        assertEquals(listOf("memory:close"), results.map { it.id })
        assertEquals(RetrievalMethod.SEMANTIC, results.single().method)
    }

    @Test
    fun replacingSourceSnapshotRemovesStaleVectorsAtomically() = runBlocking {
        val index = InMemoryVectorIndex()
        index.replaceSourceSnapshot(
            RetrievalSource.VAULT,
            "embed-v1",
            listOf(record("vault:old", RetrievalSource.VAULT, listOf(1f, 0f)))
        )
        index.replaceSourceSnapshot(
            RetrievalSource.VAULT,
            "embed-v1",
            listOf(record("vault:new", RetrievalSource.VAULT, listOf(0f, 1f)))
        )

        assertEquals(1, index.size())
        val results = index.search(
            VectorSearchRequest(
                EmbeddingVector("embed-v1", listOf(1f, 0f)),
                "embed-v1",
                setOf(RetrievalSource.VAULT),
                5
            )
        )
        assertTrue(results.isEmpty())
    }

    @Test
    fun failedEmbeddingRebuildKeepsPreviousSnapshot() = runBlocking {
        val index = InMemoryVectorIndex()
        index.replaceSourceSnapshot(
            RetrievalSource.MEMORY,
            "embed-v1",
            listOf(record("memory:existing", RetrievalSource.MEMORY, listOf(1f, 0f)))
        )
        val service = SemanticIndexingService(
            embedder = EmbeddingGenerator { _, _ -> error("provider unavailable") },
            index = index
        )

        try {
            service.rebuild(
                RetrievalSource.MEMORY,
                "embed-v1",
                listOf(
                    SemanticIndexDocument(
                        evidence("memory:new", RetrievalSource.MEMORY),
                        "revision-2",
                        "new canonical source content"
                    )
                )
            )
        } catch (_: IllegalStateException) {
            // The failed provider call must not replace the existing snapshot.
        }

        assertEquals(1, index.size())
        assertTrue(index.search(
            VectorSearchRequest(
                EmbeddingVector("embed-v1", listOf(1f, 0f)),
                "embed-v1",
                setOf(RetrievalSource.MEMORY),
                5
            )
        ).any { it.id == "memory:existing" })
    }

    @Test
    fun semanticProviderRejectsChangedAndDeletedCanonicalSourceRevisions() = runBlocking {
        val index = InMemoryVectorIndex()
        val sourceEvidence = evidence("memory:revisioned", RetrievalSource.MEMORY)
        index.replaceSourceSnapshot(
            RetrievalSource.MEMORY,
            "embed-v1",
            listOf(VectorIndexRecord(
                sourceEvidence,
                "revision-1",
                EmbeddingVector("embed-v1", listOf(1f, 0f))
            ))
        )
        val embedder = EmbeddingGenerator { _, model ->
            listOf(EmbeddingVector(model, listOf(1f, 0f)))
        }
        val changedProvider = SemanticRetrievalProvider(
            RetrievalSource.MEMORY,
            embedder,
            index,
            "embed-v1",
            currentRevision = { "revision-2" }
        )
        val deletedProvider = SemanticRetrievalProvider(
            RetrievalSource.MEMORY,
            embedder,
            index,
            "embed-v1",
            currentRevision = { null }
        )
        val query = RetrievalQuery("same topic", setOf(RetrievalSource.MEMORY))
        assertTrue(changedProvider.retrieve(query).isEmpty())
        assertTrue(deletedProvider.retrieve(query).isEmpty())

        val currentProvider = SemanticRetrievalProvider(
            RetrievalSource.MEMORY,
            embedder,
            index,
            "embed-v1",
            currentRevision = { "revision-1" }
        )
        assertEquals(sourceEvidence.id, currentProvider.retrieve(query).single().id)
    }

    @Test
    fun hybridRankerCombinesMethodRankingsWithoutComparingRawScores() {
        val lexicalFirst = evidence("a", RetrievalSource.MEMORY, RetrievalMethod.LEXICAL, 0.2f)
        val semanticFirst = evidence("b", RetrievalSource.MEMORY, RetrievalMethod.SEMANTIC, 0.99f)
        val corroborated = evidence("c", RetrievalSource.MEMORY, RetrievalMethod.LEXICAL, 0.1f)

        val ranked = HybridRetrievalRanker.rank(
            listOf(lexicalFirst, corroborated, semanticFirst)
        )

        assertEquals("a", ranked.first().id)
        assertEquals(setOf("a", "b", "c"), ranked.map { it.id }.toSet())
    }

    @Test
    fun embeddingVectorsRejectNonFiniteAndCrossModelComparisons() {
        assertFalse(runCatching { EmbeddingVector("model", listOf(Float.NaN)) }.isSuccess)
        val left = EmbeddingVector("model-a", listOf(1f, 0f))
        val right = EmbeddingVector("model-b", listOf(1f, 0f))
        assertFalse(runCatching { left.cosineSimilarity(right) }.isSuccess)
    }

    @Test
    fun stagedRebuildKeepsActiveSnapshotWhenAnEmbeddingBatchFails() = runBlocking {
        val index = InMemoryVectorIndex()
        index.replaceSourceSnapshot(
            RetrievalSource.MEMORY,
            "embed-v1",
            listOf(record("memory:old", RetrievalSource.MEMORY, listOf(1f, 0f)))
        )
        var calls = 0
        val service = SemanticIndexingService(
            embedder = EmbeddingGenerator { texts, model ->
                calls += 1
                if (calls == 2) error("provider unavailable")
                texts.map { EmbeddingVector(model, listOf(1f, 0.25f)) }
            },
            index = index
        )
        val documents = (0 until 40).map { position ->
            SemanticIndexDocument(
                evidence("memory:new-$position", RetrievalSource.MEMORY),
                "revision-$position",
                "canonical content $position"
            )
        }

        assertFalse(runCatching {
            service.rebuild(RetrievalSource.MEMORY, "embed-v1", documents)
        }.isSuccess)
        assertEquals(listOf("memory:old"), index.readSourceSnapshot(
            RetrievalSource.MEMORY, "embed-v1"
        ).map { it.evidence.id })
    }

    @Test
    fun stagedRebuildPublishesOnlyAfterAllBoundedEmbeddingBatchesComplete() = runBlocking {
        val index = InMemoryVectorIndex()
        index.replaceSourceSnapshot(
            RetrievalSource.MEMORY,
            "embed-v1",
            listOf(record("memory:old", RetrievalSource.MEMORY, listOf(1f, 0f)))
        )
        val batchSizes = mutableListOf<Int>()
        val service = SemanticIndexingService(
            embedder = EmbeddingGenerator { texts, model ->
                batchSizes += texts.size
                texts.map { EmbeddingVector(model, listOf(1f, 0.25f)) }
            },
            index = index
        )
        val documents = (0 until 70).map { position ->
            SemanticIndexDocument(
                evidence("memory:new-$position", RetrievalSource.MEMORY),
                "revision-$position",
                "canonical content $position"
            )
        }

        service.rebuild(RetrievalSource.MEMORY, "embed-v1", documents)

        assertEquals(listOf(32, 32, 6), batchSizes)
        assertEquals(70, index.readSourceSnapshot(RetrievalSource.MEMORY, "embed-v1").size)
        assertFalse(index.readSourceSnapshot(RetrievalSource.MEMORY, "embed-v1")
            .any { it.evidence.id == "memory:old" })
    }

    @Test
    fun semanticIndexRejectsMoreThanItsBoundedSourceCapacityBeforeEmbedding() = runBlocking {
        val index = InMemoryVectorIndex()
        var embeddingCalls = 0
        val service = SemanticIndexingService(
            embedder = EmbeddingGenerator { _, _ ->
                embeddingCalls += 1
                error("Embedding must not start for an oversized canonical snapshot.")
            },
            index = index
        )
        val documents = (0..SemanticIndexingService.MAX_DOCUMENTS_PER_REBUILD).map { position ->
            SemanticIndexDocument(
                evidence("memory:bounded-$position", RetrievalSource.MEMORY),
                "revision-$position",
                "bounded canonical content $position"
            )
        }

        assertFalse(runCatching {
            service.rebuild(RetrievalSource.MEMORY, "embed-v1", documents)
        }.isSuccess)
        assertEquals(0, embeddingCalls)
        assertTrue(index.readSourceSnapshot(RetrievalSource.MEMORY, "embed-v1").isEmpty())
    }

    private fun record(id: String, source: RetrievalSource, vector: List<Float>) =
        VectorIndexRecord(
            evidence(id, source),
            "revision-1",
            EmbeddingVector("embed-v1", vector)
        )

    private fun evidence(
        id: String,
        source: RetrievalSource,
        method: RetrievalMethod = RetrievalMethod.LEXICAL,
        score: Float = 0.8f
    ) = RetrievalEvidence(
        id = id,
        source = source,
        sourceRecordId = id,
        title = id,
        excerpt = "Synthetic evidence for $id",
        method = method,
        score = score,
        state = RetrievalEvidenceState.ACCEPTED,
        provenance = "Synthetic test fixture"
    )
}
