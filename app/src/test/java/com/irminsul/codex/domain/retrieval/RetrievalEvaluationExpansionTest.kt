package com.irminsul.codex.domain.retrieval

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Synthetic evaluation controls for structured retrieval dimensions.
 *
 * This is a test-only reference ranker. It does not change or represent the
 * production retrieval coordinator.
 */
class RetrievalEvaluationExpansionTest {
    private data class Document(
        val id: String,
        val title: String,
        val body: String,
        val aliases: Set<String> = emptySet(),
        val metadata: Map<String, String> = emptyMap(),
        val validFrom: LocalDate? = null,
        val validUntil: LocalDate? = null,
        val relatedIds: Set<String> = emptySet()
    )

    private data class QueryCase(
        val query: String,
        val relevantIds: Set<String>,
        val asOf: LocalDate,
        val expandGraph: Boolean = false
    )

    private enum class MatchOrigin { DIRECT, GRAPH_NEIGHBOR }

    private data class RankedDocument(
        val id: String,
        val score: Float,
        val origin: MatchOrigin
    )

    private val evaluationDate = LocalDate.parse("2026-12-09")

    private val corpus = listOf(
        Document(
            id = "night-flower",
            title = "Night-blooming cereus",
            body = "A flower that blooms after sunset.",
            aliases = setOf("Queen of the Night"),
            metadata = mapOf("topic" to "botany")
        ),
        Document(
            id = "retention-old",
            title = "Data retention policy",
            body = "Keep records for seven years.",
            validFrom = LocalDate.parse("2020-01-01"),
            validUntil = LocalDate.parse("2025-12-31")
        ),
        Document(
            id = "retention-current",
            title = "Data retention policy",
            body = "Keep records for five years.",
            validFrom = LocalDate.parse("2026-01-01")
        ),
        Document(
            id = "jordan-finance",
            title = "Jordan Lee",
            body = "Team member and budget reviewer.",
            metadata = mapOf("department" to "finance")
        ),
        Document(
            id = "jordan-legal",
            title = "Jordan Lee",
            body = "Team member and contract reviewer.",
            metadata = mapOf("department" to "legal")
        ),
        Document(
            id = "vault-index",
            title = "Vault index",
            body = "Linked note catalog.",
            relatedIds = setOf("conflict-note")
        ),
        Document(
            id = "conflict-note",
            title = "Conflict resolution",
            body = "Concurrent edit revision recovery."
        ),
        Document(
            id = "aurora-project",
            title = "Aurora",
            body = "Release tracking and delivery status.",
            metadata = mapOf("source" to "project", "kind" to "milestone")
        )
    )

    @Test
    fun aliasTermsRetrieveTheCanonicalDocument() {
        val result = rank(
            QueryCase("queen of the night", setOf("night-flower"), evaluationDate),
            corpus
        )

        assertEquals("night-flower", result.first().id)
        assertEquals(MatchOrigin.DIRECT, result.first().origin)
    }

    @Test
    fun metadataTermsDisambiguateRecordsWithTheSameName() {
        val result = rank(
            QueryCase("Jordan Lee finance", setOf("jordan-finance"), evaluationDate),
            corpus
        )

        assertEquals("jordan-finance", result.first().id)
    }

    @Test
    fun ambiguousNameQueryPreservesBothPlausibleRecords() {
        val query = QueryCase(
            query = "Jordan Lee",
            relevantIds = setOf("jordan-finance", "jordan-legal"),
            asOf = evaluationDate
        )
        val resultIds = rank(query, corpus).take(2).map { it.id }.toSet()

        assertEquals(query.relevantIds, resultIds)
    }

    @Test
    fun temporalFilteringExcludesExpiredEvidence() {
        val result = rank(
            QueryCase("data retention policy", setOf("retention-current"), evaluationDate),
            corpus
        )

        assertEquals("retention-current", result.first().id)
        assertFalse(result.any { it.id == "retention-old" })
    }

    @Test
    fun graphExpansionReturnsRelatedEvidenceWithItsOriginMarked() {
        val query = QueryCase(
            query = "vault linked note",
            relevantIds = setOf("conflict-note"),
            asOf = evaluationDate,
            expandGraph = true
        )
        val result = rank(query, corpus)
        val related = result.single { it.id == "conflict-note" }

        assertEquals(MatchOrigin.GRAPH_NEIGHBOR, related.origin)
    }

    @Test
    fun graphExpansionIsNotImplicit() {
        val query = QueryCase(
            query = "vault linked note",
            relevantIds = setOf("conflict-note"),
            asOf = evaluationDate,
            expandGraph = false
        )

        assertFalse(rank(query, corpus).any { it.id == "conflict-note" })
    }

    private fun rank(query: QueryCase, documents: List<Document>): List<RankedDocument> {
        val terms = RetrievalTextMatcher.terms(query.query)
        if (terms.isEmpty()) return emptyList()

        val eligible = documents.filter { document ->
            (document.validFrom == null || !query.asOf.isBefore(document.validFrom)) &&
                (document.validUntil == null || !query.asOf.isAfter(document.validUntil))
        }
        val directScores = eligible.associate { document ->
            document.id to score(document, terms)
        }.filterValues { it > 0f }

        val results = directScores.map { (id, score) ->
            RankedDocument(id, score, MatchOrigin.DIRECT)
        }.toMutableList()

        if (query.expandGraph) {
            val byId = eligible.associateBy { it.id }
            val neighborScores = directScores.keys
                .flatMap { seedId -> byId[seedId]?.relatedIds.orEmpty() }
                .distinct()
                .filter { neighborId -> neighborId !in directScores }
                .mapNotNull { neighborId ->
                    val seedScore = directScores.entries
                        .filter { (seedId, _) -> byId[seedId]?.relatedIds?.contains(neighborId) == true }
                        .maxOfOrNull { it.value }
                    seedScore?.let {
                        RankedDocument(neighborId, it * GRAPH_NEIGHBOR_WEIGHT, MatchOrigin.GRAPH_NEIGHBOR)
                    }
                }
            results += neighborScores
        }

        return results.sortedWith(
            compareByDescending<RankedDocument> { it.score }.thenBy { it.id }
        )
    }

    private fun score(document: Document, terms: List<String>): Float {
        val title = RetrievalTextMatcher.terms(document.title, limit = 64).toSet()
        val body = RetrievalTextMatcher.terms(document.body, limit = 128).toSet()
        val aliases = RetrievalTextMatcher.terms(document.aliases.joinToString(" "), limit = 128).toSet()
        val metadata = RetrievalTextMatcher.terms(document.metadata.values.joinToString(" "), limit = 128).toSet()

        return terms.sumOf { term ->
            when {
                term in title -> TITLE_WEIGHT.toDouble()
                term in aliases -> ALIAS_WEIGHT.toDouble()
                term in metadata -> METADATA_WEIGHT.toDouble()
                term in body -> BODY_WEIGHT.toDouble()
                else -> 0.0
            }
        }.toFloat()
    }

    private companion object {
        const val TITLE_WEIGHT = 3f
        const val ALIAS_WEIGHT = 2.5f
        const val METADATA_WEIGHT = 4f
        const val BODY_WEIGHT = 1f
        const val GRAPH_NEIGHBOR_WEIGHT = 0.5f
    }
}
