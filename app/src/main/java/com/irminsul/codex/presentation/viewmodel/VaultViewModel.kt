package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.irminsul.codex.domain.vault.VaultAttachment
import com.irminsul.codex.domain.vault.VaultFile
import com.irminsul.codex.domain.vault.VaultFolder
import com.irminsul.codex.domain.vault.VaultFolderTree
import com.irminsul.codex.domain.vault.VaultGraphIndex
import com.irminsul.codex.domain.vault.VaultLocation
import com.irminsul.codex.domain.vault.VaultLinkIndex
import com.irminsul.codex.domain.vault.VaultLinkResolver
import com.irminsul.codex.domain.vault.VaultMarkdownDocument
import com.irminsul.codex.domain.vault.VaultMarkdownParser
import com.irminsul.codex.domain.vault.VaultRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job

data class VaultUiState(
    val vault: VaultLocation? = null,
    val files: List<VaultFile> = emptyList(),
    val folders: List<VaultFolder> = emptyList(),
    val attachments: List<VaultAttachment> = emptyList(),
    val searchResults: List<com.irminsul.codex.domain.vault.VaultSearchResult> = emptyList(),
    val searchCoverage: com.irminsul.codex.domain.vault.VaultSearchCoverage? = null,
    val searchQuery: String = "",
    val isSearching: Boolean = false,
    val searchError: String? = null,
    val selectedNote: com.irminsul.codex.domain.vault.VaultNote? = null,
    val selectedDocument: VaultMarkdownDocument? = null,
    val linkIndex: VaultLinkIndex? = null,
    val graph: VaultGraphIndex? = null,
    val isBuildingGraph: Boolean = false,
    val graphError: String? = null,
    val isLoading: Boolean = false,
    val isCreating: Boolean = false,
    val isSaving: Boolean = false,
    val isMutating: Boolean = false,
    val currentFolderPath: String = "",
    val error: String? = null,
    val message: String? = null
)

class VaultViewModel(private val repository: VaultRepository) : ViewModel() {
    private val _uiState = MutableStateFlow(VaultUiState())
    val uiState: StateFlow<VaultUiState> = _uiState.asStateFlow()
    private var searchJob: Job? = null
    private var graphJob: Job? = null
    init { refresh() }

