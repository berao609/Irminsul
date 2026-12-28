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
                latex = "\\frac{d}{dx}x^2=2x",
                selector = "page[7]/block[1]"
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

        // A saved DOCX citation must reopen against the exact structural package
        // location after repository recreation, without pretending the location
        // proves which source revision the model saw during answer generation.
        val docxAnswer = "The table evidence [source:verified:document:${docx.id}:passage:0]."
        val reopenedDocxCitation = AssistantSavedAnswerCitations.resolve(
            docxAnswer,
            repository
        ).single()
        assertEquals(docx.id, reopenedDocxCitation.documentId)
        assertEquals(0, reopenedDocxCitation.passageOrdinal)
        assertEquals(SavedAnswerCitationStatus.AVAILABLE_BUT_UNVERIFIED, reopenedDocxCitation.status)

        val savedDocxAnswer = """
            ---
            type: assistant-generated-answer
            source_citations:
              - document_id: "${docx.id}"
                passage_ordinal: 0
                source_revision_at_save: "${"b".repeat(64)}"
                source_page_at_save: 2
                source_selector_at_save: "word/document.xml:p[4]"
            ---

            # Saved DOCX answer

            The table evidence [source:verified:document:${docx.id}:passage:0].
        """.trimIndent()
        val reopenedDocxSnapshot = AssistantSavedAnswerCitations.resolveSavedNote(
            savedDocxAnswer,
            repository
        ).single()
        assertEquals(
            SavedAnswerCitationStatus.SOURCE_REVISION_MATCHES_SAVE_SNAPSHOT,
            reopenedDocxSnapshot.status
        )
        assertEquals(2, reopenedDocxSnapshot.pageAtSave)
        assertEquals("word/document.xml:p[4]", reopenedDocxSnapshot.selectorAtSave)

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

        val savedAnswerNote = """
            ---
            type: assistant-generated-answer
            source_revision_status: captured-at-save-only-not-answer-generation
            source_citations:
              - document_id: "${pdf.id}"
                passage_ordinal: 0
                source_revision_at_save: "${"a".repeat(64)}"
                source_page_at_save: 7
                source_selector_at_save: "page[7]/block[1]"
            ---

            # Saved answer

            The derivative result [source:verified:document:${pdf.id}:passage:0].
        """.trimIndent()
        val matchingSnapshot = AssistantSavedAnswerCitations.resolveSavedNote(savedAnswerNote, repository).single()
        assertEquals(SavedAnswerCitationStatus.SOURCE_REVISION_MATCHES_SAVE_SNAPSHOT, matchingSnapshot.status)
        assertEquals(7, matchingSnapshot.pageAtSave)
        assertEquals("page[7]/block[1]", matchingSnapshot.selectorAtSave)

        val currentPdf = requireNotNull(restoredPdf)
        repository.replace(
            currentPdf.copy(
                sourceRevision = "c".repeat(64),
                passages = listOf(
                    currentPdf.passages.single().copy(
                        text = "Updated source: the derivative of x squared is still two x."
                    )
                )
            )
        )
        val changedSnapshot = AssistantSavedAnswerCitations.resolveSavedNote(savedAnswerNote, repository).single()
        assertEquals(SavedAnswerCitationStatus.SOURCE_REVISION_CHANGED_SINCE_SAVE, changedSnapshot.status)
        assertEquals("a".repeat(64), changedSnapshot.sourceRevisionAtSave)
        assertEquals("c".repeat(64), changedSnapshot.currentSourceRevision)

        // A stale citation must be visible rather than silently rebound to another source.
        val stale = AssistantSavedAnswerCitations.resolve(
            "Old answer [source:verified:document:${docx.id}:passage:99].",
            repository
        ).single()
        assertEquals(SavedAnswerCitationStatus.PASSAGE_MISSING, stale.status)
    }


    @Test
    fun promotedOcrImageRetainsRegionConfidenceAndUncertaintyAcrossRestartAndRetrieval() = runBlocking {
        val importer = DocumentExtractionImportService(
            repository = repository,
            clock = { 1_700_000_100_000L },
            idFactory = { "journey-ocr-image" }
        )
        val selector = "region:rendered-pixel:12,24,612,224@1200x600"
        val image = importer.save(
            VaultExtractionResult(
                source = VaultExtractionSource(
                    documentId = "opaque-study-slide",
                    displayName = "study-slide.png",
                    mimeType = "image/png",
                    revision = "d".repeat(64),
                    sizeBytes = 8192,
                    sourceUri = "content://study-provider/study-slide"
                ),
                format = VaultExtractionFormat.IMAGE,
                handlerId = "android.mlkit.image-ocr",
                handlerVersion = "2",
                state = VaultExtractionState.COMPLETE,
                blocks = listOf(
                    VaultExtractedBlock(
                        type = "ocr-text",
                        text = "Mitochondria produce ATP through cellular respiration.",
                        location = VaultSourceLocation(
                            regionLeft = 12,
                            regionTop = 24,
                            regionRight = 612,
                            regionBottom = 224,
                            coordinateSpace = "rendered-pixel",
                            coordinateWidth = 1200,
                            coordinateHeight = 600
                        ),
                        semanticRole = "text",
                        confidence = 0.91,
                        recognitionMethod = "mlkit-latin-text-v2",
                        warnings = listOf("OCR transcription is unverified; compare it with the original image.")
                    )
                ),
                inputBytesRead = 8192,
                warnings = listOf("OCR transcription is unverified; compare it with the original image.")
            )
        )

        assertEquals("image/png", image.mediaType)
        assertEquals(selector, image.passages.single().sourceSelector)
        assertEquals(0.91, image.passages.single().recognitionConfidence!!, 0.0001)
        assertTrue(image.extractionWarnings.any { it.contains("unverified") })

        database.close()
        openDatabase()
        val restored = requireNotNull(repository.get(image.id))
        assertEquals(image, restored)

        selectionStore.setSelected(image.id, true)
        val evidence = DocumentRetrievalProvider(repository).retrieve(
            RetrievalQuery(
                text = "mitochondria ATP respiration",
                allowedSources = setOf(RetrievalSource.DOCUMENTS),
                selectedRecordIdsBySource = mapOf(
                    RetrievalSource.DOCUMENTS to selectionStore.selectedIds()
                )
            )
        )
        assertEquals(1, evidence.size)
        assertEquals(image.id, evidence.single().sourceRecordId)
        val citation = AssistantSavedAnswerCitations.resolve(
            "The image describes ATP production [source:verified:document:" + image.id + ":passage:0].",
            repository
        ).single()
        assertEquals(SavedAnswerCitationStatus.AVAILABLE_BUT_UNVERIFIED, citation.status)
        assertEquals(image.id, citation.documentId)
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
