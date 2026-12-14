package com.irminsul.codex.domain.retrieval

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Deterministic, synthetic ranking fixture. This evaluates rank fusion independently
 * of a hosted embedding provider so CI remains reproducible and sends no user data.
 */
class HybridRetrievalQualityEvaluationTest {
    @Test
    fun reciprocalRankFusionImprovesTopTwoRecallOverEitherSingleMethodBaseline() {
        val lexical = listOf(
            evidence("answer-a", RetrievalMethod.LEXICAL),
            evidence("noise-1", RetrievalMethod.LEXICAL),
            evidence("answer-b", RetrievalMethod.LEXICAL),
            evidence("noise-2", RetrievalMethod.LEXICAL)
        )
        val semantic = listOf(
            evidence("answer-b", RetrievalMethod.SEMANTIC),
            evidence("noise-2", RetrievalMethod.SEMANTIC),
            evidence("answer-a", RetrievalMethod.SEMANTIC),
            evidence("noise-1", RetrievalMethod.SEMANTIC)
        )
        val relevant = setOf("answer-a", "answer-b")

        val lexicalRecall = recallAt(lexical, relevant, k = 2)
        val semanticRecall = recallAt(semantic, relevant, k = 2)
        val fused = HybridRetrievalRanker.rank(lexical + semantic)
        val fusedRecall = recallAt(fused, relevant, k = 2)
        val fusedMrr = reciprocalRank(fused, relevant)

        assertEquals(0.5f, lexicalRecall, 0.0001f)
        assertEquals(0.5f, semanticRecall, 0.0001f)
        assertEquals(1f, fusedRecall, 0.0001f)
        assertEquals(1f, fusedMrr, 0.0001f)
        assertTrue("Fusion must not rank either known-relevant record below both noise records.",
            fused.take(2).map { it.id }.toSet().containsAll(relevant))
    }

    private fun evidence(id: String, method: RetrievalMethod) = RetrievalEvidence(
        id = id,
        source = RetrievalSource.MEMORY,
        sourceRecordId = id,
        title = id,
        excerpt = "Synthetic evaluation record $id",
        method = method,
        score = 0.5f,
        state = RetrievalEvidenceState.USER_CONFIRMED,
        provenance = "SYNTHETIC_RANKING_EVALUATION"
    )

    private fun recallAt(
        ranked: List<RetrievalEvidence>,
        relevant: Set<String>,
        k: Int
    ): Float = ranked.take(k).count { it.id in relevant }.toFloat() / relevant.size

    private fun reciprocalRank(
        ranked: List<RetrievalEvidence>,
        relevant: Set<String>
    ): Float = 1f / (ranked.indexOfFirst { it.id in relevant } + 1).takeIf { it > 0 }!!
}
