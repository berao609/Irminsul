package com.irminsul.codex.domain.document

interface DocumentRepository {
    suspend fun save(document: DocumentRecord)

    /** Replace an existing canonical record after a verified source revision is re-extracted. */
    suspend fun replace(document: DocumentRecord) {
        throw UnsupportedOperationException("This document repository does not support atomic record replacement.")
    }

    /** Find one imported source by its exact URI and verified content revision. */
    suspend fun findBySourceRevision(sourceUri: String, sourceRevision: String): DocumentRecord? {
        require(sourceUri.startsWith("content://"))
        require(sourceRevision.matches(Regex("[a-f0-9]{64}")))
        return allForSemanticIndex().firstOrNull {
            it.sourceUri == sourceUri && it.sourceRevision == sourceRevision
        }
    }

    suspend fun get(id: String): DocumentRecord?
    suspend fun recent(limit: Int = DEFAULT_PAGE_SIZE): List<DocumentRecord>

    /** Complete canonical snapshot for derived indexing; implementations must fail closed on incomplete scans. */
    suspend fun allForSemanticIndex(pageSize: Int = MAX_SEMANTIC_INDEX_PAGE_SIZE): List<DocumentRecord> {
        require(pageSize in 1..MAX_SEMANTIC_INDEX_PAGE_SIZE)
        val result = recent(pageSize)
        check(result.size < pageSize) {
            "Document repository does not support a complete semantic-index scan."
        }
        return result
    }
    suspend fun search(query: String, limit: Int = DEFAULT_RESULT_LIMIT): List<DocumentSearchResult>
    suspend fun delete(id: String)

    companion object {
        // The Library's visible source-selection window must be at least as large
        // as its 50-document Assistant selection limit.
        const val DEFAULT_PAGE_SIZE = 50
        const val MAX_PAGE_SIZE = 50
        const val MAX_SEARCH_DOCUMENTS = 100
        const val MAX_SEMANTIC_INDEX_PAGE_SIZE = 100
        const val DEFAULT_RESULT_LIMIT = 10
        const val MAX_RESULT_LIMIT = 50
    }
}

data class DocumentSearchResult(
    val document: DocumentRecord,
    val passage: DocumentPassage,
    val score: Float
) {
    init {
        require(score in 0f..1f) { "Document relevance score must be between zero and one." }
    }
}