    fun refresh() {
        if (_uiState.value.isLoading) return
        searchJob?.cancel()
        graphJob?.cancel()
        _uiState.update { it.copy(isLoading = true, error = null, graph = null, isBuildingGraph = false, graphError = null) }
        viewModelScope.launch {
            try {
                val vault = repository.currentVault()
                val listing = if (vault?.isAvailable == true) repository.listSnapshot() else null
                _uiState.update {
                    it.copy(
                        vault = vault,
                        files = listing?.files.orEmpty(),
                        folders = listing?.folders.orEmpty(),
                        attachments = listing?.attachments.orEmpty(),
                        isLoading = false
                    )
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                _uiState.update { it.copy(isLoading = false, error = error.message ?: "Could not read the selected vault.") }
            }
        }
    }

    fun selectVault(treeUri: String) {
        searchJob?.cancel()
        graphJob?.cancel()
        _uiState.update { it.copy(isLoading = true, error = null, message = null, graph = null, isBuildingGraph = false, graphError = null, searchQuery = "", searchResults = emptyList(),
            searchCoverage = null, isSearching = false, searchError = null, selectedNote = null, selectedDocument = null, linkIndex = null, currentFolderPath = "") }
        viewModelScope.launch {
            try {
                repository.selectVault(treeUri)
                val vault = repository.currentVault()
                val listing = repository.listSnapshot()
                val files = listing.files
                val folders = listing.folders
                val attachments = listing.attachments
                _uiState.update { it.copy(vault = vault, files = files, folders = folders, attachments = attachments, isLoading = false,
                    message = "Vault connected. Original files remain in their selected folder.") }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                _uiState.update { it.copy(isLoading = false, error = error.message ?: "Could not connect this vault.") }
            }
        }
    }


    fun updateSearchQuery(query: String) {
        searchJob?.cancel()
        _uiState.update { it.copy(searchQuery = query, searchResults = emptyList(), searchCoverage = null,
            isSearching = false, searchError = null) }
    }

    fun searchVault(query: String) {
        val normalized = query.trim()
        searchJob?.cancel()
        if (normalized.isBlank()) {
            _uiState.update { it.copy(searchQuery = query, searchResults = emptyList(), searchCoverage = null,
                isSearching = false, searchError = null) }
            return
        }
        val files = _uiState.value.files
        val scanFiles = files.take(MAX_SEARCH_NOTES)
        _uiState.update { it.copy(searchQuery = query, searchResults = emptyList(), searchCoverage = null,
            isSearching = true, searchError = null) }
        searchJob = viewModelScope.launch {
            try {
                val notes = linkedMapOf<String, com.irminsul.codex.domain.vault.VaultNote>()
                val documents = linkedMapOf<String, VaultMarkdownDocument>()
                var bytes = 0
                var skipped = 0
                var truncated = files.size > scanFiles.size
                for (file in scanFiles) {
                    val advertisedSize = file.sizeBytes
                    if (advertisedSize == null || advertisedSize < 0 || advertisedSize > MAX_SEARCH_NOTE_BYTES ||
                        bytes + advertisedSize > MAX_SEARCH_BYTES) {
                        skipped++
                        continue
                    }
                    try {
                        val note = repository.readMarkdown(file)
                        val actualBytes = note.content.toByteArray(Charsets.UTF_8).size
                        if (actualBytes > MAX_SEARCH_NOTE_BYTES || bytes + actualBytes > MAX_SEARCH_BYTES) {
                            skipped++
                            continue
                        }
                        notes[file.documentId] = note
                        documents[file.documentId] = withContext(Dispatchers.Default) {
                            VaultMarkdownParser.parse(note.content, file.displayName)
                        }
                        bytes += actualBytes
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { skipped++ }
                }
                val results = com.irminsul.codex.domain.vault.VaultSearchEngine.search(
                    normalized, files, documents, notes, MAX_SEARCH_RESULTS
                )
                _uiState.update { it.copy(searchResults = results,
                    searchCoverage = com.irminsul.codex.domain.vault.VaultSearchCoverage(notes.size, skipped, bytes, truncated),
                    isSearching = false, searchError = null) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                _uiState.update { it.copy(isSearching = false,
                    searchError = error.message ?: "Could not search this vault.") }
            }
        }
    }

    fun clearVaultSearch() = updateSearchQuery("")


    /** Builds an on-demand graph from a bounded read-only snapshot. */
    fun buildGraph() {
        val snapshot = _uiState.value
        if (snapshot.vault?.isAvailable != true || snapshot.isBuildingGraph) return
        graphJob?.cancel()
        _uiState.update { it.copy(graph = null, isBuildingGraph = true, graphError = null) }
        graphJob = viewModelScope.launch {
            try {
                val candidates = snapshot.files.take(MAX_GRAPH_NOTES)
                val documents = linkedMapOf<String, VaultMarkdownDocument>()
                var bytesRead = 0L
                var skipped = (snapshot.files.size - candidates.size).coerceAtLeast(0)
                for (file in candidates) {
                    val advertised = file.sizeBytes
                    if (advertised == null || advertised < 0 || advertised > MAX_GRAPH_NOTE_BYTES ||
                        bytesRead + advertised > MAX_GRAPH_BYTES) {
                        skipped++
                        continue
                    }
                    try {
                        val note = repository.readMarkdown(file, MAX_GRAPH_NOTE_BYTES)
                        val actual = note.content.toByteArray(Charsets.UTF_8).size.toLong()
                        if (actual > MAX_GRAPH_NOTE_BYTES || bytesRead + actual > MAX_GRAPH_BYTES) {
                            skipped++
                            continue
                        }
                        documents[file.documentId] = VaultMarkdownParser.parse(note.content, file.displayName)
                        bytesRead += actual
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { skipped++ }
                }
                val graph = withContext(Dispatchers.Default) {
                    VaultLinkResolver.buildGraph(snapshot.files, documents)
                }.let {
                    it.copy(skippedNoteCount = skipped)
                }
                _uiState.update { it.copy(graph = graph, isBuildingGraph = false, graphError = null) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                _uiState.update { it.copy(isBuildingGraph = false, graphError = error.message ?: "Could not build the vault graph.") }
            }
        }
    }

    fun openFolder(path: String) {
        _uiState.update {
            it.copy(currentFolderPath = VaultFolderTree.normalize(path), searchResults = emptyList())
        }
    }

    fun openParentFolder() {
        _uiState.update {
            it.copy(currentFolderPath = VaultFolderTree.parent(it.currentFolderPath), searchResults = emptyList())
        }
    }

    fun openNote(file: VaultFile) {
        viewModelScope.launch {
            try {
                val note = repository.readMarkdown(file)
                val document = VaultMarkdownParser.parse(note.content, note.file.displayName)
                val documents = linkedMapOf(file.documentId to document)
                var budget = note.content.toByteArray(Charsets.UTF_8).size
                var indexed = 1
                // Bound backlink discovery to 100 notes and 8 MiB of source text.
                for (candidate in _uiState.value.files) {
                    if (candidate.documentId == file.documentId || indexed >= MAX_INDEXED_NOTES) continue
                    val size = candidate.sizeBytes ?: continue
                    if (size < 0 || size > MAX_INDEXED_NOTE_BYTES || budget + size > MAX_INDEX_BYTES) continue
                    try {
                        val related = repository.readMarkdown(candidate)
                        val actualSize = related.content.toByteArray(Charsets.UTF_8).size
                        if (budget + actualSize > MAX_INDEX_BYTES) continue
                        documents[candidate.documentId] = VaultMarkdownParser.parse(related.content, related.file.displayName)
                        budget += actualSize
                        indexed++
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { /* An unavailable note does not block opening the selected note. */ }
                }
                val index = VaultLinkResolver.build(_uiState.value.files, documents, file)
                _uiState.update { it.copy(selectedNote = note, selectedDocument = document,
                    linkIndex = index, isMutating = false, error = null, message = null) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                _uiState.update { it.copy(isMutating = false, error = error.message ?: "Could not open this note.") }
            }
        }
    }

    fun closeNote() {
        _uiState.update { it.copy(selectedNote = null, selectedDocument = null, linkIndex = null, error = null, message = null) }
    }

    fun saveNote(content: String) {
        val note = _uiState.value.selectedNote ?: return
        if (_uiState.value.isSaving) return
        graphJob?.cancel()
        _uiState.update { it.copy(graph = null, isBuildingGraph = false, graphError = null, isSaving = true, error = null, message = null) }
        viewModelScope.launch {
            try {
                val updated = repository.updateMarkdown(note.file, note.revision, content)
                val listing = repository.listSnapshot()
                val files = listing.files
                val folders = listing.folders
                val attachments = listing.attachments
                _uiState.update { it.copy(attachments = attachments, folders = folders, selectedNote = updated,
                    selectedDocument = VaultMarkdownParser.parse(updated.content, updated.file.displayName),
                    linkIndex = null, files = files, isSaving = false,
                    message = "Saved " + updated.file.displayName + ".") }
                openNote(updated.file)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                _uiState.update { it.copy(isSaving = false, error = error.message ?: "Could not save this note.") }
            }
        }
    }

    fun reloadSelectedNote() { _uiState.value.selectedNote?.file?.let(::openNote) }

    fun createNote(name: String) {
        if (_uiState.value.isCreating) return
        val parentPath = _uiState.value.currentFolderPath
        graphJob?.cancel()
        _uiState.update { it.copy(graph = null, isBuildingGraph = false, graphError = null, isCreating = true, error = null, message = null) }
        viewModelScope.launch {
            try {
                val file = repository.createMarkdown(name, parentRelativePath = parentPath)
                val listing = repository.listSnapshot()
                val files = listing.files
                val folders = listing.folders
                val attachments = listing.attachments
                _uiState.update { it.copy(files = files, folders = folders, attachments = attachments, isCreating = false, selectedNote = null,
                    selectedDocument = null, linkIndex = null, message = "Created " + file.displayName + " in the selected vault.") }
                openNote(file)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                _uiState.update { it.copy(isCreating = false, error = error.message ?: "Could not create this note.") }
            }
        }
    }

    fun renameSelectedNote(newName: String) {
        val note = _uiState.value.selectedNote ?: return
        if (_uiState.value.isMutating) return
        graphJob?.cancel()
        _uiState.update { it.copy(graph = null, isBuildingGraph = false, graphError = null, isMutating = true, error = null, message = null) }
        viewModelScope.launch {
            try {
                val renamed = repository.renameMarkdown(note.file, note.revision, newName)
                val listing = repository.listSnapshot()
                val files = listing.files
                val folders = listing.folders
                _uiState.update {
                    it.copy(files = files, folders = folders,
                        message = "Renamed note to ${renamed.displayName}.")
                }
                openNote(renamed)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                _uiState.update { it.copy(isMutating = false, error = error.message ?: "Could not rename this note.") }
            }
        }
    }

    fun deleteSelectedNote() {
        val note = _uiState.value.selectedNote ?: return
        if (_uiState.value.isMutating) return
        graphJob?.cancel()
        _uiState.update { it.copy(graph = null, isBuildingGraph = false, graphError = null, isMutating = true, error = null, message = null) }
        viewModelScope.launch {
            try {
                repository.deleteMarkdown(note.file, note.revision)
                val listing = repository.listSnapshot()
                val files = listing.files
                val folders = listing.folders
                val attachments = listing.attachments
                _uiState.update {
                    it.copy(files = files, folders = folders, attachments = attachments,
                        selectedNote = null, selectedDocument = null, linkIndex = null,
                        isMutating = false, message = "Deleted ${note.file.displayName}.")
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                _uiState.update { it.copy(isMutating = false, error = error.message ?: "Could not delete this note.") }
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

    private companion object {
        const val MAX_SEARCH_NOTES = 100
        const val MAX_SEARCH_NOTE_BYTES = 256 * 1024L
        const val MAX_SEARCH_BYTES = 8 * 1024 * 1024
        const val MAX_SEARCH_RESULTS = 50
        const val MAX_INDEXED_NOTES = 100
        const val MAX_INDEXED_NOTE_BYTES = 256 * 1024L
        const val MAX_INDEX_BYTES = 8 * 1024 * 1024
        const val MAX_GRAPH_NOTES = 100
        const val MAX_GRAPH_NOTE_BYTES = 256 * 1024L
        const val MAX_GRAPH_BYTES = 8 * 1024 * 1024L
    }
}
