package com.irminsul.codex.domain.document

import com.irminsul.codex.domain.vault.VaultExtractionFormat
import com.irminsul.codex.domain.vault.VaultExtractionResult
import com.irminsul.codex.domain.vault.VaultExtractionSource
import com.irminsul.codex.domain.vault.VaultExtractionState
import com.irminsul.codex.domain.vault.VaultExtractedBlock
import com.irminsul.codex.domain.vault.VaultSourceLocation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentExtractionImportServiceTest {
    @Test
    fun savesPartialPdfWithPageAndEquationProvenance(): Unit = runBlocking {
        val repository = FakeRepository()
        val service = DocumentExtractionImportService(
            repository = repository,
            clock = { 456L },
            idFactory = { "pdf-1" }
        )
        val result = VaultExtractionResult(
            source = VaultExtractionSource(
                documentId = "opaque-provider-id",
                displayName = "calculus.pdf",
                mimeType = "application/octet-stream",
                revision = "a".repeat(64),
                sizeBytes = 4096,
                sourceUri = "content://provider/document/17"
            ),
            format = VaultExtractionFormat.PDF,
            handlerId = "android.pdf-text",
            handlerVersion = "3",
            state = VaultExtractionState.PARTIAL,
            blocks = listOf(
                VaultExtractedBlock(
                    type = "equation",
                    text = "f(x) = x^2",
                    location = VaultSourceLocation(page = 4),
                    semanticRole = "equation",
                    alternateRepresentations = mapOf("latex" to "f(x)=x^2")
                )
            ),
            inputBytesRead = 4096,
            warnings = listOf("One page was not readable.")
        )

        val saved = service.save(result)

        assertEquals("pdf-1", saved.id)
        assertEquals("application/pdf", saved.mediaType)
        assertEquals("PARTIAL", saved.extractionState)
        assertEquals("android.pdf-text", saved.extractionHandler)
        assertEquals("a".repeat(64), saved.sourceRevision)
        assertEquals(4, saved.passages.single().page)
        assertEquals("equation", saved.passages.single().semanticRole)
        assertEquals("f(x)=x^2", saved.passages.single().latex)
        assertNull(saved.passages.single().sourceSelector)
        assertEquals(listOf("One page was not readable."), saved.extractionWarnings)
        assertEquals(saved, repository.saved.single())
    }

    @Test
    fun savesDocxPackagePartParagraphSelectorIntoEncryptedRecordContract(): Unit = runBlocking {
        val repository = FakeRepository()
        val result = sampleResult().copy(
            blocks = listOf(
                VaultExtractedBlock(
                    type = "paragraph",
                    text = "A cited DOCX paragraph.",
                    location = VaultSourceLocation(selector = "word/document.xml:p[3]")
                )
            )
        )

        val saved = DocumentExtractionImportService(repository).save(result)

        assertEquals("word/document.xml:p[3]", saved.passages.single().sourceSelector)
    }

    @Test
    fun repeatedVerifiedSourceRevisionReusesTheExistingLibraryRecord(): Unit = runBlocking {
        val repository = FakeRepository()
        var nextId = 0
        val service = DocumentExtractionImportService(
            repository = repository,
            clock = { 789L },
            idFactory = { "pdf-" + (++nextId) }
        )
        val result = sampleResult(format = VaultExtractionFormat.PDF)

        val first = service.save(result)
        val second = service.save(result)

        assertEquals("pdf-1", first.id)
        assertEquals(first, second)
        assertEquals(1, repository.saved.size)
        assertEquals(1, nextId)
    }

    @Test
    fun newerHandlerReextractReplacesTheSameVerifiedSourceRecord(): Unit = runBlocking {
        val repository = FakeRepository()
        var nextId = 0
        val service = DocumentExtractionImportService(
            repository = repository,
            clock = { 900L },
            idFactory = { "doc-" + (++nextId) }
        )
        val original = sampleResult(format = VaultExtractionFormat.PDF)
        val first = service.save(original)
        val refreshed = service.save(
            original.copy(
                handlerVersion = "2",
                blocks = listOf(VaultExtractedBlock(type = "paragraph", text = "Improved extraction."))
            )
        )

        assertEquals(first.id, refreshed.id)
        assertEquals("2", refreshed.extractionVersion)
        assertEquals("Improved extraction.", refreshed.passages.single().text)
        assertEquals(1, repository.saved.size)
        assertEquals(1, nextId)
    }

    @Test
    fun promotesPrintedImageOcrWithBoundedSourceRegionProvenance(): Unit = runBlocking {
        val repository = FakeRepository()
        val result = VaultExtractionResult(
            source = VaultExtractionSource(
                documentId = "opaque-image-id",
                displayName = "lecture-slide.png",
                mimeType = "image/png",
                revision = "c".repeat(64),
                sizeBytes = 2048,
                sourceUri = "content://provider/image/1"
            ),
            format = VaultExtractionFormat.IMAGE,
            handlerId = "android.mlkit.image-ocr",
            handlerVersion = "2",
            state = VaultExtractionState.COMPLETE,
            blocks = listOf(
                VaultExtractedBlock(
                    type = "ocr-text",
                    text = "The derivative of x squared is two x.",
                    location = VaultSourceLocation(
                        regionLeft = 10,
                        regionTop = 20,
                        regionRight = 110,
                        regionBottom = 80,
                        coordinateSpace = "rendered-pixel",
                        coordinateWidth = 1024,
                        coordinateHeight = 768
                    ),
                    semanticRole = "text",
                    confidence = 0.91,
                    recognitionMethod = "mlkit-latin-text-v2",
                    warnings = listOf("OCR transcription is unverified.")
                )
            ),
            inputBytesRead = 2048
        )

        val saved = DocumentExtractionImportService(repository, clock = { 321L }, idFactory = { "image-1" }).save(result)

        assertEquals("image/png", saved.mediaType)
        assertEquals("COMPLETE", saved.extractionState)
        assertEquals("android.mlkit.image-ocr", saved.extractionHandler)
        assertEquals("region:rendered-pixel:10,20,110,80@1024x768", saved.passages.single().sourceSelector)
        assertEquals("text", saved.passages.single().semanticRole)
        assertEquals(0.91, saved.passages.single().recognitionConfidence!!, 0.0001)
        assertEquals("The derivative of x squared is two x.", saved.passages.single().text)
        assertTrue(saved.extractionWarnings.contains("OCR transcription is unverified."))
        assertEquals(saved, repository.saved.single())
    }

    @Test
    fun doesNotPersistFailedOrUnsupportedExtraction(): Unit = runBlocking {
        val repository = FakeRepository()
        val service = DocumentExtractionImportService(repository)
        val failed = sampleResult(state = VaultExtractionState.FAILED)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { service.save(failed) }
        }
        val image = sampleResult(format = VaultExtractionFormat.IMAGE)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { service.save(image) }
        }
        assertTrue(repository.saved.isEmpty())
    }

    @Test
    fun rejectsImageExtractionWithNonImageMimeType(): Unit = runBlocking {
        val repository = FakeRepository()
        val invalid = sampleResult(format = VaultExtractionFormat.IMAGE).copy(
            source = sampleResult(format = VaultExtractionFormat.IMAGE).source.copy(mimeType = "application/pdf")
        )
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { DocumentExtractionImportService(repository).save(invalid) }
        }
        assertTrue(repository.saved.isEmpty())
    }

    @Test
    fun refusesToClaimUnverifiedSourceRevision(): Unit = runBlocking {
        val repository = FakeRepository()
        val saved = DocumentExtractionImportService(repository).save(
            sampleResult(revision = "")
        )
        assertNull(saved.sourceRevision)
    }

    private fun sampleResult(
        state: VaultExtractionState = VaultExtractionState.COMPLETE,
        format: VaultExtractionFormat = VaultExtractionFormat.DOCX,
        revision: String = "b".repeat(64)
    ) = VaultExtractionResult(
        source = VaultExtractionSource(
            documentId = "opaque",
            displayName = "notes.docx",
            mimeType = null,
            revision = revision,
            sizeBytes = 128,
            sourceUri = "content://provider/document/18"
        ),
        format = format,
        handlerId = "test.handler",
        handlerVersion = "1",
        state = state,
        blocks = listOf(VaultExtractedBlock(type = "paragraph", text = "Extracted content.")),
        inputBytesRead = 128
    )

    private class FakeRepository : DocumentRepository {
        val saved = mutableListOf<DocumentRecord>()
        override suspend fun save(document: DocumentRecord) { saved += document }
        override suspend fun replace(document: DocumentRecord) {
            val index = saved.indexOfFirst { it.id == document.id }
            if (index < 0) saved += document else saved[index] = document
        }
        override suspend fun get(id: String): DocumentRecord? = saved.firstOrNull { it.id == id }
        override suspend fun recent(limit: Int): List<DocumentRecord> = saved.take(limit)
        override suspend fun search(query: String, limit: Int): List<DocumentSearchResult> = emptyList()
        override suspend fun delete(id: String) { saved.removeAll { it.id == id } }
    }
}
