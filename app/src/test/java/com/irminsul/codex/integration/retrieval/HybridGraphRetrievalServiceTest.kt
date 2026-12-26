package com.irminsul.codex.integration.retrieval

import com.irminsul.codex.domain.retrieval.EmbeddingGenerator
import com.irminsul.codex.domain.retrieval.EmbeddingVector
import com.irminsul.codex.domain.retrieval.RetrievalEvidence
import com.irminsul.codex.domain.retrieval.RetrievalEvidenceState
import com.irminsul.codex.domain.retrieval.RetrievalMethod
import com.irminsul.codex.domain.retrieval.RetrievalQuery
import com.irminsul.codex.domain.retrieval.RetrievalResponse
import com.irminsul.codex.domain.retrieval.RetrievalService
import com.irminsul.codex.domain.retrieval.RetrievalSource
import com.irminsul.codex.domain.retrieval.RetrievalSourceOutcome
import com.irminsul.codex.domain.retrieval.RetrievalSourceState
import com.irminsul.codex.domain.retrieval.SemanticIndexDocument
import com.irminsul.codex.domain.retrieval.RevisionAwareVectorIndex
import com.irminsul.codex.domain.retrieval.VectorIndexRecord
import com.irminsul.codex.domain.retrieval.VectorSearchRequest
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.coroutines.sync.Mutex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class HybridGraphRetrievalServiceTest {
    @Test
    fun emptySourceAllowlistDoesNotInvokeAnyRetrievalProvider() = runBlocking {
        val index = com.irminsul.codex.domain.retrieval.InMemoryVectorIndex()
        val source = MutableSemanticSource()
        val embedder = RecordingEmbedder()
        var lexicalCalled = false
        val service = HybridGraphRetrievalService(
            lexical = lexicalService { query ->
                lexicalCalled = true
                RetrievalResponse(
                    query.text,
                    Instant.EPOCH,
                    listOf(source.documents.single().evidence.copy(method = RetrievalMethod.LEXICAL, score = 0.9f)),
                    listOf(RetrievalSourceOutcome(RetrievalSource.MEMORY, RetrievalSourceState.SEARCHED, 1))
                )
            },
            embedder = embedder,
            index = index,
            indexing = CanonicalSemanticIndexCoordinator(listOf(source), embedder, index),
            configuration = {
                EmbeddingEndpointConfiguration("https://api.example.org/v1", "embedding-model", "test-key")
            }
        )

        val response = service.retrieve(RetrievalQuery("private question", emptySet()))

        assertTrue(response.evidence.isEmpty())
        assertTrue(response.sourceOutcomes.isEmpty())
        assertTrue("No lexical source may run without an explicit source allowlist.", !lexicalCalled)
        assertEquals(0, embedder.callCount)
        assertEquals(0, index.size())
    }

    @Test
    fun selectedSourcesAreReconciledIncrementallyAndDeletedOrChangedHitsAreNeverReturnedStale() = runBlocking {
        val index = com.irminsul.codex.domain.retrieval.InMemoryVectorIndex()
        val source = MutableSemanticSource()
        val embedder = RecordingEmbedder()
        val coordinator = CanonicalSemanticIndexCoordinator(listOf(source), embedder, index)
        val config = EmbeddingEndpointConfiguration(
            endpoint = "https://api.example.org/v1",
            modelId = "embedding-model",
            apiKey = "test-key"
        )
        val service = HybridGraphRetrievalService(
            lexical = lexicalService { query ->
                RetrievalResponse(
                    query = query.text,
                    generatedAt = Instant.EPOCH,
                    evidence = emptyList(),
                    sourceOutcomes = listOf(
                        RetrievalSourceOutcome(RetrievalSource.MEMORY, RetrievalSourceState.SEARCHED)
                    )
                )
            },
            embedder = embedder,
            index = index,
            indexing = coordinator,
            configuration = { config }
        )
        val query = RetrievalQuery("find the saved decision", setOf(RetrievalSource.MEMORY))

        val first = service.retrieve(query)
        assertEquals(listOf("memory:one"), first.evidence.map { it.id })
        assertEquals(1, embedder.documentBatchCount)

        // An unchanged revision reuses its existing vector rather than sending the
        // same canonical content to the embedding provider again.
        service.retrieve(query)
        assertEquals(1, embedder.documentBatchCount)

        source.documents = listOf(source.document("memory:one", "revision-2", "updated source"))
        val changed = service.retrieve(query)
        assertEquals(listOf("memory:one"), changed.evidence.map { it.id })
        assertEquals(2, embedder.documentBatchCount)
        assertEquals("revision-2", index.readSourceSnapshot(RetrievalSource.MEMORY, config.indexModelId).single().sourceRevision)

        source.documents = emptyList()
        val deleted = service.retrieve(query)
        assertTrue(deleted.evidence.isEmpty())
        assertTrue(index.readSourceSnapshot(RetrievalSource.MEMORY, config.indexModelId).isEmpty())
    }



    @Test
    fun previouslyIndexedUnselectedSourceCannotLeakIntoSemanticOrLexicalResults() = runBlocking {
        val index = com.irminsul.codex.domain.retrieval.InMemoryVectorIndex()
        val memory = MutableSemanticSource(RetrievalSource.MEMORY, "memory:one")
        val graph = MutableSemanticSource(RetrievalSource.KNOWLEDGE_GRAPH, "graph:one")
        val embedder = RecordingEmbedder()
        val coordinator = CanonicalSemanticIndexCoordinator(listOf(memory, graph), embedder, index)
        val config = EmbeddingEndpointConfiguration(
            endpoint = "https://api.example.org/v1",
            modelId = "embedding-model",
            apiKey = "test-key"
        )
        // Simulate a prior, broader-consent turn that left both source families indexed.
        coordinator.reconcile(setOf(RetrievalSource.MEMORY, RetrievalSource.KNOWLEDGE_GRAPH), config.indexModelId)
        assertEquals(1, index.readSourceSnapshot(RetrievalSource.MEMORY, config.indexModelId).size)
        assertEquals(1, index.readSourceSnapshot(RetrievalSource.KNOWLEDGE_GRAPH, config.indexModelId).size)

        val graphLexicalEvidence = graph.documents.single().evidence.copy(
            method = RetrievalMethod.LEXICAL,
            score = 0.9f
        )
        val service = HybridGraphRetrievalService(
            lexical = lexicalService { query ->
                RetrievalResponse(
                    query.text,
                    Instant.EPOCH,
                    listOf(graphLexicalEvidence),
                    listOf(
                        RetrievalSourceOutcome(RetrievalSource.MEMORY, RetrievalSourceState.SEARCHED),
                        RetrievalSourceOutcome(RetrievalSource.KNOWLEDGE_GRAPH, RetrievalSourceState.SEARCHED, 1)
                    )
                )
            },
            embedder = embedder,
            index = index,
            indexing = coordinator,
            configuration = { config }
        )

        val response = service.retrieve(
            RetrievalQuery("only my saved memories", setOf(RetrievalSource.MEMORY))
        )

        assertTrue(response.evidence.all { it.source == RetrievalSource.MEMORY })
        assertTrue(response.evidence.none { it.id == "graph:one" })
        assertEquals(listOf(RetrievalSource.MEMORY), response.sourceOutcomes.map { it.source })
        // The old graph vector remains stored, but is not searched or exposed by this turn.
        assertEquals(1, index.readSourceSnapshot(RetrievalSource.KNOWLEDGE_GRAPH, config.indexModelId).size)
    }

    @Test
    fun exactSelectedRecordAllowlistFiltersBothLexicalAndSemanticCandidates() = runBlocking {
        val index = com.irminsul.codex.domain.retrieval.InMemoryVectorIndex()
        val source = MutableSemanticSource(RetrievalSource.DOCUMENTS, "doc-selected").apply {
            documents = listOf(
                document("doc-selected", "selected-r1", "the selected source contains the answer"),
                document("doc-unselected", "unselected-r1", "the unselected source contains the answer")
            )
        }
        val embedder = RecordingEmbedder()
        val config = EmbeddingEndpointConfiguration(
            "https://api.example.org/v1", "embedding-model", "test-key"
        )
        val lexicalEvidence = source.documents.map { document ->
            document.evidence.copy(method = RetrievalMethod.LEXICAL, score = 0.9f)
        }
        val service = HybridGraphRetrievalService(
            lexical = lexicalService { query ->
                // Deliberately return an over-broad lexical response to verify
                // that the hybrid boundary independently enforces the allowlist.
                RetrievalResponse(
                    query.text,
                    Instant.EPOCH,
                    lexicalEvidence,
                    listOf(RetrievalSourceOutcome(RetrievalSource.DOCUMENTS, RetrievalSourceState.SEARCHED, 2))
                )
            },
            embedder = embedder,
            index = index,
            indexing = CanonicalSemanticIndexCoordinator(listOf(source), embedder, index),
            configuration = { config }
        )

        val response = service.retrieve(
            RetrievalQuery(
                text = "find the answer",
                allowedSources = setOf(RetrievalSource.DOCUMENTS),
                selectedRecordIdsBySource = mapOf(
                    RetrievalSource.DOCUMENTS to setOf("doc-selected")
                )
            )
        )

        assertEquals(setOf("doc-selected"), response.evidence.map { it.sourceRecordId }.toSet())
        assertTrue(response.evidence.none { it.sourceRecordId == "doc-unselected" })
        assertEquals(
            listOf("document:the selected source contains the answer"),
            embedder.embeddedDocumentTexts
        )
        assertEquals(
            setOf("doc-selected"),
            index.readSourceSnapshot(RetrievalSource.DOCUMENTS, config.indexModelId)
                .map { it.evidence.sourceRecordId }.toSet()
        )
    }

    @Test
    fun semanticRetrievalWaitsForSharedConsentGateBeforeReadingConfigurationOrIndexing() = runBlocking {
        val index = com.irminsul.codex.domain.retrieval.InMemoryVectorIndex()
        val source = MutableSemanticSource()
        val embedder = RecordingEmbedder()
        val accessLock = Mutex(locked = true)
        val config = EmbeddingEndpointConfiguration(
            endpoint = "https://api.example.org/v1",
            modelId = "embedding-model",
            apiKey = "test-key"
        )
        val service = HybridGraphRetrievalService(
            lexical = lexicalService { query ->
                RetrievalResponse(query.text, Instant.EPOCH, emptyList(), emptyList())
            },
            embedder = embedder,
            index = index,
            indexing = CanonicalSemanticIndexCoordinator(listOf(source), embedder, index),
            configuration = { config },
            accessLock = accessLock
        )
        val retrieval = async {
            service.retrieve(RetrievalQuery("local question", setOf(RetrievalSource.MEMORY)))
        }

        yield()
        assertEquals("No semantic work may start while consent mutation owns the gate.", 0, embedder.callCount)
        accessLock.unlock()
        retrieval.await()
        assertTrue("Semantic work resumes after the settings operation releases the gate.", embedder.callCount > 0)
    }

    @Test
    fun failedCanonicalScanRetainsPreviouslyIndexedSnapshot() = runBlocking {
        val index = com.irminsul.codex.domain.retrieval.InMemoryVectorIndex()
        val source = MutableSemanticSource()
        val embedder = RecordingEmbedder()
        val config = EmbeddingEndpointConfiguration("https://api.example.org/v1", "embedding-model", "test-key")
        val service = HybridGraphRetrievalService(
            lexical = lexicalService { query -> RetrievalResponse(query.text, Instant.EPOCH, emptyList(), emptyList()) },
            embedder = embedder,
            index = index,
            indexing = CanonicalSemanticIndexCoordinator(listOf(source), embedder, index),
            configuration = { config }
        )
        val query = RetrievalQuery("saved decision", setOf(RetrievalSource.MEMORY))
        service.retrieve(query)
        val before = index.readSourceSnapshot(RetrievalSource.MEMORY, config.indexModelId)
        assertEquals(1, before.size)
        source.failSnapshot = true
        val response = service.retrieve(query)
        val after = index.readSourceSnapshot(RetrievalSource.MEMORY, config.indexModelId)
        assertEquals(before, after)
        assertEquals(listOf("memory:one"), response.evidence.map { it.id })
    }
    @Test
    fun semanticCandidatesImproveRelevantRecallAgainstComplementaryLexicalNoise() = runBlocking {
        val index = com.irminsul.codex.domain.retrieval.InMemoryVectorIndex()
        val source = MutableSemanticSource().apply {
            documents = listOf(
                document("memory:relevant-a", "relevant-a-r1", "alpha project plan"),
                document("memory:noise-x", "noise-x-r1", "budget"),
                document("memory:relevant-b", "relevant-b-r1", "alpha project launch"),
                document("memory:noise-y", "noise-y-r1", "planning")
            )
        }
        val embedder = object : EmbeddingGenerator {
            override suspend fun embed(texts: List<String>, modelId: String): List<EmbeddingVector> =
                texts.map { text ->
                    val vector = when {
                        "planning" in text.lowercase() -> listOf(0.9f, 0.43589f)
                        "plan" in text.lowercase() -> listOf(0.8f, 0.6f)
                        "budget" in text.lowercase() -> listOf(0f, 1f)
                        else -> listOf(1f, 0f)
                    }
                    EmbeddingVector(modelId, vector)
                }
        }
        fun lexical(id: String, title: String, score: Float) = RetrievalEvidence(
            id = id,
            source = RetrievalSource.MEMORY,
            sourceRecordId = id,
            title = title,
            excerpt = "Synthetic retrieval evaluation record.",
            method = RetrievalMethod.LEXICAL,
            score = score,
            state = RetrievalEvidenceState.USER_CONFIRMED,
            provenance = "SYNTHETIC_EVALUATION"
        )
        val lexical = listOf(
            lexical("memory:relevant-a", "Alpha project plan", 0.9f),
            lexical("memory:noise-x", "Budget", 0.85f),
            lexical("memory:relevant-b", "Alpha project launch", 0.8f),
            lexical("memory:noise-y", "Planning", 0.7f)
        )
        val config = EmbeddingEndpointConfiguration(
            endpoint = "https://api.example.org/v1",
            modelId = "evaluation-model",
            apiKey = "synthetic-only"
        )
        val service = HybridGraphRetrievalService(
            lexical = lexicalService { query ->
                RetrievalResponse(
                    query = query.text,
                    generatedAt = Instant.EPOCH,
                    evidence = lexical,
                    sourceOutcomes = listOf(
                        RetrievalSourceOutcome(RetrievalSource.MEMORY, RetrievalSourceState.SEARCHED, lexical.size)
                    )
                )
            },
            embedder = embedder,
            index = index,
            indexing = CanonicalSemanticIndexCoordinator(listOf(source), embedder, index),
            configuration = { config }
        )

        val response = service.retrieve(
            RetrievalQuery("alpha project", setOf(RetrievalSource.MEMORY), limit = 2)
        )

        assertEquals(
            setOf("memory:relevant-a", "memory:relevant-b"),
            response.evidence.map { it.id }.toSet()
        )
    }

    @Test
    fun semanticEmbeddingIsNeverCalledWithoutExplicitConsentConfiguration() = runBlocking {
        val index = com.irminsul.codex.domain.retrieval.InMemoryVectorIndex()
        val embedder = RecordingEmbedder()
        val lexicalEvidence = RetrievalEvidence(
            id = "memory:lexical",
            source = RetrievalSource.MEMORY,
            sourceRecordId = "lexical",
            title = "Canonical result",
            excerpt = "Local retrieval remains available.",
            method = RetrievalMethod.LEXICAL,
            score = 0.8f,
            state = RetrievalEvidenceState.USER_CONFIRMED,
            provenance = "LOCAL_TEST"
        )
        val service = HybridGraphRetrievalService(
            lexical = lexicalService { query ->
                RetrievalResponse(
                    query = query.text,
                    generatedAt = Instant.EPOCH,
                    evidence = listOf(lexicalEvidence),
                    sourceOutcomes = listOf(
                        RetrievalSourceOutcome(RetrievalSource.MEMORY, RetrievalSourceState.SEARCHED, 1)
                    )
                )
            },
            embedder = embedder,
            index = index,
            indexing = CanonicalSemanticIndexCoordinator(emptyList(), embedder, index),
            configuration = { null }
        )

        val response = service.retrieve(
            RetrievalQuery("private local question", setOf(RetrievalSource.MEMORY))
        )

        assertEquals(listOf(lexicalEvidence), response.evidence)
        assertEquals(0, embedder.callCount)
    }

    @Test
    fun semanticFreshnessValidationUsesOneBatchPerSourceInsteadOfOneLookupPerHit() = runBlocking {
        val index = com.irminsul.codex.domain.retrieval.InMemoryVectorIndex()
        val source = MutableSemanticSource()
        source.documents = listOf(
            source.document("memory:first", "revision-1", "first source"),
            source.document("memory:second", "revision-1", "second source"),
            source.document("memory:third", "revision-1", "third source")
        )
        val embedder = RecordingEmbedder()
        val config = EmbeddingEndpointConfiguration(
            "https://api.example.org/v1", "embedding-model", "test-key"
        )
        val service = HybridGraphRetrievalService(
            lexical = lexicalService { query ->
                RetrievalResponse(query.text, Instant.EPOCH, emptyList(), emptyList())
            },
            embedder = embedder,
            index = index,
            indexing = CanonicalSemanticIndexCoordinator(listOf(source), embedder, index),
            configuration = { config }
        )

        val response = service.retrieve(
            RetrievalQuery("source", setOf(RetrievalSource.MEMORY), limit = 10)
        )

        assertEquals(3, response.evidence.size)
        assertEquals(1, source.batchRevisionCalls)
        assertEquals(0, source.singleRevisionCalls)
    }

    @Test
    fun endpointOrModelChangesUseDifferentEncryptedIndexNamespaces() {
        val first = EmbeddingEndpointConfiguration(
            "https://api.example.org/v1", "embedding-model-a", "test-key"
        )
        val otherEndpoint = EmbeddingEndpointConfiguration(
            "https://other.example.org/v1", "embedding-model-a", "test-key"
        )
        val otherModel = EmbeddingEndpointConfiguration(
            "https://api.example.org/v1", "embedding-model-b", "test-key"
        )
        assertTrue(first.indexModelId != otherEndpoint.indexModelId)
        assertTrue(first.indexModelId != otherModel.indexModelId)
    }


    @Test
    fun deletedCanonicalRecordIsHiddenWhenReconciliationFailsAndPurgedAfterSuccessfulScan() = runBlocking {
        val index = com.irminsul.codex.domain.retrieval.InMemoryVectorIndex()
        val source = MutableSemanticSource()
        val embedder = RecordingEmbedder()
        val config = EmbeddingEndpointConfiguration(
            endpoint = "https://api.example.org/v1",
            modelId = "embedding-model",
            apiKey = "test-key"
        )
        val service = HybridGraphRetrievalService(
            lexical = lexicalService { query ->
                RetrievalResponse(query.text, Instant.EPOCH, emptyList(), emptyList())
            },
            embedder = embedder,
            index = index,
            indexing = CanonicalSemanticIndexCoordinator(listOf(source), embedder, index),
            configuration = { config }
        )
        val query = RetrievalQuery("deleted decision", setOf(RetrievalSource.MEMORY))

        service.retrieve(query)
        assertEquals(1, index.readSourceSnapshot(RetrievalSource.MEMORY, config.indexModelId).size)

        // A failed source scan must retain the last durable snapshot, but its
        // canonical revision lookup must still prevent a deleted record from
        // being returned as a semantic hit.
        source.documents = emptyList()
        source.failSnapshot = true
        val duringFailure = service.retrieve(query)
        assertTrue(duringFailure.evidence.isEmpty())
        assertEquals(1, index.readSourceSnapshot(RetrievalSource.MEMORY, config.indexModelId).size)

        // The next successful demand-driven reconciliation removes the stale
        // derived vector. No continuous/background watcher is implied.
        source.failSnapshot = false
        val afterRecovery = service.retrieve(query)
        assertTrue(afterRecovery.evidence.isEmpty())
        assertTrue(index.readSourceSnapshot(RetrievalSource.MEMORY, config.indexModelId).isEmpty())
    }

    private fun lexicalService(
        block: suspend (RetrievalQuery) -> RetrievalResponse
    ): RetrievalService = object : RetrievalService {
        override suspend fun retrieve(query: RetrievalQuery): RetrievalResponse = block(query)
    }

    private class RecordingEmbedder : EmbeddingGenerator {
        var documentBatchCount = 0
        var callCount = 0
        val embeddedDocumentTexts = mutableListOf<String>()
        override suspend fun embed(texts: List<String>, modelId: String): List<EmbeddingVector> {
            callCount++
            if (texts.all { it.startsWith("document:") }) {
                documentBatchCount++
                embeddedDocumentTexts += texts
            }
            return texts.map { EmbeddingVector(modelId, listOf(1f, 0f)) }
        }
    }

    private class MutableSemanticSource(
        override val source: RetrievalSource = RetrievalSource.MEMORY,
        initialId: String = "memory:one"
    ) : CanonicalSemanticIndexSource {
        var documents = listOf(document(initialId, "revision-1", "original source"))
        var failSnapshot = false
        var batchRevisionCalls = 0
        var singleRevisionCalls = 0

        fun document(id: String, revision: String, text: String) = SemanticIndexDocument(
            evidence = RetrievalEvidence(
                id = id,
                source = source,
                sourceRecordId = id,
                title = "Saved decision",
                excerpt = text,
                method = RetrievalMethod.SEMANTIC,
                score = 0f,
                state = RetrievalEvidenceState.USER_CONFIRMED,
                provenance = "TEST"
            ),
            sourceRevision = revision,
            text = "document:$text"
        )

        override suspend fun snapshot(): List<SemanticIndexDocument> {
            check(!failSnapshot) { "Canonical source scan failed." }
            return documents
        }
        override suspend fun currentRevision(sourceRecordId: String): String? {
            singleRevisionCalls++
            return documents.firstOrNull { it.evidence.sourceRecordId == sourceRecordId }?.sourceRevision
        }

        override suspend fun currentRevisions(sourceRecordIds: Set<String>): Map<String, String> {
            batchRevisionCalls++
            return documents.filter { it.evidence.sourceRecordId in sourceRecordIds }
                .associate { it.evidence.sourceRecordId to it.sourceRevision }
        }
    }
}
