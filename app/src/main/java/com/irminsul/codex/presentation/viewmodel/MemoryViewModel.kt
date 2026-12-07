package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.irminsul.codex.domain.memory.MemoryArchiveFileStore
import com.irminsul.codex.domain.memory.MemoryArchiveService
import com.irminsul.codex.domain.memory.MemoryCategory
import com.irminsul.codex.domain.memory.MemoryImportConflictException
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
    val isExportingArchive: Boolean = false,
    val isRestoringArchive: Boolean = false,
    val error: String? = null,
    val message: String? = null
)

/** Coordinates local memory capture, browsing, revision review, and portable backup. */
class MemoryViewModel(
    private val repository: MemoryRepository,
    private val archiveService: MemoryArchiveService,
    private val archiveFileStore: MemoryArchiveFileStore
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

    fun exportArchive(destination: String, recoveryKey: CharArray) {
        val current = _uiState.value
        if (current.isExportingArchive || current.isRestoringArchive) {
            recoveryKey.fill('\u0000')
            return
        }
        _uiState.update {
            it.copy(isExportingArchive = true, error = null, message = null)
        }
        viewModelScope.launch {
            var archive: ByteArray? = null
            try {
                val encryptedArchive = archiveService.createArchive(recoveryKey, System.currentTimeMillis())
                archive = encryptedArchive
                archiveFileStore.write(destination, encryptedArchive)
                _uiState.update {
                    it.copy(
                        isExportingArchive = false,
                        message = "Encrypted memory backup saved. Keep your recovery key separate from this file."
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        isExportingArchive = false,
                        error = "Could not create or save the encrypted backup. Your saved memories were not changed."
                    )
                }
            } finally {
                recoveryKey.fill('\u0000')
                archive?.fill(0)
            }
        }
    }

    fun cancelArchiveExport() {
        _uiState.update {
            it.copy(
                isExportingArchive = false,
                message = "Backup export cancelled. Your saved memories were not changed."
            )
        }
    }

    fun failArchiveExport() {
        _uiState.update {
            it.copy(
                isExportingArchive = false,
                error = "Could not open the backup file location. Your saved memories were not changed."
            )
        }
    }

    fun failArchiveRestore() {
        _uiState.update {
            it.copy(
                isRestoringArchive = false,
                error = "Could not read the selected backup file. Your saved memories were not changed."
            )
        }
    }

    fun restoreArchive(source: String, recoveryKey: CharArray) {
        val current = _uiState.value
        if (current.isExportingArchive || current.isRestoringArchive) {
            recoveryKey.fill('\u0000')
            return
        }
        _uiState.update {
            it.copy(isRestoringArchive = true, error = null, message = null)
        }
        viewModelScope.launch {
            var archive: ByteArray? = null
            try {
                val selectedArchive = archiveFileStore.read(source)
                archive = selectedArchive
                val restoredCount = archiveService.restoreArchive(selectedArchive, recoveryKey)
                _uiState.update {
                    it.copy(
                        isRestoringArchive = false,
                        message = if (restoredCount == 0) {
                            "The backup is valid but contains no memories. Nothing was added."
                        } else {
                            "Restored " + restoredCount + " memories. Existing records were not overwritten."
                        }
                    )
                }
                refresh()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (conflict: MemoryImportConflictException) {
                _uiState.update {
                    it.copy(
                        isRestoringArchive = false,
                        error = "Restore stopped because " + conflict.conflictingIds.size +
                            " memory ID(s) already exist. No records were imported or overwritten."
                    )
                }
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        isRestoringArchive = false,
                        error = "Could not restore this backup. Check the recovery key and file, then try again. Existing memories were not overwritten."
                    )
                }
            } finally {
                recoveryKey.fill('\u0000')
                archive?.fill(0)
            }
        }
    }

    class Factory(
        private val repository: MemoryRepository,
        private val archiveService: MemoryArchiveService,
        private val archiveFileStore: MemoryArchiveFileStore
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(MemoryViewModel::class.java)) {
                "Unknown ViewModel class: " + modelClass.name
            }
            return MemoryViewModel(repository, archiveService, archiveFileStore) as T
        }
    }
}
