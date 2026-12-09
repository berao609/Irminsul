package com.irminsul.codex.domain.retrieval

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Deterministic synthetic benchmark for the current lexical matcher.
 *
 * The corpus and relevance labels are deliberately synthetic. This measures
 * ranking behavior, not production-vault relevance or user data.
 */
class RetrievalEvaluationBaselineTest {
    private data class Document(val id: String, val text: String)
    private data class Case(val query: String, val relevantIds: Set<String>)
    private data class CaseMetrics(
        val precisionAtK: Double,
        val recallAtK: Double,
        val reciprocalRank: Double,
        val ndcgAtK: Double
    )
    private data class Report(
        val meanPrecisionAtK: Double,
        val meanRecallAtK: Double,
        val meanReciprocalRank: Double,
        val meanNdcgAtK: Double
    )

    private val corpus = listOf(
        Document("memory-archive", "encrypted memory archive recovery key export"),
        Document("vault-revision", "vault note revision provenance source path"),
        Document("knowledge-graph", "knowledge graph temporal relationship validity"),
        Document("assistant-consent", "assistant turn consent retrieval authorization"),
        Document("external-storage", "physical usb cloud storage provider lifecycle"),
        Document("project-deadline", "project task deadline milestone schedule"),
        Document("vehicle", "automobile acquisition purchase planning"),
        Document("appointment", "move appointment reschedule calendar meeting")
    )

    private val cases = listOf(
        Case("encrypted memory archive recovery", setOf("memory-archive")),
        Case("vault note revision provenance", setOf("vault-revision")),
        Case("knowledge graph temporal relationship", setOf("knowledge-graph")),
        Case("assistant turn consent retrieval", setOf("assistant-consent")),
        Case("physical usb cloud storage", setOf("external-storage")),
        Case("project task deadline milestone", setOf("project-deadline")),
        // These two cases require synonym/concept matching. The lexical baseline
        // is expected to miss them and records the gap instead of hiding it.
        Case("transport procurement", setOf("vehicle")),
        Case("schedule adjustment", setOf("appointment"))
    )

    @Test
    fun recordsLexicalBaselineAcrossExactAndParaphrasedQueries() {
        val report = evaluate(cases, corpus, k = 5)

        assertEquals(0.75, report.meanRecallAtK, 0.0001)
        assertEquals(0.75, report.meanReciprocalRank, 0.0001)
        assertEquals(0.75, report.meanNdcgAtK, 0.0001)
        assertEquals(0.15, report.meanPrecisionAtK, 0.0001)
    }

    @Test
    fun exactLexicalCasesRankTheirRelevantDocumentFirst() {
        cases.take(6).forEach { case ->
            val ranked = rank(case.query, corpus)
            assertTrue("No result for query: ${case.query}", ranked.isNotEmpty())
            assertTrue(
                "Relevant document was not ranked first for: ${case.query}",
                ranked.first() in case.relevantIds
            )
        }
    }

    private fun evaluate(
        benchmarkCases: List<Case>,
        documents: List<Document>,
        k: Int
    ): Report {
        require(k > 0)
        val metrics = benchmarkCases.map { case ->
            val ranked = rank(case.query, documents).take(k)
            val hits = ranked.count { it in case.relevantIds }
            val firstRelevantRank = ranked.indexOfFirst { it in case.relevantIds }
            val reciprocalRank = if (firstRelevantRank < 0) 0.0 else 1.0 / (firstRelevantRank + 1)
            val dcg = ranked.mapIndexed { index, id ->
                if (id in case.relevantIds) 1.0 / (kotlin.math.ln(index + 2.0) / kotlin.math.ln(2.0)) else 0.0
            }.sum()
            val idealHits = minOf(case.relevantIds.size, k)
            val idealDcg = (0 until idealHits).sumOf { index ->
                1.0 / (kotlin.math.ln(index + 2.0) / kotlin.math.ln(2.0))
            }
            CaseMetrics(
                precisionAtK = hits.toDouble() / k,
                recallAtK = if (case.relevantIds.isEmpty()) 0.0 else hits.toDouble() / case.relevantIds.size,
                reciprocalRank = reciprocalRank,
                ndcgAtK = if (idealDcg == 0.0) 0.0 else dcg / idealDcg
            )
        }
        return Report(
            meanPrecisionAtK = metrics.average { it.precisionAtK },
            meanRecallAtK = metrics.average { it.recallAtK },
            meanReciprocalRank = metrics.average { it.reciprocalRank },
            meanNdcgAtK = metrics.average { it.ndcgAtK }
        )
    }

    private fun rank(query: String, documents: List<Document>): List<String> {
        val terms = RetrievalTextMatcher.terms(query)
        return documents.mapNotNull { document ->
            val score = RetrievalTextMatcher.score(document.text, terms)
            if (score <= 0f) null else document.id to score
        }.sortedWith(
            compareByDescending<Pair<String, Float>> { it.second }.thenBy { it.first }
        ).map { it.first }
    }

    private inline fun <T> Iterable<T>.average(selector: (T) -> Double): Double {
        val values = map(selector)
        return values.sum() / values.size
    }
}
