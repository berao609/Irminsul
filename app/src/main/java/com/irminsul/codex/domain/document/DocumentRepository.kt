package com.irminsul.codex.domain.document

interface DocumentRepository {
    suspend fun import(document: DocumentRecord)
    suspend fun get(id: String): DocumentRecord?
    suspend fun recent(limit: Int = DEFAULT_PAGE_SIZE): List<DocumentRecord>
    suspend fun search(query: String, limit: Int = DEFAULT_RESULT_LIMIT): List<DocumentSearchResult>
    suspend fun delete(id: String)

    companion object {
        const val DEFAULT_PAGE_SIZE = 50
        const val MAX_PAGE_SIZE = 100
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
