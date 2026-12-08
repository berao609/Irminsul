package com.irminsul.codex.integration.document

import com.irminsul.codex.data.document.DocumentDao
import com.irminsul.codex.data.document.DocumentEntity
import com.irminsul.codex.domain.document.DocumentPassage
import com.irminsul.codex.domain.document.DocumentRecord
import com.irminsul.codex.domain.document.DocumentRepository
import com.irminsul.codex.domain.document.DocumentSearchResult
import com.irminsul.codex.integration.security.DocumentCipher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

class RoomDocumentRepository(
    private val dao: DocumentDao,
    private val cipher: DocumentCipher,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : DocumentRepository {
    override suspend fun import(document: DocumentRecord) = withContext(ioDispatcher) {
        dao.insert(DocumentEntity(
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

    override suspend fun search(query: String, limit: Int): List<DocumentSearchResult> =
        withContext(ioDispatcher) {
            require(limit in 1..DocumentRepository.MAX_RESULT_LIMIT)
            val terms = query.trim().lowercase(Locale.ROOT)
                .split(Regex("\\s+"))
                .filter(String::isNotBlank)
            if (terms.isEmpty()) return@withContext emptyList()
            dao.recent(DocumentRepository.MAX_PAGE_SIZE)
                .asSequence()
                .map { cipher.decrypt(it.id, it.importedAtEpochMillis, it.encryptedPayload) }
                .flatMap { document ->
                    document.passages.asSequence().mapNotNull { passage ->
                        val text = passage.text.lowercase(Locale.ROOT)
                        val matched = terms.count(text::contains)
                        if (matched == 0) null else {
                            DocumentSearchResult(
                                document = document,
                                passage = passage,
                                score = (matched.toFloat() / terms.size).coerceIn(0.1f, 1f)
                            )
                        }
                    }
                }
                .sortedWith(compareByDescending<DocumentSearchResult> { it.score }
                    .thenByDescending { it.document.importedAtEpochMillis }
                    .thenBy { it.document.id }
                    .thenBy { it.passage.ordinal })
                .take(limit)
                .toList()
        }

    override suspend fun delete(id: String): Unit = withContext(ioDispatcher) {
        dao.delete(id)
        Unit
    }
}
