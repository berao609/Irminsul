package com.irminsul.codex.presentation.viewmodel

import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.irminsul.codex.domain.vault.VaultAttachment
import com.irminsul.codex.domain.document.DocumentRepository
import com.irminsul.codex.domain.document.DocumentExtractionImportService
import com.irminsul.codex.domain.assistant.AssistantSavedAnswerCitations
import com.irminsul.codex.domain.assistant.SavedAnswerCitationReference
import com.irminsul.codex.domain.vault.VaultAttachmentExtractor
import com.irminsul.codex.domain.vault.VaultExtractionBudget
import com.irminsul.codex.domain.vault.VaultExtractionResult
import com.irminsul.codex.domain.vault.VaultVisualAnalysisResult
import com.irminsul.codex.domain.vault.VaultVisualAnalysisPreparation
import com.irminsul.codex.domain.vault.VaultVisualAnalysisService
import com.irminsul.codex.domain.vault.VaultVisualAnalysisJobRecord
import com.irminsul.codex.domain.vault.VaultVisualAnalysisJobRepository
import com.irminsul.codex.domain.vault.VaultVisualAnalysisJobStatus
import com.irminsul.codex.domain.vault.DEFAULT_VAULT_VISUAL_ANALYSIS_TASK
import com.irminsul.codex.domain.vault.VaultCachedIndex
import com.irminsul.codex.domain.vault.VaultCacheUsage
import com.irminsul.codex.domain.vault.VaultListing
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
import com.irminsul.codex.domain.vault.VaultReadLimitException
import com.irminsul.codex.domain.vault.VaultNote
import com.irminsul.codex.domain.vault.VaultIndexReconciliation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.Job
import java.util.concurrent.atomic.AtomicBoolean
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

enum class VaultProviderStatus { NOT_CONNECTED, CHECKING, AVAILABLE, ACCESS_REQUIRED, UNAVAILABLE }
enum class VaultIndexFreshness { NONE, STALE, CURRENT }

private class VaultIndexReadException(message: String, cause: Throwable? = null) :
    IllegalStateException(message, cause)

data class VaultUiState(
    val vault: VaultLocation? = null,
    val providerStatus: VaultProviderStatus = VaultProviderStatus.NOT_CONNECTED,
    val indexFreshness: VaultIndexFreshness = VaultIndexFreshness.NONE,
    val selectedNoteIsOfflineCopy: Boolean = false,
    val selectedNoteHasOfflineCopy: Boolean = false,
    val cacheUsage: VaultCacheUsage = VaultCacheUsage(),
    val isManagingCache: Boolean = false,
    val files: List<VaultFile> = emptyList(),
    val folders: List<VaultFolder> = emptyList(),
    val attachments: List<VaultAttachment> = emptyList(),
    val isExtracting: Boolean = false,
    val extractionAttachmentId: String? = null,
    val extractionResult: VaultExtractionResult? = null,
    val isSavingExtractionToLibrary: Boolean = false,
    val isPreparingVisualAnalysis: Boolean = false,
    val visualAnalysisAttachmentId: String? = null,
    val visualAnalysisPreparation: VaultVisualAnalysisPreparation? = null,
    val isRunningVisualAnalysis: Boolean = false,
    val visualAnalysisResult: VaultVisualAnalysisResult? = null,
    val visualAnalysisJobs: List<VaultVisualAnalysisJobRecord> = emptyList(),
    val searchResults: List<com.irminsul.codex.domain.vault.VaultSearchResult> = emptyList(),
    val searchCoverage: com.irminsul.codex.domain.vault.VaultSearchCoverage? = null,
    val searchQuery: String = "",
    val isSearching: Boolean = false,
    val searchError: String? = null,
    val selectedNote: com.irminsul.codex.domain.vault.VaultNote? = null,
    val streamedNote: VaultStreamedNote? = null,
    val selectedDocument: VaultMarkdownDocument? = null,
    val savedAnswerCitations: List<SavedAnswerCitationReference> = emptyList(),
    val linkIndex: VaultLinkIndex? = null,
    val graph: VaultGraphIndex? = null,
    val isBuildingGraph: Boolean = false,
    val graphError: String? = null,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val isCreating: Boolean = false,
    val isCreatingFolder: Boolean = false,
    val isSaving: Boolean = false,
    val isMutating: Boolean = false,
    val currentFolderPath: String = "",
    val error: String? = null,
    val message: String? = null
)

internal data class VaultNoteOpenIdentity(
    val generation: Long,
    val vaultTreeUri: String?
)

internal fun VaultUiState.isCurrentNoteOpen(
    identity: VaultNoteOpenIdentity,
    activeGeneration: Long
): Boolean = identity.generation == activeGeneration && vault?.treeUri == identity.vaultTreeUri

internal fun VaultUiState.containsCurrentVaultFile(file: VaultFile): Boolean =
    files.any { it.documentId == file.documentId && it.relativePath == file.relativePath }

internal fun VaultUiState.reconcileSelectedNoteForVault(
    targetTreeUri: String?,
    currentFiles: List<VaultFile>? = null
): VaultUiState {
    val activeFile = selectedNote?.file ?: streamedNote?.file
    val vaultChanged = vault?.treeUri != targetTreeUri
    val activeFileMissing = currentFiles != null && activeFile != null &&
        currentFiles.none {
            it.documentId == activeFile.documentId && it.relativePath == activeFile.relativePath
        }
    return if (vaultChanged || activeFileMissing) withoutSelectedNote() else this
}

internal fun VaultUiState.interruptIncompleteStreamForRefresh(): VaultUiState =
    if (streamedNote?.isLoading == true) {
        copy(
            streamedNote = null,
            message = "Large-note loading was interrupted by vault refresh. Reopen the note to continue."
        )
    } else this

data class VaultStreamedNote(
    val file: VaultFile,
    val linePages: List<List<String>> = emptyList(),
    val isLoading: Boolean = true,
    val revision: String? = null,
    val error: String? = null,
    val isOfflineCopy: Boolean = false
)

internal fun VaultStreamedNote.statusLabel(): String =
    if (isOfflineCopy) {
        "Encrypted offline copy · read-only · may be out of date"
    } else {
        "Large note · streamed read-only preview"
    }

internal fun VaultStreamedNote.beginOfflineFallback(): VaultStreamedNote =
    copy(linePages = emptyList(), isLoading = true, error = null, isOfflineCopy = true)

internal fun VaultUiState.isShowing(
    note: VaultNote,
    vaultTreeUri: String,
    offlineCopy: Boolean
): Boolean {
    val selected = selectedNote ?: return false
    return vault?.treeUri == vaultTreeUri &&
        selected.file.documentId == note.file.documentId &&
        selected.revision == note.revision &&
        selectedNoteIsOfflineCopy == offlineCopy
}

internal fun VaultUiState.withoutSelectedNote(): VaultUiState = copy(
    selectedNote = null,
    streamedNote = null,
    selectedDocument = null,
    savedAnswerCitations = emptyList(),
    linkIndex = null,
    selectedNoteIsOfflineCopy = false,
    selectedNoteHasOfflineCopy = false,
    isMutating = false
)

/** Applies the completed cache-clear result without leaving citations for a removed offline note. */
internal fun VaultUiState.afterOfflineCopiesCleared(vaultTreeUri: String): VaultUiState {
    if (vault?.treeUri != vaultTreeUri) return this
    val updated = copy(
        cacheUsage = cacheUsage.copy(offlineContentBytes = 0, offlineContentItems = 0),
        streamedNote = streamedNote?.takeUnless { it.isOfflineCopy },
        selectedNoteHasOfflineCopy = false,
        isManagingCache = false,
        message = "Encrypted offline copies removed. Original vault files were not changed."
    )
    return if (selectedNoteIsOfflineCopy) updated.withoutSelectedNote() else updated
}

