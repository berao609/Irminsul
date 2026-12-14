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
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class HybridGraphRetrievalServiceTest {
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
    fun semanticCandidatesImproveARelevantRecordOverALexicalNoiseLead() = runBlocking {
        val index = com.irminsul.codex.domain.retrieval.InMemoryVectorIndex()
        val source = MutableSemanticSource().apply {
            documents = listOf(
                document("memory:noise", "noise-r1", "budget planning"),
                document("memory:relevant", "relevant-r1", "alpha project launch")
            )
        }
        val embedder = object : EmbeddingGenerator {
            override suspend fun embed(texts: List<String>, modelId: String): List<EmbeddingVector> =
                texts.map { text ->
                    if ("alpha" in text.lowercase()) {
                        EmbeddingVector(modelId, listOf(1f, 0f))
                    } else {
                        EmbeddingVector(modelId, listOf(0f, 1f))
                    }
                }
        }
        val noise = RetrievalEvidence(
            id = "memory:noise",
            source = RetrievalSource.MEMORY,
            sourceRecordId = "memory:noise",
            title = "Budget planning",
            excerpt = "Budget planning notes.",
            method = RetrievalMethod.LEXICAL,
            score = 0.9f,
            state = RetrievalEvidenceState.USER_CONFIRMED,
            provenance = "SYNTHETIC_EVALUATION"
        )
        val relevant = RetrievalEvidence(
            id = "memory:relevant",
            source = RetrievalSource.MEMORY,
            sourceRecordId = "memory:relevant",
            title = "Alpha project",
            excerpt = "Alpha project launch notes.",
            method = RetrievalMethod.LEXICAL,
            score = 0.8f,
            state = RetrievalEvidenceState.USER_CONFIRMED,
            provenance = "SYNTHETIC_EVALUATION"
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
                    evidence = listOf(noise, relevant),
                    sourceOutcomes = listOf(
                        RetrievalSourceOutcome(RetrievalSource.MEMORY, RetrievalSourceState.SEARCHED, 2)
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

        assertEquals("memory:relevant", response.evidence.first().id)
        assertEquals(2, response.evidence.size)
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


    private fun lexicalService(
        block: suspend (RetrievalQuery) -> RetrievalResponse
    ): RetrievalService = object : RetrievalService {
        override suspend fun retrieve(query: RetrievalQuery): RetrievalResponse = block(query)
    }

    private class RecordingEmbedder : EmbeddingGenerator {
        var documentBatchCount = 0
        var callCount = 0
        override suspend fun embed(texts: List<String>, modelId: String): List<EmbeddingVector> {
            callCount++
            if (texts.all { it.startsWith("document:") }) documentBatchCount++
            return texts.map { EmbeddingVector(modelId, listOf(1f, 0f)) }
        }
    }

    private class MutableSemanticSource : CanonicalSemanticIndexSource {
        override val source = RetrievalSource.MEMORY
        var documents = listOf(document("memory:one", "revision-1", "original source"))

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

        override suspend fun snapshot(): List<SemanticIndexDocument> = documents
        override suspend fun currentRevision(sourceRecordId: String): String? =
            documents.firstOrNull { it.evidence.sourceRecordId == sourceRecordId }?.sourceRevision
    }
}
