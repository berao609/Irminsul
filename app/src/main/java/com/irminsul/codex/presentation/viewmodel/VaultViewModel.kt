package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.irminsul.codex.domain.vault.VaultFile
import com.irminsul.codex.domain.vault.VaultLocation
import com.irminsul.codex.domain.vault.VaultMarkdownDocument
import com.irminsul.codex.domain.vault.VaultMarkdownParser
import com.irminsul.codex.domain.vault.VaultNote
import com.irminsul.codex.domain.vault.VaultRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class VaultUiState(
    val vault: VaultLocation? = null,
    val files: List<VaultFile> = emptyList(),
    val selectedNote: VaultNote? = null,
    val selectedDocument: VaultMarkdownDocument? = null,
    val isLoading: Boolean = false,
    val isCreating: Boolean = false,
    val isSaving: Boolean = false,
    val error: String? = null,
    val message: String? = null
)

class VaultViewModel(private val repository: VaultRepository) : ViewModel() {
    private val _uiState = MutableStateFlow(VaultUiState())
    val uiState: StateFlow<VaultUiState> = _uiState.asStateFlow()
    init { refresh() }

    fun refresh() {
        if (_uiState.value.isLoading) return
        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            try {
                val vault = repository.currentVault()
                val files = if (vault?.isAvailable == true) repository.listMarkdownFiles() else emptyList()
                _uiState.update { it.copy(vault = vault, files = files, isLoading = false) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                _uiState.update { it.copy(isLoading = false, error = error.message ?: "Could not read the selected vault.") }
            }
        }
    }

    fun selectVault(treeUri: String) {
        _uiState.update { it.copy(isLoading = true, error = null, message = null, selectedNote = null, selectedDocument = null) }
        viewModelScope.launch {
            try {
                repository.selectVault(treeUri)
                val vault = repository.currentVault()
                val files = repository.listMarkdownFiles()
                _uiState.update { it.copy(vault = vault, files = files, isLoading = false,
                    message = "Vault connected. Original files remain in their selected folder.") }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                _uiState.update { it.copy(isLoading = false, error = error.message ?: "Could not connect this vault.") }
            }
        }
    }

    fun openNote(file: VaultFile) {
        viewModelScope.launch {
            try {
                val note = repository.readMarkdown(file)
                val document = VaultMarkdownParser.parse(note.content, note.file.displayName)
                _uiState.update { it.copy(selectedNote = note, selectedDocument = document, error = null, message = null) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                _uiState.update { it.copy(error = error.message ?: "Could not open this note.") }
            }
        }
    }

    fun closeNote() {
        _uiState.update { it.copy(selectedNote = null, selectedDocument = null, error = null, message = null) }
    }

    fun saveNote(content: String) {
        val note = _uiState.value.selectedNote ?: return
        if (_uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true, error = null, message = null) }
        viewModelScope.launch {
            try {
                val updated = repository.updateMarkdown(note.file, note.revision, content)
                val files = repository.listMarkdownFiles()
                _uiState.update { it.copy(selectedNote = updated,
                    selectedDocument = VaultMarkdownParser.parse(updated.content, updated.file.displayName),
                    files = files, isSaving = false,
                    message = "Saved " + updated.file.displayName + " to the selected vault.") }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                _uiState.update { it.copy(isSaving = false, error = error.message ?: "Could not save this note.") }
            }
        }
    }

    fun reloadSelectedNote() {
        _uiState.value.selectedNote?.file?.let(::openNote)
    }

    fun createNote(name: String) {
        if (_uiState.value.isCreating) return
        _uiState.update { it.copy(isCreating = true, error = null, message = null) }
        viewModelScope.launch {
            try {
                val file = repository.createMarkdown(name)
                val files = repository.listMarkdownFiles()
                _uiState.update { it.copy(files = files, isCreating = false, selectedNote = null,
                    selectedDocument = null, message = "Created " + file.displayName + " in the selected vault.") }
                openNote(file)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                _uiState.update { it.copy(isCreating = false, error = error.message ?: "Could not create this note.") }
            }
        }
    }

    class Factory(private val repository: VaultRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(VaultViewModel::class.java))
            return VaultViewModel(repository) as T
        }
    }
}
