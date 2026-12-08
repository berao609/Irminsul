package com.irminsul.codex.domain.retrieval

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RetrievalTextMatcherTest {
    @Test
    fun tokenizationRespectsUnicodeLetterAndNumberBoundaries() {
        val terms = RetrievalTextMatcher.terms("Café 東京 42-beta")
        assertEquals(listOf("café", "東京", "42", "beta"), terms)
    }

    @Test
    fun substringFragmentsDoNotMatchWholeTokens() {
        val terms = RetrievalTextMatcher.terms("retrieval engine")
        assertEquals(0f, RetrievalTextMatcher.score("retrieve engines", terms))
        assertFalse(RetrievalTextMatcher.matchesAll("retrieve engine", terms))
    }

    @Test
    fun scoreMeasuresCoverageAcrossDistinctQueryTerms() {
        val terms = RetrievalTextMatcher.terms("graph graph retrieval")
        assertEquals(0.5f, RetrievalTextMatcher.score("graph index", terms))
        assertTrue(RetrievalTextMatcher.matchesAll("graph retrieval index", terms))
    }

    @Test
    fun excludedTermsAreRemovedBeforeApplyingTheBound() {
        val terms = RetrievalTextMatcher.terms(
            "find the graph retrieval",
            limit = 2,
            excluded = setOf("the", "find")
        )
        assertEquals(listOf("graph", "retrieval"), terms)
    }
}
