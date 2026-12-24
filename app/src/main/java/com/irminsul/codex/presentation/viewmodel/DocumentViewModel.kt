package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.irminsul.codex.domain.document.DocumentFileStore
import com.irminsul.codex.domain.document.DocumentImportService
import com.irminsul.codex.domain.document.DocumentRecord
import com.irminsul.codex.domain.document.DocumentRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DocumentUiState(
    val documents: List<DocumentRecord> = emptyList(),
    val isLoading: Boolean = false,
    val isImporting: Boolean = false,
    val deletingId: String? = null,
    val error: String? = null,
    val message: String? = null
)

class DocumentViewModel(
    private val repository: DocumentRepository,
    private val importService: DocumentImportService,
    private val fileStore: DocumentFileStore
) : ViewModel() {
    private val _uiState = MutableStateFlow(DocumentUiState())
    val uiState: StateFlow<DocumentUiState> = _uiState.asStateFlow()
    private var refreshGeneration = 0L

    init { refresh() }

    fun refresh() {
        val generation = ++refreshGeneration
        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            try {
                val documents = repository.recent()
                if (generation == refreshGeneration) {
                    _uiState.update { it.copy(documents = documents, isLoading = false) }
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
                val imported = importService.ingest(uri)
                _uiState.update {
                    it.copy(
                        isImporting = false,
                        message = "Imported ${imported.title} into encrypted local storage."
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
                runCatching { fileStore.release(document.sourceUri) }
                _uiState.update {
                    it.copy(
                        documents = it.documents.filterNot { item -> item.id == document.id },
                        deletingId = null,
                        message = "Document deleted from local storage."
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

    class Factory(
        private val repository: DocumentRepository,
        private val importService: DocumentImportService,
        private val fileStore: DocumentFileStore
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(DocumentViewModel::class.java)) {
                "Unknown ViewModel class: " + modelClass.name
            }
            return DocumentViewModel(repository, importService, fileStore) as T
        }
    }
}
