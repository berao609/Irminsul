package com.irminsul.codex.integration.document

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.irminsul.codex.data.memory.IrminsulDatabase
import com.irminsul.codex.domain.assistant.AssistantSavedAnswerCitations
import com.irminsul.codex.domain.assistant.SavedAnswerCitationStatus
import com.irminsul.codex.domain.document.DocumentExtractionImportService
import com.irminsul.codex.domain.retrieval.RetrievalQuery
import com.irminsul.codex.domain.retrieval.RetrievalSource
import com.irminsul.codex.domain.vault.VaultExtractedBlock
import com.irminsul.codex.domain.vault.VaultExtractionFormat
import com.irminsul.codex.domain.vault.VaultExtractionResult
import com.irminsul.codex.domain.vault.VaultExtractionSource
import com.irminsul.codex.domain.vault.VaultExtractionState
import com.irminsul.codex.domain.vault.VaultSourceLocation
import com.irminsul.codex.integration.retrieval.DocumentRetrievalProvider
import com.irminsul.codex.integration.security.DocumentCipher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Exercises the real extraction-promotion, encrypted Room persistence, exact-source retrieval,
 * and saved-answer citation reopening path as one journey. This is instrumentation coverage;
 * it does not replace acceptance on a physical device with a real SAF provider.
 */
class LibraryAssistantJourneyTest {
    private lateinit var database: IrminsulDatabase
    private lateinit var repository: RoomDocumentRepository
    private lateinit var context: Context
    private lateinit var selectionStore: LibrarySelectionStore
    private val databaseName = "library-assistant-journey.db"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(databaseName)
        context.getSharedPreferences("irminsul_library_selection", Context.MODE_PRIVATE)
            .edit().clear().commit()
        selectionStore = LibrarySelectionStore(context)
        openDatabase()
    }

    @After
    fun tearDown() {
        runCatching { database.close() }
        selectionStore.selectedIds().forEach { selectionStore.setSelected(it, false) }
        context.getSharedPreferences("irminsul_library_selection", Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.deleteDatabase(databaseName)
    }

    @Test
    fun promotedPdfAndDocxSurviveRestartAndOnlySelectedSourceCanGroundAnswer() = runBlocking {
        var nextId = 0
        val importer = DocumentExtractionImportService(
            repository = repository,
            clock = { 1_700_000_000_000L },
            idFactory = { "journey-document-${++nextId}" }
        )
        val pdf = importer.save(
            extraction(
                displayName = "calculus.pdf",
                sourceUri = "content://study-provider/calculus",
                revision = "a".repeat(64),
                format = VaultExtractionFormat.PDF,
                handler = "android.pdf-text",
                page = 7,
                text = "Shared concept: the derivative of x squared is two x.",
                latex = "\\frac{d}{dx}x^2=2x"
            )
        )
        val docx = importer.save(
            extraction(
                displayName = "algebra.docx",
                sourceUri = "content://study-provider/algebra",
                revision = "b".repeat(64),
                format = VaultExtractionFormat.DOCX,
                handler = "android.docx-text",
                page = 2,
                text = "Shared concept: eigenvalues describe linear transformations.",
                selector = "word/document.xml:p[4]"
            )
        )

        assertEquals("PARTIAL", pdf.extractionState)
        assertEquals(7, pdf.passages.single().page)
        assertEquals("\\frac{d}{dx}x^2=2x", pdf.passages.single().latex)
        assertEquals("word/document.xml:p[4]", docx.passages.single().sourceSelector)
        assertEquals(2, repository.allForSemanticIndex().size)

        // Simulate closing and recreating the app's database/repository boundary.
        database.close()
        openDatabase()

        val restoredPdf = repository.get(pdf.id)
        val restoredDocx = repository.get(docx.id)
        assertEquals(pdf, restoredPdf)
        assertEquals(docx, restoredDocx)

        // Selection is user-owned durable state: recreate its store just as the app
        // would after process restart, then feed that exact allowlist into retrieval.
        selectionStore.setSelected(pdf.id, true)
        val reopenedSelectionStore = LibrarySelectionStore(context)
        assertEquals(setOf(pdf.id), reopenedSelectionStore.selectedIds())
        assertFalse(docx.id in reopenedSelectionStore.selectedIds())

        val evidence = DocumentRetrievalProvider(repository).retrieve(
            RetrievalQuery(
                text = "shared concept",
                allowedSources = setOf(RetrievalSource.DOCUMENTS),
                selectedRecordIdsBySource = mapOf(
                    RetrievalSource.DOCUMENTS to reopenedSelectionStore.selectedIds()
                )
            )
        )
        assertEquals(1, evidence.size)
        assertEquals("document:${pdf.id}:passage:0", evidence.single().id)
        assertTrue(evidence.single().provenance.contains("page 7"))
        assertTrue(evidence.single().provenance.contains("extraction partial"))
        assertEquals(pdf.id, evidence.single().sourceRecordId)

        val savedAnswer = "The source states the derivative result [source:verified:document:${pdf.id}:passage:0]."
        val reopenedCitation = AssistantSavedAnswerCitations.resolve(savedAnswer, repository).single()
        assertEquals(pdf.id, reopenedCitation.documentId)
        assertEquals(0, reopenedCitation.passageOrdinal)
        assertEquals("calculus.pdf", reopenedCitation.documentTitle)
        assertEquals(SavedAnswerCitationStatus.AVAILABLE_BUT_UNVERIFIED, reopenedCitation.status)

        // A stale citation must be visible rather than silently rebound to another source.
        val stale = AssistantSavedAnswerCitations.resolve(
            "Old answer [source:verified:document:${docx.id}:passage:99].",
            repository
        ).single()
        assertEquals(SavedAnswerCitationStatus.PASSAGE_MISSING, stale.status)
    }

    private fun openDatabase() {
        database = Room.databaseBuilder(context, IrminsulDatabase::class.java, databaseName).build()
        repository = RoomDocumentRepository(database.documentDao(), DocumentCipher(context))
    }

    private fun extraction(
        displayName: String,
        sourceUri: String,
        revision: String,
        format: VaultExtractionFormat,
        handler: String,
        page: Int,
        text: String,
        latex: String? = null,
        selector: String? = null
    ) = VaultExtractionResult(
        source = VaultExtractionSource(
            documentId = "opaque-${displayName}",
            displayName = displayName,
            mimeType = if (format == VaultExtractionFormat.PDF) "application/pdf" else null,
            revision = revision,
            sizeBytes = 4096,
            sourceUri = sourceUri
        ),
        format = format,
        handlerId = handler,
        handlerVersion = "1",
        state = if (format == VaultExtractionFormat.PDF) VaultExtractionState.PARTIAL else VaultExtractionState.COMPLETE,
        blocks = listOf(
            VaultExtractedBlock(
                type = if (latex == null) "paragraph" else "equation",
                text = text,
                location = VaultSourceLocation(page = page, selector = selector),
                semanticRole = if (latex == null) "paragraph" else "equation",
                alternateRepresentations = latex?.let { mapOf("latex" to it) }.orEmpty()
            )
        ),
        inputBytesRead = 4096,
        warnings = if (format == VaultExtractionFormat.PDF) listOf("One page could not be decoded.") else emptyList()
    )
}
