package com.irminsul.codex.domain.retrieval

/**
 * Reciprocal-rank fusion across independent retrieval methods. Raw lexical,
 * semantic, structured, and graph scores are never compared directly.
 */
object HybridRetrievalRanker {
    fun rank(
        evidence: List<RetrievalEvidence>,
        rrfConstant: Int = DEFAULT_RRF_CONSTANT
    ): List<RetrievalEvidence> {
        require(rrfConstant > 0)
        val unique = evidence.distinctBy { it.id }
        if (unique.size < 2) return unique

        // Keep one candidate per ID for output, but preserve that candidate's
        // independent rank in every retrieval method for reciprocal-rank fusion.
        val rankings = evidence.groupBy { it.method }.values.map { it.distinctBy(RetrievalEvidence::id) }
        val fusedScores = mutableMapOf<String, Float>()
        rankings.forEach { ranking ->
            ranking.forEachIndexed { index, item ->
                val contribution = 1f / (rrfConstant + index + 1f)
                fusedScores[item.id] = (fusedScores[item.id] ?: 0f) + contribution
            }
        }

        return unique.sortedWith(
            compareByDescending<RetrievalEvidence> { fusedScores[it.id] ?: 0f }
                .thenBy { it.source.ordinal }
                .thenBy { it.id }
        )
    }

    const val DEFAULT_RRF_CONSTANT = 60
}