class VaultViewModel(
    private val repository: VaultRepository,
    private val attachmentExtractor: VaultAttachmentExtractor? = null,
    private val visualAnalysisCoordinator: VaultVisualAnalysisService? = null,
    private val visualAnalysisJobRepository: VaultVisualAnalysisJobRepository? = null,
    private val documentRepository: DocumentRepository? = null
) : ViewModel() {
    private val _uiState = MutableStateFlow(VaultUiState())
    val uiState: StateFlow<VaultUiState> = _uiState.asStateFlow()
    private var searchJob: Job? = null
    private var graphJob: Job? = null
    private var openNoteJob: Job? = null
    @Volatile private var openNoteGeneration: Long = 0
    private var cacheOperationGeneration: Long = 0
    @Volatile private var offlineCacheGeneration: Long = 0
    private var noteIndexJob: Job? = null
    private var extractionJob: Job? = null
    private var extractionGeneration: Long = 0
    private var visualAnalysisJob: Job? = null
    private var visualAnalysisGeneration: Long = 0
    private var pendingVisualAttachment: VaultAttachment? = null
    private val resumingVisualJobIds = mutableSetOf<String>()
    private val activeVisualJobIds = mutableSetOf<String>()
    init {
        refresh()
        visualAnalysisJobRepository?.let { jobRepository ->
            viewModelScope.launch {
                jobRepository.observeJobs().collect { jobs ->
                    _uiState.update { it.copy(visualAnalysisJobs = jobs) }
                    val recoverableJobs = jobs.filter {
                        it.status in setOf(
                            VaultVisualAnalysisJobStatus.PENDING,
                            VaultVisualAnalysisJobStatus.RUNNING,
                            VaultVisualAnalysisJobStatus.CANCEL_REQUESTED
                        )
                    }.take(3)
                    val recentCompletedJobs = jobs.filter {
                        it.status == VaultVisualAnalysisJobStatus.SUCCEEDED
                    }.take(1)
                    (recoverableJobs + recentCompletedJobs)
                        .filterNot { it.jobId in activeVisualJobIds }
                        .forEach(::checkVisualAnalysisJob)
                }
            }
        }
    }

    fun refresh() = refreshInternal(forceRebuild = false)

    /** Explicit refresh also rebuilds the graph when a provider failed to report an external edit. */
    fun rebuildIndex() = refreshInternal(forceRebuild = true)

    fun canExtract(attachment: VaultAttachment): Boolean =
        attachmentExtractor?.supports(attachment) == true

    /** Extracts one provider-backed attachment locally; eligible PDF/DOCX results can be promoted to encrypted Library storage. */
    fun extractAttachment(attachment: VaultAttachment) {
        val extractor = attachmentExtractor ?: return
        val current = _uiState.value
        if (current.providerStatus != VaultProviderStatus.AVAILABLE || current.isExtracting ||
            current.isPreparingVisualAnalysis || current.isRunningVisualAnalysis
        ) return
        if (attachment.sizeBytes != null && attachment.sizeBytes > MAX_ATTACHMENT_EXTRACTION_BYTES) {
            _uiState.update { it.copy(error = "This attachment exceeds the 32 MiB local extraction budget.") }
            return
        }
        if (current.attachments.none {
                it.documentId == attachment.documentId &&
                    it.contentUri == attachment.contentUri &&
                    it.relativePath == attachment.relativePath
            }) {
            _uiState.update { it.copy(error = "The attachment is no longer in the current vault listing. Refresh before extracting it.") }
            return
        }
        if (!extractor.supports(attachment)) return
        val generation = ++extractionGeneration
        extractionJob?.cancel()
        _uiState.update {
            it.copy(
                isExtracting = true,
                extractionAttachmentId = attachment.documentId,
                extractionResult = null,
                error = null,
                message = null
            )
        }
        extractionJob = viewModelScope.launch {
            try {
                val result = extractor.extract(
                    attachment,
                    VaultExtractionBudget(
                        maxInputBytes = MAX_ATTACHMENT_EXTRACTION_BYTES,
                        maxOutputCharacters = 250_000,
                        maxElapsedMillis = 20_000,
                        maxNestingDepth = 64,
                        maxRecords = 10_000,
                        maxPages = 20,
                        maxImagePixels = 12_000_000
                    )
                )
                if (generation != extractionGeneration) return@launch
                val stillCurrent = _uiState.value.attachments.any {
                    it.documentId == attachment.documentId &&
                        it.contentUri == attachment.contentUri &&
                        it.relativePath == attachment.relativePath
                }
                if (!stillCurrent) {
                    _uiState.update {
                        it.copy(isExtracting = false, extractionAttachmentId = null,
                            extractionResult = null,
                            message = "The vault listing changed during extraction. The result was discarded.")
                    }
                } else {
                    _uiState.update {
                        it.copy(isExtracting = false, extractionAttachmentId = null,
                            extractionResult = result)
                    }
                }
            } catch (cancelled: CancellationException) {
                if (generation == extractionGeneration) {
                    _uiState.update { it.copy(isExtracting = false, extractionAttachmentId = null) }
                }
                throw cancelled
            } catch (error: Exception) {
                if (generation == extractionGeneration) {
                    _uiState.update {
                        it.copy(isExtracting = false, extractionAttachmentId = null,
                            error = error.message ?: "Local attachment extraction failed.")
                    }
                }
            }
        }
    }


    fun canAnalyzeVisually(attachment: VaultAttachment): Boolean =
        visualAnalysisCoordinator?.supports(attachment) == true

    /** Stages and hashes the selected pages locally. It does not create consent or contact a provider. */
    fun prepareVisualAnalysis(attachment: VaultAttachment, pageSelection: String = "1") {
        val coordinator = visualAnalysisCoordinator ?: return
        val selectedPages = try {
            val parsed = pageSelection.split(',').flatMap { token ->
                val part = token.trim().split('-')
                require(part.none(String::isBlank) && part.size in 1..2) {
                    "Use page numbers or short ranges such as 1-3,5."
                }
                if (part.size == 1) listOf(part[0].toInt()) else {
                    val first = part[0].toInt()
                    val last = part[1].toInt()
                    require(last >= first && last - first <= 2) {
                        "Each page range may contain at most three pages."
                    }
                    (first..last).toList()
                }
            }
            require(parsed.isNotEmpty() && parsed.size <= 3 && parsed.all { it > 0 } &&
                parsed == parsed.distinct().sorted()) {
                "Select one to three unique PDF pages in ascending order."
            }
            parsed
        } catch (error: Exception) {
            _uiState.update { it.copy(error = error.message ?: "Invalid page selection.") }
            return
        }
        val current = _uiState.value
        if (current.providerStatus != VaultProviderStatus.AVAILABLE || current.isExtracting ||
            current.isPreparingVisualAnalysis || current.isRunningVisualAnalysis
        ) return
        if (current.attachments.none {
                it.documentId == attachment.documentId &&
                    it.contentUri == attachment.contentUri &&
                    it.relativePath == attachment.relativePath
            }) {
            _uiState.update { it.copy(error = "The attachment is no longer in the current vault listing. Refresh before analyzing it.") }
            return
        }
        val generation = ++visualAnalysisGeneration
        visualAnalysisJob?.cancel()
        pendingVisualAttachment = attachment
        _uiState.update {
            it.copy(
                isPreparingVisualAnalysis = true,
                visualAnalysisAttachmentId = attachment.documentId,
                visualAnalysisPreparation = null,
                visualAnalysisResult = null,
                error = null,
                message = null
            )
        }
        visualAnalysisJob = viewModelScope.launch {
            try {
                val preparation = coordinator.prepare(attachment, selectedPages)
                if (generation != visualAnalysisGeneration) return@launch
                val stillCurrent = _uiState.value.attachments.any {
                    it.documentId == attachment.documentId &&
                        it.contentUri == attachment.contentUri &&
                        it.relativePath == attachment.relativePath
                }
                if (!stillCurrent) {
                    pendingVisualAttachment = null
                    _uiState.update {
                        it.copy(
                            isPreparingVisualAnalysis = false,
                            visualAnalysisAttachmentId = null,
                            visualAnalysisPreparation = null,
                            message = "The vault listing changed during preparation. Review the source and try again."
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            isPreparingVisualAnalysis = false,
                            visualAnalysisPreparation = preparation
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                if (generation == visualAnalysisGeneration) {
                    _uiState.update { it.copy(isPreparingVisualAnalysis = false, visualAnalysisAttachmentId = null) }
                }
                throw cancelled
            } catch (error: Exception) {
                if (generation == visualAnalysisGeneration) {
                    pendingVisualAttachment = null
                    _uiState.update {
                        it.copy(
                            isPreparingVisualAnalysis = false,
                            visualAnalysisAttachmentId = null,
                            visualAnalysisPreparation = null,
                            error = error.message ?: "Could not prepare visual analysis."
                        )
                    }
                }
            }
        }
    }

    /** Called only from the user's explicit confirmation action in the disclosure dialog. */
    fun confirmVisualAnalysis() {
        val coordinator = visualAnalysisCoordinator ?: return
        val preparation = _uiState.value.visualAnalysisPreparation ?: return
        val attachment = pendingVisualAttachment ?: return
        if (_uiState.value.isRunningVisualAnalysis) return
        val stillCurrentBeforeDispatch = _uiState.value.attachments.any {
            it.documentId == attachment.documentId &&
                it.contentUri == attachment.contentUri &&
                it.relativePath == attachment.relativePath
        }
        if (!stillCurrentBeforeDispatch) {
            cancelVisualAnalysis()
            _uiState.update { it.copy(error = "The selected attachment changed after confirmation. Review it and prepare again.") }
            return
        }
        val generation = ++visualAnalysisGeneration
        _uiState.update { it.copy(isRunningVisualAnalysis = true, error = null, message = null) }
        visualAnalysisJob = viewModelScope.launch {
            var acceptedJobId: String? = null
            var analysisCompleted = false
            try {
                val result = coordinator.analyze(
                    attachment = attachment,
                    preparation = preparation,
                    task = DEFAULT_VAULT_VISUAL_ANALYSIS_TASK,
                    onJobUpdate = { job ->
                        acceptedJobId = job.jobId
                        activeVisualJobIds.add(job.jobId)
                        visualAnalysisJobRepository?.upsert(job)
                    }
                )
                analysisCompleted = true
                if (generation != visualAnalysisGeneration) return@launch
                val stillCurrent = _uiState.value.attachments.any {
                    it.documentId == attachment.documentId &&
                        it.contentUri == attachment.contentUri &&
                        it.relativePath == attachment.relativePath
                }
                pendingVisualAttachment = null
                if (!stillCurrent) {
                    _uiState.update {
                        it.copy(
                            isRunningVisualAnalysis = false,
                            visualAnalysisAttachmentId = null,
                            visualAnalysisPreparation = null,
                            visualAnalysisResult = null,
                            message = "The source listing changed during analysis. The result was discarded."
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            isRunningVisualAnalysis = false,
                            visualAnalysisAttachmentId = null,
                            visualAnalysisPreparation = null,
                            visualAnalysisResult = result
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                if (generation == visualAnalysisGeneration) {
                    _uiState.update { it.copy(isRunningVisualAnalysis = false) }
                }
                throw cancelled
            } catch (error: Exception) {
                if (generation == visualAnalysisGeneration) {
                    pendingVisualAttachment = null
                    _uiState.update {
                        it.copy(
                            isRunningVisualAnalysis = false,
                            visualAnalysisAttachmentId = null,
                            visualAnalysisPreparation = null,
                            error = error.message ?: "Visual analysis failed."
                        )
                    }
                }
            } finally {
                acceptedJobId?.let { jobId ->
                    activeVisualJobIds.remove(jobId)
                    if (!analysisCompleted) {
                        viewModelScope.launch {
                            visualAnalysisJobRepository?.get(jobId)?.let(::checkVisualAnalysisJob)
                        }
                    }
                }
            }
        }
    }

    /**
     * Polls an already accepted backend job. This never resubmits page data or consumes consent.
     * The job ID and provenance come from the local Room journal.
     */
    fun checkVisualAnalysisJob(job: VaultVisualAnalysisJobRecord) {
        val coordinator = visualAnalysisCoordinator ?: return
        if (job.status !in setOf(
                VaultVisualAnalysisJobStatus.PENDING,
                VaultVisualAnalysisJobStatus.RUNNING,
                VaultVisualAnalysisJobStatus.CANCEL_REQUESTED,
                VaultVisualAnalysisJobStatus.SUCCEEDED
            )) return
        if (job.jobId in activeVisualJobIds) return
        if (!resumingVisualJobIds.add(job.jobId)) return
        viewModelScope.launch {
            try {
                val result = coordinator.resume(job) { update ->
                    visualAnalysisJobRepository?.upsert(update)
                }
                _uiState.update { state ->
                    state.copy(
                        visualAnalysisResult = result,
                        message = "Recovered visual-analysis result for ${job.sourceDisplayName}. Verify important details against the original source."
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _uiState.update { state ->
                    state.copy(error = error.message ?: "Could not check the saved visual-analysis job.")
                }
            } finally {
                resumingVisualJobIds.remove(job.jobId)
            }
        }
    }

    fun cancelVisualAnalysis() {
        visualAnalysisGeneration++
        visualAnalysisJob?.cancel()
        visualAnalysisJob = null
        pendingVisualAttachment = null
        _uiState.update {
            it.copy(
                isPreparingVisualAnalysis = false,
                isRunningVisualAnalysis = false,
                visualAnalysisAttachmentId = null,
                visualAnalysisPreparation = null
            )
        }
    }

    fun clearVisualAnalysisResult() {
        cancelVisualAnalysis()
        _uiState.update { it.copy(visualAnalysisResult = null) }
    }

    fun cancelExtraction() {
        extractionGeneration++
        extractionJob?.cancel()
        extractionJob = null
        _uiState.update { it.copy(isExtracting = false, extractionAttachmentId = null) }
    }

    /** Saves a successful local PDF/DOCX/image OCR extraction as an encrypted Library source. */
    fun saveExtractionToLibrary() {
        val result = _uiState.value.extractionResult ?: return
        val documents = documentRepository ?: run {
            _uiState.update { it.copy(error = "Library document storage is unavailable.") }
            return
        }
        if (_uiState.value.isSavingExtractionToLibrary) return
        if (result.state !in setOf(
                com.irminsul.codex.domain.vault.VaultExtractionState.COMPLETE,
                com.irminsul.codex.domain.vault.VaultExtractionState.PARTIAL
            )) return
        _uiState.update { it.copy(isSavingExtractionToLibrary = true, error = null, message = null) }
        viewModelScope.launch {
            try {
                val saved = DocumentExtractionImportService(documents).save(result)
                _uiState.update {
                    it.copy(isSavingExtractionToLibrary = false, message = "Saved " + saved.title + " to encrypted Library documents. Assistant can now retrieve its extracted passages.")
                }
            } catch (cancelled: CancellationException) {
                _uiState.update { it.copy(isSavingExtractionToLibrary = false) }
                throw cancelled
            } catch (error: Exception) {
                _uiState.update { it.copy(isSavingExtractionToLibrary = false, error = error.message?.take(180) ?: "Could not save extraction to Library.") }
            }
        }
    }
    fun clearExtraction() {
        cancelExtraction()
        _uiState.update { it.copy(extractionResult = null) }
    }

    private fun beginCacheOperation(treeUri: String): Long {
        val generation = ++cacheOperationGeneration
        _uiState.update { current ->
            if (current.vault?.treeUri == treeUri) {
                current.copy(isManagingCache = true, error = null, message = null)
            } else current
        }
        return generation
    }

    private fun updateCacheOperation(
        generation: Long,
        treeUri: String,
        transform: (VaultUiState) -> VaultUiState
    ): Boolean {
        var applied = false
        _uiState.update { current ->
            val isCurrent = generation == cacheOperationGeneration && current.vault?.treeUri == treeUri
            applied = isCurrent
            if (isCurrent) transform(current) else current
        }
        return applied
    }

    fun loadCacheUsage() {
        val vault = _uiState.value.vault ?: return
        viewModelScope.launch {
            try {
                val usage = repository.cacheUsage(vault.treeUri)
                _uiState.update { current ->
                    if (current.vault?.treeUri == vault.treeUri) current.copy(cacheUsage = usage) else current
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { current ->
                    if (current.vault?.treeUri == vault.treeUri)
                        current.copy(message = "Cache usage is temporarily unavailable.") else current
                }
            }
        }
    }

    fun setDerivedCacheBudget(megabytes: Int) {
        val vault = _uiState.value.vault ?: return
        if (_uiState.value.isManagingCache) return
        val bytes = megabytes.coerceIn(1, 64).toLong() * 1024 * 1024
        val generation = beginCacheOperation(vault.treeUri)
        viewModelScope.launch {
            try {
                repository.setDerivedCacheBudgetBytes(vault.treeUri, bytes)
                val usage = repository.cacheUsage(vault.treeUri)
                updateCacheOperation(generation, vault.treeUri) {
                    it.copy(cacheUsage = usage, isManagingCache = false,
                        message = "Derived metadata budget updated. An oversized snapshot was discarded and can be rebuilt.")
                }
            } catch (cancelled: CancellationException) {
                updateCacheOperation(generation, vault.treeUri) { it.copy(isManagingCache = false) }
                throw cancelled
            } catch (error: Exception) {
                updateCacheOperation(generation, vault.treeUri) {
                    it.copy(isManagingCache = false, error = error.message ?: "Derived metadata budget could not be changed.")
                }
            }
        }
    }

    fun setOfflineCacheBudget(megabytes: Int) {
        val vault = _uiState.value.vault ?: return
        if (_uiState.value.isManagingCache) return
        val bytes = megabytes.coerceIn(1, 64).toLong() * 1024 * 1024
        val generation = beginCacheOperation(vault.treeUri)
        viewModelScope.launch {
            try {
                repository.setOfflineCacheBudgetBytes(vault.treeUri, bytes)
                val usage = repository.cacheUsage(vault.treeUri)
                updateCacheOperation(generation, vault.treeUri) {
                    it.copy(cacheUsage = usage, isManagingCache = false,
                        message = "Offline cache budget updated. Oldest saved copies were evicted only if required.")
                }
            } catch (cancelled: CancellationException) {
                updateCacheOperation(generation, vault.treeUri) { it.copy(isManagingCache = false) }
                throw cancelled
            } catch (error: Exception) {
                updateCacheOperation(generation, vault.treeUri) {
                    it.copy(isManagingCache = false, error = error.message ?: "Offline cache budget could not be changed.")
                }
            }
        }
    }

    fun clearDerivedCache() {
        val vault = _uiState.value.vault ?: return
        if (_uiState.value.isManagingCache) return
        val generation = beginCacheOperation(vault.treeUri)
        viewModelScope.launch {
            try {
                repository.clearDerivedCaches(vault.treeUri)
                val applied = updateCacheOperation(generation, vault.treeUri) {
                    it.copy(cacheUsage = it.cacheUsage.copy(derivedMetadataBytes = 0),
                        graph = null, linkIndex = null, indexFreshness = VaultIndexFreshness.NONE,
                        isManagingCache = false, message = "Derived vault metadata cleared. Original files and offline copies were not changed.")
                }
                if (applied) rebuildIndex()
            } catch (cancelled: CancellationException) {
                updateCacheOperation(generation, vault.treeUri) { it.copy(isManagingCache = false) }
                throw cancelled
            } catch (error: Exception) {
                updateCacheOperation(generation, vault.treeUri) {
                    it.copy(isManagingCache = false, error = error.message ?: "Derived cache could not be cleared.")
                }
            }
        }
    }

    fun clearOfflineCopies() {
        val vault = _uiState.value.vault ?: return
        if (_uiState.value.isManagingCache) return
        val generation = beginCacheOperation(vault.treeUri)
        viewModelScope.launch {
            try {
                repository.clearOfflineCopies(vault.treeUri)
                if (generation == cacheOperationGeneration &&
                    _uiState.value.vault?.treeUri == vault.treeUri
                ) {
                    offlineCacheGeneration++
                }
                updateCacheOperation(generation, vault.treeUri) {
                    it.afterOfflineCopiesCleared(vault.treeUri)
                }
            } catch (cancelled: CancellationException) {
                updateCacheOperation(generation, vault.treeUri) { it.copy(isManagingCache = false) }
                throw cancelled
            } catch (error: Exception) {
                updateCacheOperation(generation, vault.treeUri) {
                    it.copy(isManagingCache = false, error = error.message ?: "Offline copies could not be cleared.")
                }
            }
        }
    }

    private fun refreshInternal(forceRebuild: Boolean) {
        if (_uiState.value.isLoading || _uiState.value.isRefreshing) return
        searchJob?.cancel()
        graphJob?.cancel()
        openNoteGeneration++
        openNoteJob?.cancel()
        noteIndexJob?.cancel()
        extractionGeneration++
        extractionJob?.cancel()
        _uiState.update { current ->
            current.interruptIncompleteStreamForRefresh().copy(
                isLoading = current.graph == null && current.files.isEmpty(),
                isRefreshing = true,
                isExtracting = false,
                extractionAttachmentId = null,
                extractionResult = null,
                providerStatus = VaultProviderStatus.CHECKING,
                error = null,
                graphError = null
            )
        }
        viewModelScope.launch {
            try {
                val vaultStarted = SystemClock.elapsedRealtime()
                val vault = repository.currentVault()
                logPerformance("current-vault", vaultStarted)
                val cached = if (vault != null) {
                    val cacheStarted = SystemClock.elapsedRealtime()
                    try {
                        repository.readCachedIndex(vault.treeUri)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }.also { logPerformance("cache-restore", cacheStarted) }
                } else null
                val hasPriorSnapshot = cached != null || _uiState.value.graph != null || _uiState.value.files.isNotEmpty()

                if (cached != null) {
                    _uiState.update { current ->
                        current.reconcileSelectedNoteForVault(vault?.treeUri).copy(
                            vault = vault,
                            files = cached.listing.files,
                            folders = cached.listing.folders,
                            attachments = cached.listing.attachments,
                            graph = cached.graph,
                            indexFreshness = VaultIndexFreshness.STALE,
                            providerStatus = if (vault?.isAvailable == true) VaultProviderStatus.CHECKING
                                else VaultProviderStatus.ACCESS_REQUIRED,
                            isLoading = false,
                            isBuildingGraph = false,
                            isRefreshing = true
                        )
                    }
                } else {
                    _uiState.update { current ->
                        current.reconcileSelectedNoteForVault(vault?.treeUri).copy(
                            vault = vault,
                            indexFreshness = if (hasPriorSnapshot) VaultIndexFreshness.STALE else VaultIndexFreshness.NONE,
                            providerStatus = if (vault == null) VaultProviderStatus.NOT_CONNECTED
                                else if (vault.isAvailable) VaultProviderStatus.CHECKING
                                else VaultProviderStatus.ACCESS_REQUIRED
                        )
                    }
                }

                if (vault == null) {
                    _uiState.update {
                        it.copy(isLoading = false, isRefreshing = false,
                            providerStatus = VaultProviderStatus.NOT_CONNECTED,
                            indexFreshness = if (hasPriorSnapshot) VaultIndexFreshness.STALE else VaultIndexFreshness.NONE)
                    }
                    return@launch
                }
                if (!vault.isAvailable) {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            providerStatus = VaultProviderStatus.ACCESS_REQUIRED,
                            indexFreshness = if (hasPriorSnapshot) VaultIndexFreshness.STALE else VaultIndexFreshness.NONE,
                            error = "Folder permission is unavailable. Reconnect the folder to verify or edit its contents."
                        )
                    }
                    return@launch
                }

                val listingStarted = SystemClock.elapsedRealtime()
                val liveListing = try {
                    repository.listSnapshot().also {
                        logPerformance(
                            "provider-scan files=${it.files.size} folders=${it.folders.size} attachments=${it.attachments.size}",
                            listingStarted
                        )
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (providerError: Exception) {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            providerStatus = VaultProviderStatus.UNAVAILABLE,
                            indexFreshness = if (hasPriorSnapshot) VaultIndexFreshness.STALE else VaultIndexFreshness.NONE,
                            error = if (hasPriorSnapshot)
                                "Storage provider unavailable. Showing the last cached listing; it may be out of date. Note content is available only when an encrypted offline copy exists."
                            else providerError.message ?: "Storage provider unavailable. Reconnect or try again."
                        )
                    }
                    return@launch
                }

                _uiState.update { current ->
                    current.reconcileSelectedNoteForVault(vault.treeUri, liveListing.files).copy(
                        vault = vault,
                        files = liveListing.files,
                        folders = liveListing.folders,
                        attachments = liveListing.attachments,
                        isLoading = false,
                        isRefreshing = false,
                        providerStatus = VaultProviderStatus.AVAILABLE,
                        isBuildingGraph = true,
                        indexFreshness = if (cached != null) VaultIndexFreshness.STALE else VaultIndexFreshness.NONE,
                        graph = cached?.graph ?: current.graph,
                        error = null
                    )
                }

                try {
                    // SAF metadata is not a reliable content revision. Read exact bytes and
                    // compare SHA-256 before reusing a cached graph.
                    val snapshot = readGraphSourceSnapshot(liveListing.files)
                    val verifiedListing = repository.listSnapshot()
                    if (verifiedListing != liveListing) {
                        throw VaultIndexReadException(
                            "The vault changed while Irminsul was indexing it. The previous graph was kept; refresh again."
                        )
                    }
                    val reuseGraph = !forceRebuild && cached != null &&
                        cached.vaultTreeUri == vault.treeUri &&
                        VaultIndexReconciliation.isCurrent(cached, liveListing, snapshot.contentRevisions)
                    val graph = if (reuseGraph) cached!!.graph else buildGraphFor(liveListing.files, snapshot)
                    _uiState.update {
                        it.copy(graph = graph, isBuildingGraph = false,
                            indexFreshness = VaultIndexFreshness.CURRENT, graphError = null)
                    }
                    val cacheWriteStarted = SystemClock.elapsedRealtime()
                    try {
                        repository.writeCachedIndex(
                            VaultCachedIndex(
                                vault.treeUri, liveListing, graph, System.currentTimeMillis(),
                                snapshot.contentRevisions
                            )
                        )
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Keep the previous durable cache. A cache write failure never invalidates
                        // the live graph and the next refresh will verify source bytes again.
                    }
                    loadCacheUsage()
                    logPerformance("cache-write", cacheWriteStarted)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (graphError: Exception) {
                    _uiState.update {
                        it.copy(
                            isBuildingGraph = false,
                            indexFreshness = if (hasPriorSnapshot) VaultIndexFreshness.STALE else VaultIndexFreshness.NONE,
                            graphError = graphError.message ?: "Could not refresh the vault graph."
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        providerStatus = VaultProviderStatus.UNAVAILABLE,
                        indexFreshness = if (it.graph != null || it.files.isNotEmpty()) VaultIndexFreshness.STALE else it.indexFreshness,
                        error = error.message ?: "Could not read the selected vault."
                    )
                }
            }
        }
    }

    private data class GraphSourceSnapshot(
        val notes: Map<String, VaultNote>,
        val contentRevisions: Map<String, String>,
        val skippedNoteCount: Int
    )

    private suspend fun readGraphNoteFromStream(file: VaultFile): VaultNote {
        val output = ByteArrayOutputStream()
        val result = repository.streamMarkdown(file, MAX_GRAPH_NOTE_BYTES) { chunk ->
            output.write(chunk)
        }
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val content = decoder.decode(ByteBuffer.wrap(output.toByteArray())).toString()
        return VaultNote(file, content, result.revision)
    }

    private suspend fun readGraphRevisionFromStream(file: VaultFile): String {
        var byteCount = 0L
        val result = repository.streamMarkdown(file, MAX_GRAPH_NOTE_BYTES) { chunk ->
            byteCount += chunk.size
        }
        if (byteCount != result.byteCount) {
            throw VaultIndexReadException("The provider returned an inconsistent streamed byte count.")
        }
        return result.revision
    }

    private suspend fun readGraphSourceSnapshot(files: List<VaultFile>): GraphSourceSnapshot {
        val started = SystemClock.elapsedRealtime()
        val candidates = files.take(MAX_GRAPH_NOTES)
        var estimatedBytes = 0L
        var skipped = (files.size - candidates.size).coerceAtLeast(0)
        val eligible = candidates.filter { file ->
            val size = file.sizeBytes
            if (size == null || size < 0 || size > MAX_GRAPH_NOTE_BYTES ||
                estimatedBytes + size > MAX_GRAPH_BYTES
            ) {
                skipped++
                false
            } else {
                estimatedBytes += size
                true
            }
        }
        val readLimit = Semaphore(4)
        val notes = coroutineScope {
            eligible.map { file ->
                async(Dispatchers.IO) {
                    readLimit.withPermit {
                        val note = try {
                            readGraphNoteFromStream(file)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            throw VaultIndexReadException(
                                "Could not verify '${file.relativePath}'. The previous graph was kept; retry after the provider is available.",
                                error
                            )
                        }
                        if (note.revision.isBlank()) {
                            throw VaultIndexReadException(
                                "The provider returned no content revision for '${file.relativePath}'."
                            )
                        }
                        file.documentId to note
                    }
                }
            }.awaitAll()
        }.toMap()

        // Re-read each eligible document after the scan. SAF has no transaction spanning
        // a folder, so this detects edits made while the snapshot was being collected.
        val verified = coroutineScope {
            eligible.map { file ->
                async(Dispatchers.IO) {
                    readLimit.withPermit {
                        val currentRevision = try {
                            readGraphRevisionFromStream(file)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            throw VaultIndexReadException(
                                "Could not verify that '${file.relativePath}' stayed unchanged during indexing.",
                                error
                            )
                        }
                        if (notes[file.documentId]?.revision != currentRevision) {
                            throw VaultIndexReadException(
                                "'${file.relativePath}' changed while Irminsul was indexing it. Refresh again."
                            )
                        }
                    }
                }
            }.awaitAll()
        }
        logPerformance("graph-note-reads count=${notes.size} verified=${verified.size}", started)
        return GraphSourceSnapshot(
            notes = notes,
            contentRevisions = notes.mapValues { it.value.revision },
            skippedNoteCount = skipped
        )
    }

    private suspend fun buildGraphFor(
        files: List<VaultFile>,
        snapshot: GraphSourceSnapshot
    ): VaultGraphIndex {
        val started = SystemClock.elapsedRealtime()
        val graph = withContext(Dispatchers.Default) {
            val documents = linkedMapOf<String, VaultMarkdownDocument>()
            var actualBytes = 0L
            var skipped = snapshot.skippedNoteCount
            snapshot.notes.forEach { (documentId, note) ->
                val size = note.content.toByteArray(Charsets.UTF_8).size.toLong()
                if (size <= MAX_GRAPH_NOTE_BYTES && actualBytes + size <= MAX_GRAPH_BYTES) {
                    documents[documentId] = VaultMarkdownParser.parse(note.content, note.file.displayName)
                    actualBytes += size
                } else {
                    skipped++
                }
            }
            VaultLinkResolver.buildGraph(files, documents).let {
                it.copy(skippedNoteCount = skipped)
            }
        }
        logPerformance("graph-parse-resolve nodes=${graph.nodes.size} links=${graph.edges.size}", started)
        return graph
    }

    private fun logPerformance(stage: String, startedAt: Long) {
        if (Log.isLoggable(STARTUP_LOG_TAG, Log.VERBOSE)) {
            Log.v(STARTUP_LOG_TAG, "$stage took ${SystemClock.elapsedRealtime() - startedAt}ms")
        }
    }

    fun selectVault(treeUri: String) {
        openNoteGeneration++
        cacheOperationGeneration++
        searchJob?.cancel()
        graphJob?.cancel()
        openNoteJob?.cancel()
        noteIndexJob?.cancel()
        _uiState.update {
            it.copy(
                isLoading = true,
                isRefreshing = false,
                isManagingCache = false,
                cacheUsage = VaultCacheUsage(),
                error = null,
                message = null,
                providerStatus = VaultProviderStatus.CHECKING,
                indexFreshness = VaultIndexFreshness.NONE,
                selectedNoteIsOfflineCopy = false,
                selectedNoteHasOfflineCopy = false,
                graph = null,
                isBuildingGraph = false,
                graphError = null,
                searchQuery = "",
                searchResults = emptyList(),
                searchCoverage = null,
                isSearching = false,
                searchError = null,
                selectedNote = null,
                selectedDocument = null,
                linkIndex = null,
                currentFolderPath = "",
                files = emptyList(),
                folders = emptyList(),
                attachments = emptyList()
            ).withoutSelectedNote()
        }
        viewModelScope.launch {
            try {
                repository.selectVault(treeUri)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        message = "Vault connected. Original files remain in their selected folder."
                    )
                }
                refresh()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _uiState.update {
                    it.copy(isLoading = false, isRefreshing = false,
                        providerStatus = VaultProviderStatus.UNAVAILABLE,
                        indexFreshness = if (it.graph != null || it.files.isNotEmpty()) VaultIndexFreshness.STALE else VaultIndexFreshness.NONE,
                        error = error.message ?: "Could not connect this vault.")
                }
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
        if (_uiState.value.providerStatus != VaultProviderStatus.AVAILABLE) {
            _uiState.update { it.copy(searchQuery = query, searchResults = emptyList(), searchCoverage = null,
                isSearching = false, searchError = "Search requires a live vault connection. Cached listings do not contain note text.") }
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
                val results = withContext(Dispatchers.Default) {
                    com.irminsul.codex.domain.vault.VaultSearchEngine.search(
                        normalized, files, documents, notes, MAX_SEARCH_RESULTS
                    )
                }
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
    /** Builds the bounded graph on demand and persists the derived result for next launch. */
    fun buildGraph() {
        val snapshot = _uiState.value
        val vault = snapshot.vault
        if (vault?.isAvailable != true || snapshot.providerStatus != VaultProviderStatus.AVAILABLE || snapshot.isBuildingGraph) return
        graphJob?.cancel()
        _uiState.update { it.copy(isBuildingGraph = true, graphError = null) }
        graphJob = viewModelScope.launch {
            try {
                val listing = VaultListing(snapshot.files, snapshot.folders, snapshot.attachments)
                val sourceSnapshot = readGraphSourceSnapshot(snapshot.files)
                if (repository.listSnapshot() != listing) {
                    throw VaultIndexReadException("The vault changed while the graph was being built. Refresh and retry.")
                }
                val graph = buildGraphFor(snapshot.files, sourceSnapshot)
                _uiState.update { it.copy(graph = graph, isBuildingGraph = false, graphError = null) }
                runCatching {
                    repository.writeCachedIndex(
                        VaultCachedIndex(
                            vault.treeUri,
                            listing,
                            graph,
                            System.currentTimeMillis(),
                            sourceSnapshot.contentRevisions
                        )
                    )
                }
                loadCacheUsage()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _uiState.update {
                    it.copy(isBuildingGraph = false, graphError = error.message ?: "Could not build the vault graph.")
                }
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
        if (!_uiState.value.containsCurrentVaultFile(file)) {
            _uiState.update {
                it.withoutSelectedNote().copy(
                    error = "This note is no longer in the current vault listing. Refresh the vault before opening it."
                )
            }
            return
        }
        if ((file.sizeBytes ?: 0L) > MAX_IN_MEMORY_NOTE_BYTES_FOR_READER) {
            openStreamedNote(file)
            return
        }
        val identity = VaultNoteOpenIdentity(++openNoteGeneration, _uiState.value.vault?.treeUri)
        val offlineGeneration = offlineCacheGeneration
        openNoteJob?.cancel()
        noteIndexJob?.cancel()
        _uiState.update { it.withoutSelectedNote().copy(error = null, message = null) }
        openNoteJob = viewModelScope.launch {
            try {
                val treeUri = identity.vaultTreeUri
                val note = try {
                    repository.readMarkdown(file)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (providerError: Exception) {
                    if (!_uiState.value.isCurrentNoteOpen(identity, openNoteGeneration)) return@launch
                    if (providerError is VaultReadLimitException) {
                        openStreamedNote(file)
                        return@launch
                    }
                    if (offlineGeneration != offlineCacheGeneration) throw providerError
                    val offline = treeUri?.let { repository.readOfflineMarkdown(it, file) }
                    if (offline != null) {
                        if (!_uiState.value.isCurrentNoteOpen(identity, openNoteGeneration) ||
                            offlineGeneration != offlineCacheGeneration) return@launch
                        val document = withContext(Dispatchers.Default) {
                            VaultMarkdownParser.parse(offline.content, offline.file.displayName)
                        }
                        val savedAnswerCitations = AssistantSavedAnswerCitations.resolveSavedNote(
                            offline.content, documentRepository
                        )
                        if (!_uiState.value.isCurrentNoteOpen(identity, openNoteGeneration) ||
                            offlineGeneration != offlineCacheGeneration) return@launch
                        _uiState.update {
                            it.copy(
                                selectedNote = offline,
                                selectedDocument = document,
                                savedAnswerCitations = savedAnswerCitations,
                                linkIndex = null,
                                selectedNoteIsOfflineCopy = true,
                                selectedNoteHasOfflineCopy = true,
                                isMutating = false,
                                error = null,
                                message = "Opened an encrypted offline copy. It may be out of date and is read-only."
                            )
                        }
                        return@launch
                    }
                    throw providerError
                }
                if (!_uiState.value.isCurrentNoteOpen(identity, openNoteGeneration)) return@launch
                val hasOfflineCopy = treeUri?.let { repository.hasOfflineMarkdown(it, file) } == true
                val document = withContext(Dispatchers.Default) {
                    VaultMarkdownParser.parse(note.content, note.file.displayName)
                }
                val savedAnswerCitations = AssistantSavedAnswerCitations.resolveSavedNote(
                    note.content, documentRepository
                )
                if (!_uiState.value.isCurrentNoteOpen(identity, openNoteGeneration)) return@launch
                val filesSnapshot = _uiState.value.files
                _uiState.update {
                    it.copy(
                        selectedNote = note,
                        selectedDocument = document,
                        savedAnswerCitations = savedAnswerCitations,
                        selectedNoteIsOfflineCopy = false,
                        selectedNoteHasOfflineCopy = hasOfflineCopy,
                        linkIndex = null,
                        isMutating = false,
                        error = null,
                        message = null
                    )
                }

                // Show the selected note immediately. Backlinks are indexed after
                // the reader is already usable, using a bounded number of reads.
                noteIndexJob = viewModelScope.launch {
                    try {
                        var estimatedBytes = note.content.toByteArray(Charsets.UTF_8).size.toLong()
                        val candidates = mutableListOf<VaultFile>()
                        for (candidate in filesSnapshot) {
                            if (candidate.documentId == file.documentId ||
                                candidates.size >= MAX_INDEXED_NOTES - 1
                            ) continue
                            val size = candidate.sizeBytes ?: continue
                            if (size < 0 || size > MAX_INDEXED_NOTE_BYTES ||
                                estimatedBytes + size > MAX_INDEX_BYTES
                            ) continue
                            estimatedBytes += size
                            candidates += candidate
                        }
                        val readLimit = Semaphore(4)
                        val relatedNotes = coroutineScope {
                            candidates.map { candidate ->
                                async(Dispatchers.IO) {
                                    readLimit.withPermit {
                                        try {
                                            candidate.documentId to repository.readMarkdown(candidate)
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (_: Exception) {
                                            null
                                        }
                                    }
                                }
                            }.awaitAll()
                        }
                        val documents = withContext(Dispatchers.Default) {
                            val parsed = linkedMapOf(file.documentId to document)
                            var actualBytes = note.content.toByteArray(Charsets.UTF_8).size
                            relatedNotes.filterNotNull().forEach { (documentId, related) ->
                                val size = related.content.toByteArray(Charsets.UTF_8).size
                                if (actualBytes + size <= MAX_INDEX_BYTES) {
                                    parsed[documentId] = VaultMarkdownParser.parse(
                                        related.content,
                                        related.file.displayName
                                    )
                                    actualBytes += size
                                }
                            }
                            parsed
                        }
                        val index = withContext(Dispatchers.Default) {
                            VaultLinkResolver.build(filesSnapshot, documents, file)
                        }
                        _uiState.update { current ->
                            val selected = current.selectedNote
                            if (current.isCurrentNoteOpen(identity, openNoteGeneration) &&
                                selected != null &&
                                selected.file.documentId == file.documentId &&
                                selected.revision == note.revision
                            ) current.copy(linkIndex = index) else current
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // The note remains open even if backlink discovery fails.
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (_uiState.value.isCurrentNoteOpen(identity, openNoteGeneration)) {
                    _uiState.update {
                        it.copy(isMutating = false, error = error.message ?: "Could not open this note.")
                    }
                }
            }
        }
    }

    private fun openStreamedNote(file: VaultFile) {
        val identity = VaultNoteOpenIdentity(++openNoteGeneration, _uiState.value.vault?.treeUri)
        val offlineGeneration = offlineCacheGeneration
        openNoteJob?.cancel()
        noteIndexJob?.cancel()
        _uiState.update {
            it.withoutSelectedNote().copy(
                streamedNote = VaultStreamedNote(file),
                error = null,
                message = null
            )
        }
        openNoteJob = viewModelScope.launch {
            val pendingLine = StringBuilder()
            val pendingLines = mutableListOf<String>()
            var carry = ByteArray(0)
            var total = 0L
            val readingOfflineCopy = AtomicBoolean(false)
            val decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            val chars = java.nio.CharBuffer.allocate(64 * 1024)
            fun publishLines(force: Boolean = false) {
                if (!force && pendingLines.size < 512) return
                if (pendingLines.isEmpty()) return
                val batch = pendingLines.toList()
                pendingLines.clear()
                _uiState.update { current ->
                    val streamed = current.streamedNote
                    if (current.isCurrentNoteOpen(identity, openNoteGeneration) &&
                        (!readingOfflineCopy.get() || offlineGeneration == offlineCacheGeneration) &&
                        streamed?.file?.documentId == file.documentId)
                        current.copy(streamedNote = streamed.copy(linePages = streamed.linePages + listOf(batch)))
                    else current
                }
            }
            fun acceptText(value: String) {
                value.forEach { char ->
                    if (char == '\n') {
                        pendingLines += pendingLine.toString().removeSuffix("\r")
                        pendingLine.clear()
                        publishLines()
                    } else pendingLine.append(char)
                }
            }
            fun decode(bytes: ByteArray, end: Boolean = false) {
                val input = ByteBuffer.allocate(carry.size + bytes.size).put(carry).put(bytes)
                input.flip()
                while (true) {
                    val result = decoder.decode(input, chars, end)
                    chars.flip()
                    if (chars.hasRemaining()) acceptText(chars.toString())
                    chars.clear()
                    if (!result.isOverflow) {
                        if (result.isError) result.throwException()
                        break
                    }
                }
                carry = ByteArray(input.remaining()).also { input.get(it) }
                if (end) {
                    while (true) {
                        val result = decoder.flush(chars)
                        chars.flip()
                        if (chars.hasRemaining()) acceptText(chars.toString())
                        chars.clear()
                        if (!result.isOverflow) break
                    }
                }
            }
            try {
                val result = try {
                    repository.streamMarkdown(file, MAX_STREAMED_NOTE_BYTES) { chunk ->
                        total += chunk.size
                        decode(chunk)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (providerError: Exception) {
                    if (total != 0L) throw providerError
                    if (!_uiState.value.isCurrentNoteOpen(identity, openNoteGeneration) ||
                        offlineGeneration != offlineCacheGeneration) throw providerError
                    val tree = identity.vaultTreeUri ?: throw providerError
                    readingOfflineCopy.set(true)
                    _uiState.update { current ->
                        val streamed = current.streamedNote
                        if (current.isCurrentNoteOpen(identity, openNoteGeneration) &&
                            streamed?.file?.documentId == file.documentId) {
                            current.copy(
                                streamedNote = streamed.beginOfflineFallback(),
                                message = "Opened an encrypted offline copy. It is read-only and may be out of date."
                            )
                        } else current
                    }
                    decoder.reset()
                    carry = ByteArray(0)
                    pendingLine.clear()
                    total = 0L
                    val offline = repository.streamOfflineMarkdown(tree, file, MAX_STREAMED_NOTE_BYTES) { chunk ->
                        total += chunk.size
                        decode(chunk)
                    } ?: throw providerError
                    if (offlineGeneration != offlineCacheGeneration) return@launch
                    _uiState.update { current ->
                        val streamed = current.streamedNote
                        if (current.isCurrentNoteOpen(identity, openNoteGeneration) &&
                            streamed?.file?.documentId == file.documentId)
                            current.copy(message = "Opened an encrypted offline copy. It is read-only and may be out of date.")
                        else current
                    }
                    offline
                }
                decode(ByteArray(0), end = true)
                require(total == result.byteCount) { "The streamed note byte count did not match the verified source." }
                if (pendingLine.isNotEmpty()) pendingLines += pendingLine.toString()
                publishLines(force = true)
                _uiState.update { current ->
                    val streamed = current.streamedNote
                    if (current.isCurrentNoteOpen(identity, openNoteGeneration) &&
                        streamed?.file?.documentId == file.documentId)
                        current.copy(streamedNote = streamed.copy(isLoading = false, revision = result.revision))
                    else current
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _uiState.update { current ->
                    val streamed = current.streamedNote
                    if (current.isCurrentNoteOpen(identity, openNoteGeneration) &&
                        streamed?.file?.documentId == file.documentId)
                        current.copy(streamedNote = streamed.copy(
                            linePages = emptyList(),
                            isLoading = false,
                            error = error.message ?: "Could not stream this note.",
                            isOfflineCopy = false
                        ))
                    else current
                }
            }
        }
    }

    fun closeNote() {
        openNoteGeneration++
        openNoteJob?.cancel()
        noteIndexJob?.cancel()
        _uiState.update { it.withoutSelectedNote().copy(error = null, message = null) }
    }

    fun cacheSelectedNoteOffline() {
        val state = _uiState.value
        val note = state.selectedNote ?: return
        val treeUri = state.vault?.treeUri ?: return
        if (state.selectedNoteIsOfflineCopy || state.providerStatus != VaultProviderStatus.AVAILABLE ||
            state.isManagingCache
        ) return
        _uiState.update { it.copy(isManagingCache = true, error = null) }
        viewModelScope.launch {
            try {
                val latest = repository.readMarkdown(note.file)
                if (latest.revision != note.revision) {
                    throw com.irminsul.codex.domain.vault.VaultConflictException(
                        "This note changed after it was opened. Reload it before saving an offline copy."
                    )
                }
                repository.cacheOfflineMarkdown(treeUri, latest)
                val usage = repository.cacheUsage(treeUri)
                _uiState.update { current ->
                    val sameVault = current.vault?.treeUri == treeUri
                    val stillSelected = sameVault && current.isShowing(note, treeUri, offlineCopy = false)
                    current.copy(
                        cacheUsage = if (sameVault) usage else current.cacheUsage,
                        isManagingCache = false,
                        selectedNoteHasOfflineCopy = if (stillSelected) true else current.selectedNoteHasOfflineCopy,
                        message = if (stillSelected)
                            "Encrypted offline copy saved on this device. It is read-only when used offline."
                        else current.message
                    )
                }
            } catch (cancelled: CancellationException) {
                _uiState.update { it.copy(isManagingCache = false) }
                throw cancelled
            } catch (error: Exception) {
                _uiState.update { current ->
                    current.copy(
                        isManagingCache = false,
                        error = if (current.vault?.treeUri == treeUri)
                            error.message ?: "Could not save an offline copy."
                        else current.error
                    )
                }
            }
        }
    }

    fun removeSelectedOfflineCopy() {
        val state = _uiState.value
        val note = state.selectedNote ?: return
        val treeUri = state.vault?.treeUri ?: return
        if (state.isManagingCache) return
        val wasOfflineCopy = state.selectedNoteIsOfflineCopy
        _uiState.update { it.copy(isManagingCache = true, error = null) }
        viewModelScope.launch {
            try {
                repository.removeOfflineMarkdown(treeUri, note.file)
                val usage = repository.cacheUsage(treeUri)
                _uiState.update { current ->
                    val sameVault = current.vault?.treeUri == treeUri
                    if (!sameVault || !current.isShowing(note, treeUri, offlineCopy = wasOfflineCopy)) {
                        current.copy(
                            cacheUsage = if (sameVault) usage else current.cacheUsage,
                            isManagingCache = false
                        )
                    } else if (wasOfflineCopy) {
                        current.withoutSelectedNote().copy(
                            cacheUsage = usage,
                            isManagingCache = false,
                            message = "Encrypted offline copy removed. The original vault note was not changed."
                        )
                    } else {
                        current.copy(
                            selectedNoteHasOfflineCopy = false,
                            cacheUsage = usage,
                            isManagingCache = false,
                            message = "Encrypted offline copy removed. The original vault note was not changed."
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                _uiState.update { it.copy(isManagingCache = false) }
                throw cancelled
            } catch (error: Exception) {
                _uiState.update { current ->
                    current.copy(
                        isManagingCache = false,
                        error = if (current.vault?.treeUri == treeUri)
                            error.message ?: "Could not remove the offline copy."
                        else current.error
                    )
                }
            }
        }
    }

    fun saveNote(content: String) {
        if (_uiState.value.selectedNoteIsOfflineCopy) {
            _uiState.update { it.copy(error = "Offline copies are read-only. Reconnect the original vault before editing.") }
            return
        }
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
                val updatedDocument = withContext(Dispatchers.Default) {
                    VaultMarkdownParser.parse(updated.content, updated.file.displayName)
                }
                _uiState.update { it.copy(attachments = attachments, folders = folders, selectedNote = updated,
                    selectedDocument = updatedDocument,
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

    fun createFolder(name: String) {
        val current = _uiState.value
        if (current.providerStatus != VaultProviderStatus.AVAILABLE ||
            current.vault?.isWritable != true || current.isCreatingFolder
        ) return
        val parentPath = current.currentFolderPath
        _uiState.update { it.copy(isCreatingFolder = true, error = null, message = null) }
        viewModelScope.launch {
            try {
                val folder = repository.createFolder(name, parentPath)
                val listing = repository.listSnapshot()
                _uiState.update {
                    it.copy(files = listing.files, folders = listing.folders,
                        attachments = listing.attachments, isCreatingFolder = false,
                        message = "Created folder ${folder.relativePath}.")
                }
            } catch (cancelled: CancellationException) {
                _uiState.update { it.copy(isCreatingFolder = false) }
                throw cancelled
            } catch (error: Exception) {
                _uiState.update { it.copy(isCreatingFolder = false,
                    error = error.message ?: "Could not create this folder.") }
            }
        }
    }

    fun createNote(name: String, content: String = "") {
        if (_uiState.value.isCreating) return
        val parentPath = _uiState.value.currentFolderPath
        graphJob?.cancel()
        _uiState.update { it.copy(graph = null, isBuildingGraph = false, graphError = null, isCreating = true, error = null, message = null) }
        viewModelScope.launch {
            try {
                val file = repository.createMarkdown(name, content, parentRelativePath = parentPath)
                val listing = repository.listSnapshot()
                val files = listing.files
                val folders = listing.folders
                val attachments = listing.attachments
                _uiState.update {
                    it.copy(files = files, folders = folders, attachments = attachments, isCreating = false)
                        .withoutSelectedNote()
                        .copy(message = "Created " + file.displayName + " in the selected vault.")
                }
                openNote(file)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                _uiState.update { it.copy(isCreating = false, error = error.message ?: "Could not create this note.") }
            }
        }
    }

    fun renameSelectedNote(newName: String) {
        if (_uiState.value.selectedNoteIsOfflineCopy) return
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

    fun moveSelectedNote(targetRelativeFolder: String) {
        val state = _uiState.value
        if (state.selectedNoteIsOfflineCopy || state.isMutating) return
        val note = state.selectedNote ?: return
        val target = VaultFolderTree.normalize(targetRelativeFolder)
        graphJob?.cancel()
        _uiState.update { it.copy(graph = null, isBuildingGraph = false, graphError = null,
            isMutating = true, error = null, message = null) }
        viewModelScope.launch {
            try {
                val moved = repository.moveMarkdown(note.file, note.revision, target)
                val listing = repository.listSnapshot()
                _uiState.update { it.copy(files = listing.files, folders = listing.folders,
                    attachments = listing.attachments, isMutating = false,
                    message = "Moved ${moved.displayName} to ${moved.relativePath.substringBeforeLast('/', "the vault root")}."
                ) }
                openNote(moved)
            } catch (cancelled: CancellationException) {
                _uiState.update { it.copy(isMutating = false) }
                throw cancelled
            } catch (error: Exception) {
                _uiState.update { it.copy(isMutating = false,
                    error = error.message ?: "Could not move this note.") }
            }
        }
    }

    fun deleteSelectedNote() {
        if (_uiState.value.selectedNoteIsOfflineCopy) return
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
                    it.copy(files = files, folders = folders, attachments = attachments)
                        .withoutSelectedNote()
                        .copy(message = "Deleted ${note.file.displayName}.")
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                _uiState.update { it.copy(isMutating = false, error = error.message ?: "Could not delete this note.") }
            }
        }
    }

    class Factory(
        private val repository: VaultRepository,
        private val attachmentExtractor: VaultAttachmentExtractor? = null,
        private val visualAnalysisCoordinator: VaultVisualAnalysisService? = null,
        private val visualAnalysisJobRepository: VaultVisualAnalysisJobRepository? = null,
        private val documentRepository: DocumentRepository? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(VaultViewModel::class.java))
            return VaultViewModel(repository, attachmentExtractor, visualAnalysisCoordinator, visualAnalysisJobRepository, documentRepository) as T
        }
    }

    private companion object {
        const val STARTUP_LOG_TAG = "IrminsulStartup"
        const val MAX_SEARCH_NOTES = 100
        const val MAX_SEARCH_NOTE_BYTES = 256 * 1024L
        const val MAX_SEARCH_BYTES = 8 * 1024 * 1024
        const val MAX_SEARCH_RESULTS = 50
        const val MAX_INDEXED_NOTES = 100
        const val MAX_INDEXED_NOTE_BYTES = 256 * 1024L
        const val MAX_INDEX_BYTES = 8 * 1024 * 1024
        const val MAX_GRAPH_NOTES = 100
        const val MAX_GRAPH_NOTE_BYTES = 256 * 1024L
        const val MAX_IN_MEMORY_NOTE_BYTES_FOR_READER = 32L * 1024 * 1024
        const val MAX_STREAMED_NOTE_BYTES = 128L * 1024 * 1024
        const val MAX_ATTACHMENT_EXTRACTION_BYTES = 32L * 1024 * 1024
        const val MAX_GRAPH_BYTES = 8 * 1024 * 1024L
    }
}
