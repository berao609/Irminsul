package com.irminsul.codex.integration.document

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.irminsul.codex.data.memory.IrminsulDatabase
import com.irminsul.codex.domain.document.DocumentPassage
import com.irminsul.codex.domain.document.DocumentRecord
import com.irminsul.codex.domain.document.DocumentRepository
import com.irminsul.codex.integration.security.DocumentCipher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class RoomDocumentRepositoryTest {
    private lateinit var database: IrminsulDatabase
    private lateinit var repository: RoomDocumentRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, IrminsulDatabase::class.java).build()
        repository = RoomDocumentRepository(database.documentDao(), DocumentCipher(context))
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun importedDocumentIsEncryptedAndCanBeRetrieved() = runBlocking {
        val document = sampleDocument()
        repository.import(document)

        val stored = database.documentDao().get(document.id)!!
        assertFalse(stored.encryptedPayload.contains(document.title))
        assertFalse(stored.encryptedPayload.contains(document.passages.single().text))
        assertFalse(stored.encryptedPayload.contains(document.sourceUri))
        assertEquals(document, repository.get(document.id))
    }

    @Test
    fun searchReturnsRelevantPassagesWithBoundedResults() = runBlocking {
        repository.import(sampleDocument())
        repository.import(
            sampleDocument(
                id = "document-2",
                title = "other.txt",
                content = "A separate note about unrelated ideas."
            )
        )

        val results = repository.search("encrypted retrieval")

        assertEquals(1, results.size)
        assertEquals("document-1", results.single().document.id)
        assertEquals(1f, results.single().score)
    }

    @Test
    fun deletingDocumentRemovesItFromSubsequentRetrieval() = runBlocking {
        val document = sampleDocument()
        repository.import(document)

        repository.delete(document.id)

        assertNull(repository.get(document.id))
        assertEquals(emptyList<com.irminsul.codex.domain.document.DocumentSearchResult>(
        ), repository.search("encrypted retrieval"))
    }

    @Test
    fun invalidSearchLimitIsRejected() {
        runBlocking {
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                runBlocking { repository.search("text", DocumentRepository.MAX_RESULT_LIMIT + 1) }
            }
        }
    }

    private fun sampleDocument(
        id: String = "document-1",
        title: String = "research.md",
        content: String = "Encrypted retrieval keeps imported source passages local."
    ) = DocumentRecord(
        id = id,
        title = title,
        mediaType = if (title.endsWith(".md")) "text/markdown" else "text/plain",
        sourceUri = "content://provider/$id",
        importedAtEpochMillis = 1_000,
        originalByteCount = 120,
        passages = listOf(DocumentPassage(0, content))
    )
}
