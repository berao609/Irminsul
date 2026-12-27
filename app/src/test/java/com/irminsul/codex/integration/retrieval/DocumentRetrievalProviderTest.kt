package com.irminsul.codex.integration.retrieval

import com.irminsul.codex.domain.document.DocumentPassage
import com.irminsul.codex.domain.document.DocumentRecord
import com.irminsul.codex.domain.document.DocumentRepository
import com.irminsul.codex.domain.document.DocumentSearchResult
import com.irminsul.codex.domain.retrieval.RetrievalMethod
import com.irminsul.codex.domain.retrieval.RetrievalQuery
import com.irminsul.codex.domain.retrieval.RetrievalSource
import com.irminsul.codex.domain.retrieval.RetrievalEvidenceState
import com.irminsul.codex.domain.model.StructuredData
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentRetrievalProviderTest {
    @Test
    fun exactDocumentSelectionExcludesOtherMatchingLibraryDocuments(): Unit = runBlocking {
        val first = DocumentRecord(
            id = "selected-pdf", title = "selected.pdf", mediaType = "application/pdf",
            sourceUri = "content://provider/selected", importedAtEpochMillis = 1L,
            originalByteCount = 128, passages = listOf(DocumentPassage(0, "derivative study notes"))
        )
        val second = first.copy(
            id = "unselected-pdf", title = "unselected.pdf",
            sourceUri = "content://provider/unselected"
        )
        val repository = object : DocumentRepository {
            override suspend fun save(document: DocumentRecord) = Unit
            override suspend fun get(id: String): DocumentRecord? = null
            override suspend fun recent(limit: Int): List<DocumentRecord> = listOf(first, second)
            override suspend fun search(query: String, limit: Int): List<DocumentSearchResult> =
                listOf(first, second).map { DocumentSearchResult(it, it.passages.single(), 0.9f) }
            override suspend fun delete(id: String) = Unit
        }
        val results = DocumentRetrievalProvider(repository).retrieve(
            RetrievalQuery(
                text = "derivative study",
                allowedSources = setOf(RetrievalSource.DOCUMENTS),
                selectedRecordIdsBySource = mapOf(RetrievalSource.DOCUMENTS to setOf("selected-pdf"))
            )
        )
        assertEquals(listOf("selected-pdf"), results.map { it.sourceRecordId })
    }

    @Test
    fun exposesPdfPageEquationAndExtractionProvenanceToAssistant(): Unit = runBlocking {
        val document = DocumentRecord(
            id = "pdf-source-1",
            title = "calculus.pdf",
            mediaType = "application/pdf",
            sourceUri = "content://provider/calculus",
            importedAtEpochMillis = 1_700_000_000_000L,
            originalByteCount = 4096,
            passages = listOf(
                DocumentPassage(
                    ordinal = 0,
                    text = "The derivative of x squared is two x.",
                    page = 6,
                    semanticRole = "equation",
                    latex = "\\frac{d}{dx}x^2=2x"
                )
            ),
            extractionState = "PARTIAL",
            extractionHandler = "android.pdf-text",
            extractionVersion = "3",
            sourceRevision = "a".repeat(64),
            extractionWarnings = listOf("One page could not be decoded.")
        )
        val repository = object : DocumentRepository {
            override suspend fun save(document: DocumentRecord) = Unit
            override suspend fun get(id: String): DocumentRecord? = null
            override suspend fun recent(limit: Int): List<DocumentRecord> = listOf(document)
            override suspend fun search(query: String, limit: Int): List<DocumentSearchResult> =
                listOf(DocumentSearchResult(document, document.passages.single(), 0.9f))
            override suspend fun delete(id: String) = Unit
        }

        val evidence = DocumentRetrievalProvider(repository).retrieve(
            RetrievalQuery(
                text = "derivative x squared",
                allowedSources = setOf(RetrievalSource.DOCUMENTS)
            )
        ).single()

        assertEquals(RetrievalSource.DOCUMENTS, evidence.source)
        assertEquals(RetrievalMethod.LEXICAL, evidence.method)
        assertEquals(RetrievalEvidenceState.IMPORTED, evidence.state)
        assertTrue(evidence.provenance.contains("extraction partial"))
        assertTrue(evidence.provenance.contains("handler android.pdf-text"))
        assertTrue(evidence.provenance.contains("v3"))
        assertTrue(evidence.provenance.contains("page 6"))
        assertTrue(evidence.provenance.contains("block equation"))
        assertTrue(evidence.provenance.contains("One page could not be decoded"))
        val payload = evidence.payload!!.fields
        assertEquals(StructuredData.NumberValue("6"), payload["source_page"])
        assertEquals(
            StructuredData.StringValue("\\frac{d}{dx}x^2=2x"),
            payload["latex"]
        )
        assertEquals(StructuredData.StringValue("PARTIAL"), payload["extraction_state"])
        assertEquals(StructuredData.StringValue("android.pdf-text"), payload["extraction_handler"])
        assertEquals(StructuredData.StringValue("3"), payload["extraction_version"])
        assertEquals(
            StructuredData.ArrayValue(listOf(StructuredData.StringValue("One page could not be decoded."))),
            payload["extraction_warnings"]
        )
        assertEquals(StructuredData.StringValue("a".repeat(64)), payload["source_revision"])
    }

    @Test
    fun selectablePdfEquationCandidateRemainsUnverifiedAndNeverClaimsLatexRecognition(): Unit = runBlocking {
        val warning = "Extracted from selectable PDF text using notation heuristics. This is not verified mathematical recognition or LaTeX transcription; verify it against the source page."
        val document = DocumentRecord(
            id = "pdf-equation-candidate",
            title = "equation-candidates.pdf",
            mediaType = "application/pdf",
            sourceUri = "content://provider/equation-candidates",
            importedAtEpochMillis = 1_700_000_100_000L,
            originalByteCount = 8192,
            passages = listOf(
                DocumentPassage(
                    ordinal = 0,
                    text = "x^2 + y^2 = z^2",
                    page = 4,
                    semanticRole = "equation-candidate",
                    sourceSelector = "page-text-utf16:144-159"
                )
            ),
            extractionState = "PARTIAL",
            extractionHandler = "android.pdf-text",
            extractionVersion = "4",
            sourceRevision = "b".repeat(64),
            extractionWarnings = listOf(warning)
        )
        val repository = object : DocumentRepository {
            override suspend fun save(document: DocumentRecord) = Unit
            override suspend fun get(id: String): DocumentRecord? = null
            override suspend fun recent(limit: Int): List<DocumentRecord> = listOf(document)
            override suspend fun search(query: String, limit: Int): List<DocumentSearchResult> =
                listOf(DocumentSearchResult(document, document.passages.single(), 0.9f))
            override suspend fun delete(id: String) = Unit
        }

        val evidence = DocumentRetrievalProvider(repository).retrieve(
            RetrievalQuery(
                text = "Pythagorean theorem equation",
                allowedSources = setOf(RetrievalSource.DOCUMENTS),
                selectedRecordIdsBySource = mapOf(
                    RetrievalSource.DOCUMENTS to setOf(document.id)
                )
            )
        ).single()

        assertTrue(evidence.provenance.contains("page 4"))
        assertTrue(evidence.provenance.contains("block equation-candidate"))
        assertTrue(evidence.provenance.contains(warning))
        val payload = evidence.payload!!.fields
        assertEquals(StructuredData.NumberValue("4"), payload["source_page"])
        assertEquals(StructuredData.StringValue("PARTIAL"), payload["extraction_state"])
        assertEquals(
            StructuredData.ArrayValue(listOf(StructuredData.StringValue(warning))),
            payload["extraction_warnings"]
        )
        assertTrue("Unverified candidates must not be exposed as recognized LaTeX.", payload["latex"] == null)
    }
}
