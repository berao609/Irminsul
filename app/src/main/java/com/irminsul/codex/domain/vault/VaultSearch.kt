package com.irminsul.codex.domain.vault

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
    private val tokenPattern = Regex("[\\p{L}\\p{N}_-]+")

    fun search(query: String, files: List<VaultFile>, documents: Map<String, VaultMarkdownDocument>,
        notes: Map<String, VaultNote>, limit: Int = 50): List<VaultSearchResult> {
        require(limit in 1..100) { "Search result limit must be between 1 and 100." }
        val terms = tokenPattern.findAll(query.lowercase(java.util.Locale.ROOT)).map { it.value }.distinct().take(8).toList()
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
                    fields.getValue("title").contains(term, true) -> "title"
                    fields.getValue("filename").contains(term, true) -> "filename"
                    fields.getValue("aliases").contains(term, true) -> "aliases"
                    fields.getValue("tags").contains(term, true) -> "tags"
                    fields.getValue("headings").contains(term, true) -> "headings"
                    fields.getValue("path").contains(term, true) -> "path"
                    fields.getValue("content").contains(term, true) -> "content"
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
                terms.any { it in line.lowercase(java.util.Locale.ROOT) }
            }
            val snippet = (contentLine ?: document.headings.firstOrNull { heading ->
                terms.any { it in heading.lowercase(java.util.Locale.ROOT) }
            } ?: document.title).trim().take(240)
            VaultSearchResult(file, document.title, snippet, matched.toList(), score, note.revision)
        }.sortedWith(compareByDescending<VaultSearchResult> { it.score }.thenBy { it.file.relativePath.lowercase() }).take(limit)
    }
}
