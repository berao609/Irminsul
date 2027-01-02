package com.irminsul.codex.presentation.viewmodel

import com.irminsul.codex.domain.document.DocumentFileStore
import com.irminsul.codex.domain.document.DocumentImportService
import com.irminsul.codex.domain.document.DocumentPassage
import com.irminsul.codex.domain.document.DocumentRecord
import com.irminsul.codex.domain.document.DocumentRepository
import com.irminsul.codex.domain.document.LibrarySelection
import com.irminsul.codex.domain.document.DocumentSearchResult
import com.irminsul.codex.domain.document.ImportedDocumentFile
import com.irminsul.codex.domain.document.ImportedDocumentMetadata
import com.irminsul.codex.domain.vault.VaultAttachment
import com.irminsul.codex.domain.vault.VaultAttachmentExtractor
import com.irminsul.codex.domain.vault.VaultExtractionBudget
import com.irminsul.codex.domain.vault.VaultExtractionFormat
import com.irminsul.codex.domain.vault.VaultExtractionResult
import com.irminsul.codex.domain.vault.VaultExtractionSource
import com.irminsul.codex.domain.vault.VaultExtractionState
import com.irminsul.codex.domain.vault.VaultExtractedBlock
import com.irminsul.codex.domain.vault.VaultSourceLocation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DocumentViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun successfulImportRefreshWinsOverOlderStartupSnapshot() = runTest(dispatcher) {
        val repository = DelayedInitialReadDocumentRepository()
        val fileStore = TestDocumentFileStore()
        val importService = DocumentImportService(fileStore, repository, clock = { 123L }, idFactory = { "doc-1" })
        val viewModel = DocumentViewModel(repository, importService, fileStore)

        // The ViewModel's startup read is deliberately held before it can return
        // an empty snapshot. Import then completes and starts a newer read.
        advanceUntilIdle()
        viewModel.importDocument("content://provider/notes")
        advanceUntilIdle()

        assertEquals(listOf("doc-1"), viewModel.uiState.value.documents.map { it.id })
        assertFalse(viewModel.uiState.value.isImporting)
        assertFalse(viewModel.uiState.value.isLoading)

        repository.releaseInitialRead.complete(Unit)
        advanceUntilIdle()

        // The older empty startup result must not overwrite the post-import list.
        assertEquals(listOf("doc-1"), viewModel.uiState.value.documents.map { it.id })
        assertEquals(2, repository.recentCalls)
        assertEquals("Imported notes.txt into encrypted local storage.", viewModel.uiState.value.message)
    }

    @Test
    fun assistantSourceSelectionRejectsTheFiftyFirstDocumentWithoutTruncating() = runTest(dispatcher) {
        val repository = DelayedInitialReadDocumentRepository()
        repository.records += (1..51).map { index ->
            DocumentRecord(
                id = "document-$index",
                title = "document-$index.txt",
                mediaType = "text/plain",
                sourceUri = "content://provider/$index",
                importedAtEpochMillis = index.toLong(),
                originalByteCount = 10,
                passages = listOf(DocumentPassage(0, "Document $index"))
            )
        }
        val selection = TestLibrarySelection()
        val fileStore = TestDocumentFileStore()
        val viewModel = DocumentViewModel(
            repository,
            DocumentImportService(fileStore, repository),
            fileStore,
            selectionStore = selection
        )
        repository.releaseInitialRead.complete(Unit)
        advanceUntilIdle()
        // The deliberately stale first snapshot is empty; load the repository-backed list before selecting.
        viewModel.refresh()
        advanceUntilIdle()

        (1..50).forEach { viewModel.setSelected("document-$it", true) }
        viewModel.setSelected("document-51", true)

        assertEquals(50, selection.selectedIds().size)
        assertFalse("document-51" in selection.selectedIds())
        assertTrue(viewModel.uiState.value.error.orEmpty().contains("limited to 50"))
    }

    @Test
    fun refreshPrunesDeletedSelectionsWithAtMostFourConcurrentLibraryReads() = runTest(dispatcher) {
        val repository = ConcurrentSelectionDocumentRepository()
        val selection = TestLibrarySelection()
        (1..12).forEach { selection.setSelected("document-$it", true) }
        val fileStore = TestDocumentFileStore()
        val viewModel = DocumentViewModel(
            repository,
            DocumentImportService(fileStore, repository),
            fileStore,
            selectionStore = selection
        )

        runCurrent()
        repository.fourReadsStarted.await()
        advanceUntilIdle()

        assertTrue("Selected-document lookups should overlap", repository.maximumConcurrentReads > 1)
        assertTrue("Selection refresh must cap concurrent reads at four",
            repository.maximumConcurrentReads <= 4)
        assertEquals((1..12).map { "document-$it" }.toSet(), selection.selectedIds())
        assertEquals(selection.selectedIds(), viewModel.uiState.value.selectedDocumentIds)
    }

    @Test
    fun repeatedRefreshCancelsPreviousSelectionLookupBatchBeforeStartingAnother() = runTest(dispatcher) {
        val repository = ConcurrentSelectionDocumentRepository()
        val selection = TestLibrarySelection()
        (1..12).forEach { selection.setSelected("document-$it", true) }
        val fileStore = TestDocumentFileStore()
        val viewModel = DocumentViewModel(
            repository,
            DocumentImportService(fileStore, repository),
            fileStore,
            selectionStore = selection
        )

        runCurrent()
        repository.fourReadsStarted.await()
        viewModel.refresh()
        runCurrent()
        advanceUntilIdle()

        assertTrue("A refresh must not overlap another refresh's selection batch",
            repository.maximumConcurrentReads <= 4)
        assertEquals(0, repository.currentConcurrentReads)
        assertEquals((1..12).map { "document-$it" }.toSet(), selection.selectedIds())
        assertFalse(viewModel.uiState.value.isLoading)
    }

    @Test
    fun successfulDocumentDeleteIsNotReportedAsFailedWhenSelectionCleanupFails() = runTest(dispatcher) {
        val document = DocumentRecord(
            id = "document-delete",
            title = "delete-me.txt",
            mediaType = "text/plain",
            sourceUri = "content://provider/delete-me",
            importedAtEpochMillis = 1,
            originalByteCount = 8,
            passages = listOf(DocumentPassage(0, "Delete this fixture"))
        )
        val repository = MutableDocumentRepository(document)
        val selection = FailingDeselectLibrarySelection(document.id)
        val fileStore = TestDocumentFileStore()
        val viewModel = DocumentViewModel(
            repository,
            DocumentImportService(fileStore, repository),
            fileStore,
            selectionStore = selection
        )
        advanceUntilIdle()

        viewModel.delete(document)
        advanceUntilIdle()

        assertEquals(null, repository.get(document.id))
        assertTrue(viewModel.uiState.value.documents.none { it.id == document.id })
        assertEquals(null, viewModel.uiState.value.deletingId)
        assertFalse(document.id in viewModel.uiState.value.selectedDocumentIds)
        assertTrue(viewModel.uiState.value.message.orEmpty().contains("Document deleted."))
        assertTrue("The test store simulates a persisted preference write failure",
            document.id in selection.selectedIds())
    }

    @Test
    fun directPdfImportUsesLocalExtractorAndPersistsPageProvenance() = runTest(dispatcher) {
        val repository = DelayedInitialReadDocumentRepository()
        val metadata = ImportedDocumentMetadata(
            title = "calculus.pdf",
            mediaType = "application/pdf",
            sourceUri = "content://provider/calculus",
            sizeBytes = 4096L
        )
        val fileStore = TestDocumentFileStore(metadata)
        val importService = DocumentImportService(fileStore, repository)
        val extractor = TestPdfExtractor()
        val viewModel = DocumentViewModel(repository, importService, fileStore, extractor)

        repository.releaseInitialRead.complete(Unit)
        advanceUntilIdle()
        viewModel.importDocument(metadata.sourceUri)
        advanceUntilIdle()

        val saved = repository.records.single()
        assertEquals("application/pdf", saved.mediaType)
        assertEquals("COMPLETE", saved.extractionState)
        assertEquals(3, saved.passages.single().page)
        assertEquals("equation", saved.passages.single().semanticRole)
        assertEquals(metadata.sourceUri, extractor.extractedAttachment?.contentUri)
        assertFalse(viewModel.uiState.value.isImporting)
        assertTrue(viewModel.uiState.value.message!!.contains("Assistant can retrieve"))
    }

    private class TestLibrarySelection : LibrarySelection {
        private val state = MutableStateFlow<Set<String>>(emptySet())
        override val selections = state
        override fun selectedIds(): Set<String> = state.value
        override fun setSelected(documentId: String, selected: Boolean) {
            state.value = if (selected) state.value + documentId else state.value - documentId
        }
        override fun retainExisting(existingIds: Set<String>) {
            state.value = state.value.intersect(existingIds)
        }
    }

    @Test
    fun directImageImportUsesLocalOcrAndPersistsRegionProvenance() = runTest(dispatcher) {
        val repository = DelayedInitialReadDocumentRepository()
        val metadata = ImportedDocumentMetadata(
            title = "lecture-slide.png",
            mediaType = "image/png",
            sourceUri = "content://provider/slide",
            sizeBytes = 2048L
        )
        val fileStore = TestDocumentFileStore(metadata)
        val importService = DocumentImportService(fileStore, repository)
        val extractor = TestImageExtractor()
        val viewModel = DocumentViewModel(repository, importService, fileStore, extractor)

        repository.releaseInitialRead.complete(Unit)
        advanceUntilIdle()
        viewModel.importDocument(metadata.sourceUri)
        advanceUntilIdle()

        val saved = repository.records.single()
        assertEquals("image/png", saved.mediaType)
        assertEquals("COMPLETE", saved.extractionState)
        assertEquals("android.mlkit.image-ocr", saved.extractionHandler)
        assertEquals("region:rendered-pixel:1,2,101,52@512x256", saved.passages.single().sourceSelector)
        assertTrue(viewModel.uiState.value.message!!.contains("Assistant can retrieve"))
        assertFalse(viewModel.uiState.value.isImporting)
    }

    private class TestDocumentFileStore(
        private val selectedMetadata: ImportedDocumentMetadata = ImportedDocumentMetadata(
            title = "notes.txt",
            mediaType = "text/plain",
            sourceUri = "content://provider/notes",
            sizeBytes = 24L
        )
    ) : DocumentFileStore {
        override suspend fun metadata(uri: String): ImportedDocumentMetadata =
            selectedMetadata.copy(sourceUri = uri)

        override suspend fun read(uri: String): ImportedDocumentFile = ImportedDocumentFile(
            title = selectedMetadata.title,
            mediaType = selectedMetadata.mediaType,
            sourceUri = uri,
            bytes = "A durable imported note.".toByteArray()
        )

        override suspend fun release(uri: String) = Unit
    }

    private class TestImageExtractor : VaultAttachmentExtractor {
        override fun supports(attachment: VaultAttachment): Boolean =
            attachment.mimeType == "image/png"

        override suspend fun extract(
            attachment: VaultAttachment,
            budget: VaultExtractionBudget
        ): VaultExtractionResult = VaultExtractionResult(
            source = VaultExtractionSource(
                documentId = attachment.documentId,
                displayName = attachment.displayName,
                mimeType = attachment.mimeType,
                revision = "e".repeat(64),
                sizeBytes = attachment.sizeBytes,
                sourceUri = attachment.contentUri
            ),
            format = VaultExtractionFormat.IMAGE,
            handlerId = "android.mlkit.image-ocr",
            handlerVersion = "2",
            state = VaultExtractionState.COMPLETE,
            blocks = listOf(
                VaultExtractedBlock(
                    type = "ocr-text",
                    text = "Printed study text.",
                    location = VaultSourceLocation(
                        regionLeft = 1, regionTop = 2, regionRight = 101, regionBottom = 52,
                        coordinateSpace = "rendered-pixel", coordinateWidth = 512, coordinateHeight = 256
                    ),
                    semanticRole = "text",
                    recognitionMethod = "mlkit-latin-text-v2"
                )
            ),
            inputBytesRead = 2048
        )
    }

    private class TestPdfExtractor : VaultAttachmentExtractor {
        var extractedAttachment: VaultAttachment? = null
        override fun supports(attachment: VaultAttachment): Boolean =
            attachment.mimeType == "application/pdf"

        override suspend fun extract(
            attachment: VaultAttachment,
            budget: VaultExtractionBudget
        ): VaultExtractionResult {
            extractedAttachment = attachment
            return VaultExtractionResult(
                source = VaultExtractionSource(
                    documentId = attachment.documentId,
                    displayName = attachment.displayName,
                    mimeType = attachment.mimeType,
                    revision = "a".repeat(64),
                    sizeBytes = attachment.sizeBytes,
                    sourceUri = attachment.contentUri
                ),
                format = VaultExtractionFormat.PDF,
                handlerId = "test.pdf",
                handlerVersion = "1",
                state = VaultExtractionState.COMPLETE,
                blocks = listOf(
                    VaultExtractedBlock(
                        type = "equation",
                        text = "x^2 + y^2 = z^2",
                        location = VaultSourceLocation(page = 3),
                        semanticRole = "equation",
                        alternateRepresentations = mapOf("latex" to "x^2+y^2=z^2")
                    )
                ),
                inputBytesRead = 4096
            )
        }
    }

    private class FailingDeselectLibrarySelection(
        selectedId: String
    ) : LibrarySelection {
        private val state = MutableStateFlow(setOf(selectedId))
        override val selections = state
        override fun selectedIds(): Set<String> = state.value
        override fun setSelected(documentId: String, selected: Boolean) {
            if (!selected) error("Simulated preference commit failure")
            state.value = state.value + documentId
        }
        override fun retainExisting(existingIds: Set<String>) {
            state.value = state.value.intersect(existingIds)
        }
    }

    private class MutableDocumentRepository(
        document: DocumentRecord
    ) : DocumentRepository {
        private val records = linkedMapOf(document.id to document)
        override suspend fun save(document: DocumentRecord) { records[document.id] = document }
        override suspend fun get(id: String): DocumentRecord? = records[id]
        override suspend fun recent(limit: Int): List<DocumentRecord> = records.values.take(limit)
        override suspend fun search(query: String, limit: Int): List<DocumentSearchResult> = emptyList()
        override suspend fun delete(id: String) { records.remove(id) }
    }

    private class ConcurrentSelectionDocumentRepository : DocumentRepository {
        private val activeReads = java.util.concurrent.atomic.AtomicInteger()
        @Volatile var maximumConcurrentReads = 0
            private set
        val fourReadsStarted = CompletableDeferred<Unit>()
        val currentConcurrentReads: Int get() = activeReads.get()

        override suspend fun save(document: DocumentRecord) = Unit

        override suspend fun get(id: String): DocumentRecord? {
            val active = activeReads.incrementAndGet()
            synchronized(this) { maximumConcurrentReads = maxOf(maximumConcurrentReads, active) }
            if (active == 4) fourReadsStarted.complete(Unit)
            try {
                kotlinx.coroutines.delay(10)
                return record(id)
            } finally {
                activeReads.decrementAndGet()
            }
        }

        override suspend fun recent(limit: Int): List<DocumentRecord> =
            (1..12).map { record("document-$it") }.take(limit)

        override suspend fun search(query: String, limit: Int): List<DocumentSearchResult> = emptyList()
        override suspend fun delete(id: String) = Unit

        private fun record(id: String) = DocumentRecord(
            id = id,
            title = "$id.txt",
            mediaType = "text/plain",
            sourceUri = "content://provider/$id",
            importedAtEpochMillis = 1,
            originalByteCount = 8,
            passages = listOf(DocumentPassage(0, "Study content"))
        )
    }

    private class DelayedInitialReadDocumentRepository : DocumentRepository {
        val releaseInitialRead = CompletableDeferred<Unit>()
        val records = mutableListOf<DocumentRecord>()
        var recentCalls = 0

        override suspend fun save(document: DocumentRecord) {
            records += document
        }

        override suspend fun get(id: String): DocumentRecord? = records.firstOrNull { it.id == id }

        override suspend fun recent(limit: Int): List<DocumentRecord> {
            recentCalls += 1
            if (recentCalls == 1) {
                releaseInitialRead.await()
                return emptyList()
            }
            return records
        }

        override suspend fun search(query: String, limit: Int): List<DocumentSearchResult> = emptyList()

        override suspend fun delete(id: String) {
            records.removeAll { it.id == id }
        }
    }
}
