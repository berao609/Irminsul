package com.irminsul.codex.integration.document

import com.irminsul.codex.data.document.DocumentDao
import com.irminsul.codex.data.document.DocumentEntity
import com.irminsul.codex.domain.document.DocumentPassage
import com.irminsul.codex.domain.document.DocumentRecord
import com.irminsul.codex.domain.document.DocumentRepository
import com.irminsul.codex.domain.document.DocumentSearchResult
import com.irminsul.codex.integration.security.DocumentCipher
import com.irminsul.codex.domain.retrieval.RetrievalTextMatcher
import com.irminsul.codex.domain.retrieval.RetrievalQuery
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class RoomDocumentRepository(
    private val dao: DocumentDao,
    private val cipher: DocumentCipher,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : DocumentRepository {
    override suspend fun save(document: DocumentRecord) = withContext(ioDispatcher) {
        dao.insert(DocumentEntity(
            id = document.id,
            importedAtEpochMillis = document.importedAtEpochMillis,
            encryptedPayload = cipher.encrypt(document)
        ))
    }

    override suspend fun replace(document: DocumentRecord) = withContext(ioDispatcher) {
        dao.replace(DocumentEntity(
            id = document.id,
            importedAtEpochMillis = document.importedAtEpochMillis,
            encryptedPayload = cipher.encrypt(document)
        ))
    }

    override suspend fun get(id: String): DocumentRecord? = withContext(ioDispatcher) {
        dao.get(id)?.let { cipher.decrypt(it.id, it.importedAtEpochMillis, it.encryptedPayload) }
    }

    override suspend fun recent(limit: Int): List<DocumentRecord> = withContext(ioDispatcher) {
        require(limit in 1..DocumentRepository.MAX_PAGE_SIZE)
        dao.recent(limit).map { cipher.decrypt(it.id, it.importedAtEpochMillis, it.encryptedPayload) }
    }

    override suspend fun allForSemanticIndex(pageSize: Int): List<DocumentRecord> =
        withContext(ioDispatcher) {
            require(pageSize in 1..DocumentRepository.MAX_SEMANTIC_INDEX_PAGE_SIZE)
            dao.allForSemanticIndex(pageSize).map { row ->
                cipher.decrypt(row.id, row.importedAtEpochMillis, row.encryptedPayload)
            }
        }

    override suspend fun search(query: String, limit: Int): List<DocumentSearchResult> =
        withContext(ioDispatcher) {
            require(limit in 1..DocumentRepository.MAX_RESULT_LIMIT)
            val terms = RetrievalTextMatcher.terms(query.take(RetrievalQuery.MAX_QUERY_LENGTH), limit = 12)
            if (terms.isEmpty()) return@withContext emptyList()

            // Search a larger, explicit recent window than the UI page size. The
            // canonical records remain encrypted; token sets exist only in memory.
            dao.recent(DocumentRepository.MAX_SEARCH_DOCUMENTS)
                .asSequence()
                .map { cipher.decrypt(it.id, it.importedAtEpochMillis, it.encryptedPayload) }
                .flatMap { document ->
                    val titleTokens = RetrievalTextMatcher.terms(document.title, limit = Int.MAX_VALUE).toSet()
                    val titleCoverage = terms.count(titleTokens::contains).toFloat() / terms.size
                    document.passages.asSequence().mapNotNull { passage ->
                        val passageTokens = RetrievalTextMatcher.terms(passage.text, limit = Int.MAX_VALUE).toSet()
                        val matchedTerms = terms.count(passageTokens::contains)
                        if (matchedTerms == 0) {
                            null
                        } else {
                            val passageCoverage = matchedTerms.toFloat() / terms.size
                            val titleBoost = titleCoverage * TITLE_MATCH_BOOST
                            DocumentSearchResult(
                                document = document,
                                passage = passage,
                                score = (passageCoverage + titleBoost).coerceIn(0.1f, 1f)
                            )
                        }
                    }
                }
                .sortedWith(
                    compareByDescending<DocumentSearchResult> { it.score }
                        .thenByDescending { it.document.importedAtEpochMillis }
                        .thenBy { it.document.id }
                        .thenBy { it.passage.ordinal }
                )
                .take(limit)
                .toList()
        }

    override suspend fun delete(id: String): Unit = withContext(ioDispatcher) {
        dao.delete(id)
        Unit
    }

    private companion object {
        const val TITLE_MATCH_BOOST = 0.15f
    }
}
