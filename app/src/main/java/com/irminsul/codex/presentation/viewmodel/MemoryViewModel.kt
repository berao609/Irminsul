package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.irminsul.codex.domain.memory.MemoryCategory
import com.irminsul.codex.domain.memory.MemoryProvenance
import com.irminsul.codex.domain.memory.MemoryRecord
import com.irminsul.codex.domain.memory.MemoryRepository
import com.irminsul.codex.domain.memory.MemorySourceType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class MemoryUiState(
    val records: List<MemoryRecord> = emptyList(),
    val selectedRecord: MemoryRecord? = null,
    val searchQuery: String = "",
    val searchResults: List<MemoryRecord>? = null,
    val isSearching: Boolean = false,
    val searchFailed: Boolean = false,
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val error: String? = null,
    val message: String? = null
)

/** Coordinates local memory capture, browsing, and revision review. */
class MemoryViewModel(
    private val repository: MemoryRepository
) : ViewModel() {
    private val _uiState = MutableStateFlow(MemoryUiState())
    private var searchJob: Job? = null
    val uiState: StateFlow<MemoryUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        if (_uiState.value.isLoading) return
        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            try {
                val records = repository.recent()
                _uiState.update { current ->
                    val selectedId = current.selectedRecord?.id
                    current.copy(
                        records = records,
                        selectedRecord = selectedId?.let { id ->
                            records.firstOrNull { it.id == id } ?: current.selectedRecord
                        },
                        isLoading = false
                    )
                }
                _uiState.value.searchQuery.takeIf(String::isNotBlank)?.let(::search)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        error = "Could not load saved memories. Your stored data was not changed."
                    )
                }
            }
        }
    }

    fun capture(content: String, category: MemoryCategory) {
        val cleanContent = content.trim()
        if (cleanContent.isEmpty() || _uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true, error = null, message = null) }
        viewModelScope.launch {
            try {
                val now = System.currentTimeMillis()
                repository.create(
                    MemoryRecord(
                        id = UUID.randomUUID().toString(),
                        category = category,
                        content = cleanContent,
                        createdAtEpochMillis = now,
                        updatedAtEpochMillis = now,
                        provenance = MemoryProvenance(
                            sourceType = MemorySourceType.USER_PROVIDED,
                            sourceId = "manual-capture",
                            capturedAtEpochMillis = now
                        )
                    )
                )
                _uiState.update {
                    it.copy(isSaving = false, message = "Memory saved on this device.")
                }
                refresh()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        error = "Could not save this memory. The existing records were left unchanged."
                    )
                }
            }
        }
    }

    fun search(query: String) {
        searchJob?.cancel()
        _uiState.update { it.copy(searchQuery = query, searchResults = null, isSearching = query.isNotBlank(), searchFailed = false, error = null) }
        if (query.isBlank()) return
        searchJob = viewModelScope.launch {
            try {
                val results = repository.search(query)
                _uiState.update { current ->
                    if (current.searchQuery == query) current.copy(searchResults = results, isSearching = false) else current
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { current ->
                    if (current.searchQuery == query) current.copy(isSearching = false, searchFailed = true, error = "Could not search saved memories. Your stored data was not changed.") else current
                }
            }
        }
    }

    fun selectRecord(id: String) {
        viewModelScope.launch {
            try {
                val record = repository.get(id)
                _uiState.update { it.copy(selectedRecord = record, error = null) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(error = "Could not open this memory. Its saved data was not changed.")
                }
            }
        }
    }

    fun closeRecord() {
        _uiState.update { it.copy(selectedRecord = null, message = null, error = null) }
    }

    fun reviseSelected(content: String) {
        val cleanContent = content.trim()
        val current = _uiState.value.selectedRecord ?: return
        if (cleanContent.isEmpty() || _uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true, error = null, message = null) }
        viewModelScope.launch {
            try {
                val now = System.currentTimeMillis()
                val updated = repository.appendRevision(
                    id = current.id,
                    expectedRevision = current.revisions.last().revision,
                    content = cleanContent,
                    recordedAtEpochMillis = now,
                    provenance = MemoryProvenance(
                        sourceType = MemorySourceType.USER_PROVIDED,
                        sourceId = "manual-revision",
                        capturedAtEpochMillis = now
                    )
                )
                _uiState.update {
                    it.copy(
                        selectedRecord = updated,
                        isSaving = false,
                        message = "A new revision was saved. Previous versions remain available."
                    )
                }
                refresh()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        error = "Could not save this revision. The previous version remains intact."
                    )
                }
            }
        }
    }

    class Factory(
        private val repository: MemoryRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(MemoryViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return MemoryViewModel(repository) as T
        }
    }
}
