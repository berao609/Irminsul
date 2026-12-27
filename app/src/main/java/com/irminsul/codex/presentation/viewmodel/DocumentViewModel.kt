package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.irminsul.codex.domain.document.DocumentFileStore
import com.irminsul.codex.domain.document.DocumentImportService
import com.irminsul.codex.domain.document.DocumentRecord
import com.irminsul.codex.domain.document.DocumentRepository
import com.irminsul.codex.domain.document.DocumentExtractionImportService
import com.irminsul.codex.domain.vault.VaultAttachment
import com.irminsul.codex.domain.vault.VaultAttachmentExtractor
import com.irminsul.codex.domain.vault.VaultExtractionBudget
import com.irminsul.codex.domain.vault.VaultExtractionState
import com.irminsul.codex.domain.document.LibrarySelection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.Job

const val MAX_LIBRARY_ASSISTANT_SELECTIONS = 50

data class DocumentUiState(
    val documents: List<DocumentRecord> = emptyList(),
    val isLoading: Boolean = false,
    val isImporting: Boolean = false,
    val deletingId: String? = null,
    val error: String? = null,
    val message: String? = null,
    val selectedDocumentIds: Set<String> = emptySet()
)

class DocumentViewModel(
    private val repository: DocumentRepository,
    private val importService: DocumentImportService,
    private val fileStore: DocumentFileStore,
    private val attachmentExtractor: VaultAttachmentExtractor? = null,
    private val selectionStore: LibrarySelection? = null
) : ViewModel() {
    private val _uiState = MutableStateFlow(DocumentUiState())
    val uiState: StateFlow<DocumentUiState> = _uiState.asStateFlow()
    private var refreshGeneration = 0L
    private var refreshJob: Job? = null
    private val selectionLookupSemaphore = Semaphore(MAX_CONCURRENT_SELECTION_LOOKUPS)

    init {
        selectionStore?.let { store ->
            _uiState.update { it.copy(selectedDocumentIds = store.selectedIds()) }
            viewModelScope.launch {
                store.selections.collect { selected -> _uiState.update { it.copy(selectedDocumentIds = selected) } }
            }
        }
        refresh()
    }

    fun setSelected(documentId: String, selected: Boolean) {
        val current = _uiState.value
        if (current.documents.none { it.id == documentId }) return
        // Read the store's latest value rather than waiting for its Flow collector.
        // Rapid consecutive taps can otherwise all observe the same stale UI snapshot
        // and exceed the hard selection cap before collection is dispatched.
        val selectedIds = selectionStore?.selectedIds() ?: current.selectedDocumentIds
        if (selected && documentId !in selectedIds &&
            selectedIds.size >= MAX_LIBRARY_ASSISTANT_SELECTIONS
        ) {
            _uiState.update {
                it.copy(
                    selectedDocumentIds = selectedIds,
                    error = "Assistant source selection is limited to $MAX_LIBRARY_ASSISTANT_SELECTIONS documents. Deselect one before adding another."
                )
            }
            return
        }
        try {
            selectionStore?.setSelected(documentId, selected)
            val updatedIds = if (selected) selectedIds + documentId else selectedIds - documentId
            _uiState.update { it.copy(selectedDocumentIds = updatedIds, error = null) }
        } catch (error: Exception) {
            _uiState.update {
                it.copy(
                    selectedDocumentIds = selectionStore?.selectedIds() ?: selectedIds,
                    error = error.message?.take(160) ?: "Library selection could not be saved."
                )
            }
        }
    }

    fun refresh() {
        refreshJob?.cancel()
        val generation = ++refreshGeneration
        _uiState.update { it.copy(isLoading = true, error = null) }
        refreshJob = viewModelScope.launch {
            try {
                val documents = repository.recent()
                selectionStore?.let { store ->
                    val selectedIds = store.selectedIds()
                    val stillAvailable = coroutineScope {
                        selectedIds.map { id ->
                            async {
                                id to selectionLookupSemaphore.withPermit { repository.get(id) != null }
                            }
                        }.awaitAll().filter { (_, exists) -> exists }.map { (id, _) -> id }.toSet()
                    }
                    store.retainExisting(stillAvailable, selectedIds)
                }
                if (generation == refreshGeneration) {
                    _uiState.update { it.copy(documents = documents, selectedDocumentIds = selectionStore?.selectedIds().orEmpty(), isLoading = false) }
                }
            } catch (cancelled: CancellationException) {
                if (generation == refreshGeneration) {
                    _uiState.update { it.copy(isLoading = false) }
                }
                throw cancelled
            } catch (_: Exception) {
                if (generation == refreshGeneration) {
                    _uiState.update {
                        it.copy(isLoading = false, error = "Could not load encrypted documents. No stored data was changed.")
                    }
                }
            }
        }
    }

    fun importDocument(uri: String) {
        if (_uiState.value.isImporting) return
        _uiState.update { it.copy(isImporting = true, error = null, message = null) }
        viewModelScope.launch {
            try {
                val metadata = fileStore.metadata(uri)
                val imported = if (metadata.mediaType in EXTRACTABLE_MEDIA_TYPES) {
                    val extractor = attachmentExtractor
                        ?: throw IllegalStateException("Local PDF/DOCX/image extraction is unavailable.")
                    if (metadata.sizeBytes != null && metadata.sizeBytes > MAX_EXTRACTION_INPUT_BYTES) {
                        throw IllegalArgumentException("The selected document exceeds the 32 MiB extraction limit.")
                    }
                    val attachment = VaultAttachment(
                        documentId = UriIdentity.forContentUri(uri),
                        displayName = metadata.title,
                        relativePath = "",
                        sizeBytes = metadata.sizeBytes,
                        mimeType = metadata.mediaType,
                        contentUri = metadata.sourceUri
                    )
                    require(extractor.supports(attachment)) {
                        "No safe local extraction handler supports this PDF or DOCX file."
                    }
                    val result = extractor.extract(
                        attachment,
                        VaultExtractionBudget(
                            maxInputBytes = MAX_EXTRACTION_INPUT_BYTES,
                            maxOutputCharacters = DocumentRecord.MAX_EXTRACTED_CHARACTERS.toLong(),
                            maxElapsedMillis = 20_000,
                            maxNestingDepth = 64,
                            maxRecords = 10_000,
                            maxPages = 20,
                            maxImagePixels = 12_000_000
                        )
                    )
                    if (result.state !in setOf(VaultExtractionState.COMPLETE, VaultExtractionState.PARTIAL)) {
                        throw IllegalArgumentException(
                            result.warnings.firstOrNull()?.take(180)
                                ?: "The selected document could not be extracted safely."
                        )
                    }
                    DocumentExtractionImportService(repository).save(result)
                } else {
                    importService.ingest(uri)
                }
                _uiState.update {
                    it.copy(
                        isImporting = false,
                        message = if (imported.extractionState != null) {
                            "Imported ${imported.title} with ${imported.extractionState.lowercase()} local extraction. Assistant can retrieve its saved passages."
                        } else {
                            "Imported ${imported.title} into encrypted local storage."
                        }
                    )
                }
                refresh()
            } catch (cancelled: CancellationException) {
                _uiState.update { it.copy(isImporting = false) }
                throw cancelled
            } catch (error: Exception) {
                _uiState.update {
                    it.copy(
                        isImporting = false,
                        error = error.message?.take(180)
                            ?: "The selected document could not be imported."
                    )
                }
            }
        }
    }

    fun delete(document: DocumentRecord) {
        if (_uiState.value.deletingId != null) return
        _uiState.update { it.copy(deletingId = document.id, error = null, message = null) }
        viewModelScope.launch {
            try {
                repository.delete(document.id)
                val selectionCleanupFailed = try {
                    selectionStore?.setSelected(document.id, false)
                    false
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // The document deletion is already committed. A failed preference
                    // cleanup must not misreport the destructive operation as a failure.
                    true
                }
                runCatching { fileStore.release(document.sourceUri) }
                _uiState.update {
                    it.copy(
                        documents = it.documents.filterNot { item -> item.id == document.id },
                        selectedDocumentIds = it.selectedDocumentIds - document.id,
                        deletingId = null,
                        message = if (selectionCleanupFailed) {
                            "Document deleted. Its saved Assistant selection could not be cleared yet and will be reconciled on the next successful refresh."
                        } else {
                            "Document deleted from local storage."
                        }
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(deletingId = null, error = "Could not delete this document. Its stored data was not changed.")
                }
            }
        }
    }

    private object UriIdentity {
        fun forContentUri(value: String): String =
            java.security.MessageDigest.getInstance("SHA-256")
                .digest(value.toByteArray(Charsets.UTF_8))
                .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
    }

    private companion object {
        const val MAX_EXTRACTION_INPUT_BYTES = 32L * 1024 * 1024
        const val MAX_CONCURRENT_SELECTION_LOOKUPS = 4
        val EXTRACTABLE_MEDIA_TYPES = setOf(
            "application/pdf",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "image/png",
            "image/jpeg",
            "image/webp",
            "image/bmp",
            "image/gif"
        )
    }

    class Factory(
        private val repository: DocumentRepository,
        private val importService: DocumentImportService,
        private val fileStore: DocumentFileStore,
        private val attachmentExtractor: VaultAttachmentExtractor? = null,
        private val selectionStore: LibrarySelection? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(DocumentViewModel::class.java)) {
                "Unknown ViewModel class: " + modelClass.name
            }
            return DocumentViewModel(repository, importService, fileStore, attachmentExtractor, selectionStore) as T
        }
    }
}
