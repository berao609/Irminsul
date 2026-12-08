package com.irminsul.codex.domain.retrieval

import java.util.Locale

/**
 * Shared, transient lexical matching for local retrieval sources.
 * Token boundaries are Unicode letter/number boundaries; no index is persisted.
 */
object RetrievalTextMatcher {
    fun terms(
        text: String,
        limit: Int = DEFAULT_TERM_LIMIT,
        excluded: Set<String> = emptySet()
    ): List<String> {
        require(limit > 0) { "Term limit must be positive." }
        return tokenize(text)
            .asSequence()
            .filterNot { it in excluded }
            .distinct()
            .take(limit)
            .toList()
    }

    fun score(text: String, terms: List<String>): Float {
        val distinctTerms = terms.distinct()
        if (distinctTerms.isEmpty()) return 0f
        val available = tokenize(text).toSet()
        val matched = distinctTerms.count(available::contains)
        if (matched == 0) return 0f
        return (matched.toFloat() / distinctTerms.size).coerceIn(0.1f, 1f)
    }

    fun matchesAll(text: String, terms: List<String>): Boolean =
        terms.isNotEmpty() && tokenize(text).toSet().containsAll(terms)

    private fun tokenize(text: String): List<String> =
        text.lowercase(Locale.ROOT)
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length > 1 }

    private const val DEFAULT_TERM_LIMIT = 12
}
