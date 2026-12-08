package com.irminsul.codex.domain.vault

import com.irminsul.codex.domain.retrieval.RetrievalTextMatcher

/** A live result tied to the exact provider-backed source revision that was read. */
data class VaultSearchResult(
    val file: VaultFile,
    val title: String,
    val snippet: String,
    val matchedFields: List<String>,
    val score: Int,
    val sourceRevision: String
)

data class VaultSearchCoverage(val indexedNotes: Int, val skippedNotes: Int, val scannedBytes: Int, val truncated: Boolean)

/** Deterministic lexical search. It does not persist a plaintext index or send content remotely. */
object VaultSearchEngine {
    fun search(query: String, files: List<VaultFile>, documents: Map<String, VaultMarkdownDocument>,
        notes: Map<String, VaultNote>, limit: Int = 50): List<VaultSearchResult> {
        require(limit in 1..100) { "Search result limit must be between 1 and 100." }
        val terms = RetrievalTextMatcher.terms(query, limit = 8)
        if (terms.isEmpty()) return emptyList()
        return files.mapNotNull { file ->
            val document = documents[file.documentId] ?: return@mapNotNull null
            val note = notes[file.documentId] ?: return@mapNotNull null
            val fields = linkedMapOf(
                "path" to file.relativePath, "filename" to file.displayName, "title" to document.title,
                "aliases" to document.aliases.joinToString(" "), "tags" to document.tags.joinToString(" "),
                "headings" to document.headings.joinToString(" "), "content" to note.content
            )
            var score = 0
            val matched = linkedSetOf<String>()
            terms.forEach { term ->
                val field = when {
                    RetrievalTextMatcher.matchesAll(fields.getValue("title"), listOf(term)) -> "title"
                    RetrievalTextMatcher.matchesAll(fields.getValue("filename"), listOf(term)) -> "filename"
                    RetrievalTextMatcher.matchesAll(fields.getValue("aliases"), listOf(term)) -> "aliases"
                    RetrievalTextMatcher.matchesAll(fields.getValue("tags"), listOf(term)) -> "tags"
                    RetrievalTextMatcher.matchesAll(fields.getValue("headings"), listOf(term)) -> "headings"
                    RetrievalTextMatcher.matchesAll(fields.getValue("path"), listOf(term)) -> "path"
                    RetrievalTextMatcher.matchesAll(fields.getValue("content"), listOf(term)) -> "content"
                    else -> null
                }
                if (field != null) {
                    matched += field
                    score += when (field) {
                        "title" -> 12
                        "filename" -> 10
                        "aliases" -> 9
                        "tags" -> 8
                        "headings" -> 6
                        "path" -> 5
                        else -> 2
                    }
                }
            }
            if (score == 0) return@mapNotNull null
            val contentLine = note.content.lineSequence().firstOrNull { line ->
                terms.any { RetrievalTextMatcher.matchesAll(line, listOf(it)) }
            }
            val snippet = (contentLine ?: document.headings.firstOrNull { heading ->
                terms.any { RetrievalTextMatcher.matchesAll(heading, listOf(it)) }
            } ?: document.title).trim().take(240)
            VaultSearchResult(file, document.title, snippet, matched.toList(), score, note.revision)
        }.sortedWith(compareByDescending<VaultSearchResult> { it.score }.thenBy { it.file.relativePath.lowercase() }).take(limit)
    }
}
