package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.document.DocumentPassage
import com.irminsul.codex.domain.document.DocumentRecord
import com.irminsul.codex.domain.document.DocumentRepository
import com.irminsul.codex.domain.document.DocumentSearchResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantSavedAnswerCitationsTest {
    @Test
    fun reopeningResolvesOnlyExistingExactDocumentAndPassageButKeepsItUnverified() = runBlocking {
        val repository = FakeDocumentRepository(
            records = mapOf("doc-1" to document("doc-1"))
        )
        val answer = "Answer [source:verified:document:doc-1:passage:0]."

        val resolved = AssistantSavedAnswerCitations.resolve(answer, repository)

        assertEquals(1, resolved.size)
        assertEquals("doc-1", resolved.single().documentId)
        assertEquals(0, resolved.single().passageOrdinal)
        assertEquals("Original source", resolved.single().documentTitle)
        assertEquals(
            SavedAnswerCitationStatus.AVAILABLE_BUT_UNVERIFIED,
            resolved.single().status
        )
    }

    @Test
    fun reopeningMarksDeletedDocumentsAndMissingPassagesAsStale() = runBlocking {
        val repository = FakeDocumentRepository(
            records = mapOf("doc-1" to document("doc-1"))
        )
        val answer = """
            First [source:verified:document:doc-gone:passage:0].
            Second [source:verified:document:doc-1:passage:8].
        """.trimIndent()

        val resolved = AssistantSavedAnswerCitations.resolve(answer, repository)

        assertEquals(
            listOf(
                SavedAnswerCitationStatus.DOCUMENT_MISSING,
                SavedAnswerCitationStatus.PASSAGE_MISSING
            ),
            resolved.map { it.status }
        )
    }

    @Test
    fun duplicateMarkersAreDeduplicatedAndUnavailableLookupsFailClosed() = runBlocking {
        val answer = "A [source:verified:document:doc-1:passage:0] B [source:verified:document:doc-1:passage:0]."
        val unavailable = AssistantSavedAnswerCitations.resolve(answer, null)

        assertEquals(1, unavailable.size)
        assertEquals(SavedAnswerCitationStatus.LOOKUP_UNAVAILABLE, unavailable.single().status)
        assertTrue(unavailable.single().documentTitle == null)
    }

    private fun document(id: String) = DocumentRecord(
        id = id,
        title = "Original source",
        mediaType = "text/markdown",
        sourceUri = "content://documents/$id",
        importedAtEpochMillis = 1L,
        originalByteCount = 10,
        passages = listOf(DocumentPassage(ordinal = 0, text = "The original evidence."))
    )

    private class FakeDocumentRepository(
        private val records: Map<String, DocumentRecord>
    ) : DocumentRepository {
        override suspend fun save(document: DocumentRecord) = Unit
        override suspend fun get(id: String): DocumentRecord? = records[id]
        override suspend fun recent(limit: Int): List<DocumentRecord> = records.values.take(limit)
        override suspend fun search(query: String, limit: Int): List<DocumentSearchResult> = emptyList()
        override suspend fun delete(id: String) = Unit
    }
}
