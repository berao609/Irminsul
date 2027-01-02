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
import org.junit.Assert.assertTrue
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
    fun extractedPdfAndDocxProvenanceSurviveDatabaseCloseAndReopen() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "document-restart-acceptance.db"
        context.deleteDatabase(databaseName)
        try {
            database.close()
            database = Room.databaseBuilder(context, IrminsulDatabase::class.java, databaseName).build()
            repository = RoomDocumentRepository(database.documentDao(), DocumentCipher(context))

            val imported = DocumentRecord(
                id = "restart-pdf",
                title = "integration-notes.pdf",
                mediaType = "application/pdf",
                sourceUri = "content://provider/restart-pdf",
                importedAtEpochMillis = 1_700_000_000_000L,
                originalByteCount = 8192,
                passages = listOf(
                    DocumentPassage(
                        ordinal = 0,
                        text = "The fundamental theorem connects differentiation and integration.",
                        page = 9,
                        semanticRole = "paragraph"
                    ),
                    DocumentPassage(
                        ordinal = 1,
                        text = "The derivative of x squared is two x.",
                        page = 10,
                        semanticRole = "equation",
                        latex = "\\frac{d}{dx}x^2=2x"
                    )
                ),
                extractionState = "PARTIAL",
                extractionHandler = "android.pdf-text",
                extractionVersion = "3",
                sourceRevision = "e".repeat(64),
                extractionWarnings = listOf("Page 11 contained unreadable glyphs.")
            )
            repository.save(imported)
            val importedDocx = DocumentRecord(
                id = "restart-docx",
                title = "integration-notes.docx",
                mediaType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                sourceUri = "content://provider/restart-docx",
                importedAtEpochMillis = 1_700_000_000_001L,
                originalByteCount = 6144,
                passages = listOf(
                    DocumentPassage(
                        ordinal = 0,
                        text = "A DOCX document explains eigenvalues and eigenvectors.",
                        page = 2,
                        semanticRole = "paragraph"
                    )
                ),
                extractionState = "COMPLETE",
                extractionHandler = "android.docx-text",
                extractionVersion = "2",
                sourceRevision = "f".repeat(64)
            )
            repository.save(importedDocx)
            database.close()

            database = Room.databaseBuilder(context, IrminsulDatabase::class.java, databaseName).build()
            repository = RoomDocumentRepository(database.documentDao(), DocumentCipher(context))

            val restored = repository.get(imported.id)
            assertEquals(imported, restored)
            assertEquals(importedDocx, repository.get(importedDocx.id))
            val docxResult = repository.search("eigenvalues eigenvectors").single()
            assertEquals(importedDocx.id, docxResult.document.id)
            assertEquals("android.docx-text", docxResult.document.extractionHandler)
            assertEquals("COMPLETE", docxResult.document.extractionState)
            val docxEvidence = com.irminsul.codex.integration.retrieval.DocumentRetrievalProvider(repository)
                .retrieve(
                    com.irminsul.codex.domain.retrieval.RetrievalQuery(
                        text = "eigenvalues eigenvectors",
                        allowedSources = setOf(com.irminsul.codex.domain.retrieval.RetrievalSource.DOCUMENTS)
                    )
                ).single()
            assertEquals("document:" + importedDocx.id + ":passage:0", docxEvidence.id)
            assertTrue(docxEvidence.provenance.contains("application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
            assertTrue(docxEvidence.provenance.contains("handler android.docx-text"))
            assertTrue(docxEvidence.provenance.contains("extraction complete"))
            val result = repository.search("derivative squared").single()
            assertEquals(imported.id, result.document.id)
            assertEquals(10, result.passage.page)
            assertEquals("equation", result.passage.semanticRole)
            assertEquals("\\frac{d}{dx}x^2=2x", result.passage.latex)
            assertEquals("PARTIAL", result.document.extractionState)
            assertEquals(listOf("Page 11 contained unreadable glyphs."), result.document.extractionWarnings)

            // Exercise Assistant retrieval over the reopened encrypted Room repository.
            val assistantEvidence = com.irminsul.codex.integration.retrieval.DocumentRetrievalProvider(repository)
                .retrieve(
                    com.irminsul.codex.domain.retrieval.RetrievalQuery(
                        text = "derivative squared",
                        allowedSources = setOf(com.irminsul.codex.domain.retrieval.RetrievalSource.DOCUMENTS)
                    )
                ).single()
            assertEquals("document:" + imported.id + ":passage:1", assistantEvidence.id)
            assertTrue(assistantEvidence.provenance.contains("extraction partial"))
            assertTrue(assistantEvidence.provenance.contains("handler android.pdf-text"))
            assertTrue(assistantEvidence.provenance.contains("page 10"))
            assertTrue(assistantEvidence.provenance.contains("Page 11 contained unreadable glyphs"))
            assertEquals(
                com.irminsul.codex.domain.model.StructuredData.StringValue("\\frac{d}{dx}x^2=2x"),
                assistantEvidence.payload!!.fields["latex"]
            )
            assertEquals(
                com.irminsul.codex.domain.model.StructuredData.StringValue("PARTIAL"),
                assistantEvidence.payload!!.fields["extraction_state"]
            )
        } finally {
            runCatching { database.close() }
            context.deleteDatabase(databaseName)
        }
    }

    @Test
    fun importedDocumentIsEncryptedAndCanBeRetrieved() = runBlocking {
        val document = sampleDocument()
        repository.save(document)

        val stored = database.documentDao().get(document.id)!!
        assertFalse(stored.encryptedPayload.contains(document.title))
        assertFalse(stored.encryptedPayload.contains(document.passages.single().text))
        assertFalse(stored.encryptedPayload.contains(document.sourceUri))
        assertEquals(document, repository.get(document.id))
    }

    @Test
    fun verifiedSourceRevisionCanBeReplacedWithoutCreatingAnotherRecord() = runBlocking {
        val original = sampleDocument().copy(
            sourceUri = "content://provider/revisioned-source",
            sourceRevision = "d".repeat(64)
        )
        repository.save(original)

        val found = repository.findBySourceRevision(original.sourceUri, "d".repeat(64))
        assertEquals(original, found)

        val replacement = original.copy(
            title = "re-extracted-research.md",
            importedAtEpochMillis = original.importedAtEpochMillis + 1,
            extractionState = "COMPLETE",
            extractionHandler = "android.pdf-text",
            extractionVersion = "4",
            passages = listOf(DocumentPassage(0, "Updated extraction with the same verified source bytes."))
        )
        repository.replace(replacement)

        assertEquals(replacement, repository.get(original.id))
        assertEquals(1, repository.allForSemanticIndex().size)
        assertEquals(replacement, repository.findBySourceRevision(original.sourceUri, "d".repeat(64)))
    }

    @Test
    fun semanticIndexSnapshotPagesEveryImportedDocument() = runBlocking {
        val expected = (0 until 235).map { index ->
            sampleDocument(
                id = "paged-document-$index",
                title = "paged-$index.txt",
                content = "Document body $index",
                importedAt = index.toLong() + 1L
            )
        }
        expected.forEach { repository.save(it) }

        val actual = repository.allForSemanticIndex(pageSize = 37)

        assertEquals(expected.map { it.id }.toSet(), actual.map { it.id }.toSet())
        assertEquals(235, actual.size)
    }

    @Test
    fun searchReturnsRelevantPassagesWithBoundedResults() = runBlocking {
        repository.save(sampleDocument())
        repository.save(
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
    fun searchFindsDocumentsBeyondTheVisibleRecentPage() = runBlocking {
        repository.save(
            sampleDocument(
                id = "older-match",
                title = "archive.txt",
                content = "A rareneedle reference in an older document.",
                importedAt = 1L
            )
        )
        for (index in 1..25) {
            repository.save(
                sampleDocument(
                    id = "newer-$index",
                    title = "newer-$index.txt",
                    content = "An unrelated newer note.",
                    importedAt = index + 1L
                )
            )
        }

        val results = repository.search("rareneedle")

        assertEquals("older-match", results.single().document.id)
    }

    @Test
    fun titleMatchesImproveRankingWithoutReplacingPassageMatches() = runBlocking {
        repository.save(
            sampleDocument(
                id = "title-match",
                title = "archive-notes.txt",
                content = "This passage discusses a shared topic.",
                importedAt = 1L
            )
        )
        repository.save(
            sampleDocument(
                id = "plain-match",
                title = "misc.txt",
                content = "This passage discusses a shared topic.",
                importedAt = 2L
            )
        )

        val results = repository.search("shared topic archive")

        assertEquals("title-match", results.first().document.id)
        assertTrue(results.first().score > results.last().score)
    }

    @Test
    fun searchUsesWholeTokensRatherThanSubstringMatches() = runBlocking {
        repository.save(
            sampleDocument(
                content = "Retrieval is useful for finding relevant notes."
            )
        )

        assertTrue(repository.search("trieve").isEmpty())
        assertEquals(1, repository.search("retrieval").size)
    }

    @Test
    fun deletingDocumentRemovesItFromSubsequentRetrieval() = runBlocking {
        val document = sampleDocument()
        repository.save(document)

        repository.delete(document.id)

        assertNull(repository.get(document.id))
        assertTrue(repository.search("encrypted retrieval").isEmpty())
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
        content: String = "Encrypted retrieval keeps imported source passages local.",
        importedAt: Long = 1_000L
    ) = DocumentRecord(
        id = id,
        title = title,
        mediaType = if (title.endsWith(".md")) "text/markdown" else "text/plain",
        sourceUri = "content://provider/$id",
        importedAtEpochMillis = importedAt,
        originalByteCount = 120,
        passages = listOf(DocumentPassage(0, content))
    )
}
