package com.irminsul.codex.domain.document

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets

class DocumentImportServiceTest {
    @Test
    fun importsUtf8MarkdownAndSegmentsTextWithOverlap(): Unit = runBlocking {
        val source = ("retrieval evidence ".repeat(180)).toByteArray(StandardCharsets.UTF_8)
        val file = ImportedDocumentFile(
            title = "research.md",
            mediaType = "text/markdown",
            sourceUri = "content://provider/research",
            bytes = source
        )
        val repository = FakeDocumentRepository()
        val service = DocumentImportService(
            FakeDocumentFileStore(file),
            repository,
            clock = { 1234L },
            idFactory = { "doc-1" }
        )

        val imported = service.ingest(file.sourceUri)

        assertEquals("doc-1", imported.id)
        assertEquals("research.md", imported.title)
        assertEquals(1234L, imported.importedAtEpochMillis)
        assertTrue(imported.passages.size > 1)
        assertTrue(imported.passages.all { it.text.length <= DocumentPassage.MAX_PASSAGE_CHARACTERS })
        assertEquals(
            imported.passages[0].text.takeLast(120),
            imported.passages[1].text.take(120)
        )
        assertEquals(imported, repository.imported.single())
        assertTrue(source.all { it == 0.toByte() })
    }

    @Test
    fun rejectsInvalidUtf8AndStillClearsImportedBytes(): Unit = runBlocking {
        val bytes = byteArrayOf(0xC3.toByte(), 0x28)
        val file = ImportedDocumentFile(
            "broken.txt",
            "text/plain",
            "content://provider/broken",
            bytes
        )
        val repository = FakeDocumentRepository()
        val service = DocumentImportService(FakeDocumentFileStore(file), repository)

        val error = assertThrows(IllegalArgumentException::class.java) {
            runBlocking { service.ingest(file.sourceUri) }
        }

        assertTrue(error.message!!.contains("UTF-8"))
        assertTrue(bytes.all { it == 0.toByte() })
        assertTrue(repository.imported.isEmpty())
    }

    @Test
    fun rejectsEmptyAndUnsupportedFilesWithoutPersisting(): Unit = runBlocking {
        val empty = ImportedDocumentFile(
            "empty.txt", "text/plain", "content://provider/empty", byteArrayOf()
        )
        val service = DocumentImportService(FakeDocumentFileStore(empty), FakeDocumentRepository())
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { service.ingest(empty.sourceUri) }
        }

        val unsupported = ImportedDocumentFile(
            "scan.pdf", "application/pdf", "content://provider/scan", byteArrayOf(1, 2, 3)
        )
        val unsupportedService = DocumentImportService(
            FakeDocumentFileStore(unsupported),
            FakeDocumentRepository()
        )
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { unsupportedService.ingest(unsupported.sourceUri) }
        }
    }

    @Test
    fun rejectsDocumentsThatExceedExtractedTextLimit(): Unit = runBlocking {
        val bytes = "x".repeat(DocumentRecord.MAX_EXTRACTED_CHARACTERS + 1)
            .toByteArray(StandardCharsets.UTF_8)
        val file = ImportedDocumentFile(
            "large.txt", "text/plain", "content://provider/large", bytes
        )
        val service = DocumentImportService(FakeDocumentFileStore(file), FakeDocumentRepository())

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { service.ingest(file.sourceUri) }
        }
        assertFalse(bytes.any { it != 0.toByte() })
    }

    private class FakeDocumentFileStore(
        private val file: ImportedDocumentFile
    ) : DocumentFileStore {
        override suspend fun read(uri: String): ImportedDocumentFile = file
        override suspend fun release(uri: String) = Unit
    }

    private class FakeDocumentRepository : DocumentRepository {
        val imported = mutableListOf<DocumentRecord>()
        override suspend fun save(document: DocumentRecord) { imported += document }
        override suspend fun get(id: String): DocumentRecord? = imported.firstOrNull { it.id == id }
        override suspend fun recent(limit: Int): List<DocumentRecord> = imported.take(limit)
        override suspend fun search(query: String, limit: Int): List<DocumentSearchResult> = emptyList()
        override suspend fun delete(id: String) { imported.removeAll { it.id == id } }
    }
}
