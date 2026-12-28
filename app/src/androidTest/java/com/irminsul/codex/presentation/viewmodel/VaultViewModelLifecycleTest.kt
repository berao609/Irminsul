package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.irminsul.codex.domain.assistant.SavedAnswerCitationStatus
import com.irminsul.codex.domain.document.DocumentRecord
import com.irminsul.codex.domain.document.DocumentPassage
import com.irminsul.codex.domain.document.DocumentRepository
import com.irminsul.codex.domain.document.DocumentSearchResult
import com.irminsul.codex.domain.vault.VaultAttachment
import com.irminsul.codex.domain.vault.VaultFile
import com.irminsul.codex.domain.vault.VaultFolder
import com.irminsul.codex.domain.vault.VaultLocation
import com.irminsul.codex.domain.vault.VaultNote
import com.irminsul.codex.domain.vault.VaultStreamReadResult
import com.irminsul.codex.domain.vault.VaultRepository
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class VaultViewModelLifecycleTest {
    @Test
    fun savedAnswerReopensThroughVaultViewModelWithExactSourceSnapshotAndLocation() {
        val noteFile = VaultFile("saved-answer", "Saved answer.md", "Saved answer.md", 512L, 3L, false)
        val sourceRevision = "a".repeat(64)
        val source = DocumentRecord(
            id = "doc-1",
            title = "Imported calculus.pdf",
            mediaType = "application/pdf",
            sourceUri = "content://documents/calculus",
            importedAtEpochMillis = 1L,
            originalByteCount = 1024,
            passages = listOf(
                DocumentPassage(
                    ordinal = 0,
                    text = "The derivative is 2x.",
                    page = 3,
                    sourceSelector = "page[3]/block[2]"
                )
            ),
            extractionState = "COMPLETE",
            extractionHandler = "pdf-selectable-text",
            extractionVersion = "2",
            sourceRevision = sourceRevision
        )
        val savedNote = """---
type: assistant-generated-answer
source_revision_status: captured-at-save-only-not-answer-generation
source_citations:
  - document_id: "doc-1"
    passage_ordinal: 0
    source_revision_at_save: "$sourceRevision"
    source_page_at_save: 3
    source_selector_at_save: "page[3]/block[2]"
---

# Saved answer

The derivative result is [source:verified:document:doc-1:passage:0].
"""
        val documents = object : DocumentRepository {
            override suspend fun save(document: DocumentRecord) = Unit
            override suspend fun get(id: String): DocumentRecord? = source.takeIf { it.id == id }
            override suspend fun recent(limit: Int): List<DocumentRecord> = listOf(source).take(limit)
            override suspend fun search(query: String, limit: Int): List<DocumentSearchResult> = emptyList()
            override suspend fun delete(id: String) = Unit
        }
        val vault = object : VaultRepository {
            override suspend fun currentVault() =
                VaultLocation("content://vault/saved-answer", "Saved answers", true, false)
            override suspend fun selectVault(treeUri: String) = Unit
            override suspend fun clearVault() = Unit
            override suspend fun listMarkdownFiles(): List<VaultFile> = listOf(noteFile)
            override suspend fun listFolders(): List<VaultFolder> = emptyList()
            override suspend fun listAttachments(): List<VaultAttachment> = emptyList()
            override suspend fun readMarkdown(file: VaultFile): VaultNote {
                check(file.documentId == noteFile.documentId)
                return VaultNote(noteFile, savedNote, "b".repeat(64))
            }
            override suspend fun updateMarkdown(file: VaultFile, expectedRevision: String, content: String): VaultNote =
                error("Saved-answer fixture is read-only.")
            override suspend fun createMarkdown(name: String, content: String, parentRelativePath: String): VaultFile =
                error("Saved-answer fixture is read-only.")
            override suspend fun renameMarkdown(file: VaultFile, expectedRevision: String, newName: String): VaultFile =
                error("Saved-answer fixture is read-only.")
            override suspend fun deleteMarkdown(file: VaultFile, expectedRevision: String) =
                error("Saved-answer fixture is read-only.")
        }
        val store = ViewModelStore()
        lateinit var viewModel: VaultViewModel

        try {
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                viewModel = VaultViewModel(vault, documentRepository = documents)
                store.put("vault-saved-answer-reopen", viewModel)
            }
            runBlocking {
                withTimeout(10_000) {
                    viewModel.uiState.first {
                        !it.isLoading && !it.isRefreshing &&
                            it.providerStatus == VaultProviderStatus.AVAILABLE &&
                            it.files.any { file -> file.documentId == noteFile.documentId }
                    }
                }
            }
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                viewModel.openNote(noteFile)
            }
            runBlocking {
                withTimeout(10_000) {
                    viewModel.uiState.first {
                        it.selectedNote?.file?.documentId == noteFile.documentId &&
                            it.savedAnswerCitations.size == 1
                    }
                }
            }

            val citation = viewModel.uiState.value.savedAnswerCitations.single()
            assertEquals("doc-1", citation.documentId)
            assertEquals("Imported calculus.pdf", citation.documentTitle)
            assertEquals(SavedAnswerCitationStatus.SOURCE_REVISION_MATCHES_SAVE_SNAPSHOT, citation.status)
            assertEquals(sourceRevision, citation.sourceRevisionAtSave)
            assertEquals(sourceRevision, citation.currentSourceRevision)
            assertEquals(3, citation.pageAtSave)
            assertEquals("page[3]/block[2]", citation.selectorAtSave)
            assertEquals(savedNote, viewModel.uiState.value.selectedNote?.content)
        } finally {
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                store.clear()
            }
        }
    }

    @Test
    fun openingAnotherNoteCancelsPreviousCitationResolutionAndPreventsStalePublish() {
        val first = VaultFile("note-a", "answer-a.md", "answer-a.md", 96L, 1L, false)
        val second = VaultFile("note-b", "answer-b.md", "answer-b.md", 64L, 2L, false)
        val vault = LifecycleVaultRepository(first, second)
        val documents = BlockingCitationDocumentRepository()
        val store = ViewModelStore()
        lateinit var viewModel: VaultViewModel

        try {
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                viewModel = VaultViewModel(vault, documentRepository = documents)
                store.put("vault-lifecycle", viewModel)
            }
            runBlocking {
                withTimeout(10_000) {
                    viewModel.uiState.first {
                        !it.isLoading && !it.isRefreshing &&
                            it.providerStatus == VaultProviderStatus.AVAILABLE
                    }
                }
            }

            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                viewModel.openNote(first)
            }
            assertTrue("First note should enter citation lookup",
                documents.lookupStarted.await(5, TimeUnit.SECONDS))

            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                viewModel.openNote(second)
            }
            runBlocking {
                withTimeout(10_000) {
                    viewModel.uiState.first { it.selectedNote?.file?.documentId == second.documentId }
                }
            }

            assertTrue("Superseded citation lookup must be cancelled",
                documents.lookupCancelled.await(5, TimeUnit.SECONDS))
            assertEquals("note-b", viewModel.uiState.value.selectedNote?.file?.documentId)
            assertTrue("Previous note citations must not leak into the new reader",
                viewModel.uiState.value.savedAnswerCitations.isEmpty())
            assertEquals("Second answer", viewModel.uiState.value.selectedDocument?.title)
        } finally {
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                store.clear()
            }
        }
    }

    @Test
    fun savedAnswerOpensWithExplicitUnavailableStatusWhenLibraryRepositoryIsMissing() {
        val first = VaultFile("note-a", "answer-a.md", "answer-a.md", 96L, 1L, false)
        val second = VaultFile("note-b", "answer-b.md", "answer-b.md", 64L, 2L, false)
        val store = ViewModelStore()
        lateinit var viewModel: VaultViewModel

        try {
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                viewModel = VaultViewModel(LifecycleVaultRepository(first, second))
                store.put("vault-unavailable-library", viewModel)
            }
            runBlocking {
                withTimeout(10_000) {
                    viewModel.uiState.first {
                        !it.isLoading && !it.isRefreshing &&
                            it.providerStatus == VaultProviderStatus.AVAILABLE
                    }
                }
            }
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                viewModel.openNote(first)
            }
            runBlocking {
                withTimeout(10_000) {
                    viewModel.uiState.first {
                        it.selectedNote?.file?.documentId == first.documentId &&
                            it.savedAnswerCitations.isNotEmpty()
                    }
                }
            }

            assertEquals(
                SavedAnswerCitationStatus.LOOKUP_UNAVAILABLE,
                viewModel.uiState.value.savedAnswerCitations.single().status
            )
        } finally {
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                store.clear()
            }
        }
    }

    @Test
    fun providerFailureOpensEncryptedOfflineCopyWithReadOnlyCitationState() {
        val first = VaultFile("note-a", "answer-a.md", "answer-a.md", 96L, 1L, false)
        val second = VaultFile("note-b", "answer-b.md", "answer-b.md", 64L, 2L, false)
        val store = ViewModelStore()
        lateinit var viewModel: VaultViewModel

        try {
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                viewModel = VaultViewModel(
                    LifecycleVaultRepository(first, second, offlineOnly = true)
                )
                store.put("vault-offline-fallback", viewModel)
            }
            runBlocking {
                withTimeout(10_000) {
                    viewModel.uiState.first {
                        !it.isLoading && !it.isRefreshing &&
                            it.providerStatus == VaultProviderStatus.AVAILABLE &&
                            it.files.any { file -> file.documentId == first.documentId }
                    }
                }
            }
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                viewModel.openNote(first)
            }
            runBlocking {
                withTimeout(10_000) {
                    viewModel.uiState.first {
                        it.selectedNote?.file?.documentId == first.documentId &&
                            it.selectedNoteIsOfflineCopy
                    }
                }
            }

            assertTrue(viewModel.uiState.value.message.orEmpty().contains("encrypted offline copy"))
            assertEquals(
                SavedAnswerCitationStatus.LOOKUP_UNAVAILABLE,
                viewModel.uiState.value.savedAnswerCitations.single().status
            )
        } finally {
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                store.clear()
            }
        }
    }

    @Test
    fun refreshClosesSelectedNoteWhenExactProviderFileDisappears() {
        val repository = BlockingVaultCacheRepository()
        val store = ViewModelStore()
        lateinit var viewModel: VaultViewModel

        try {
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                viewModel = VaultViewModel(repository)
                store.put("vault-removed-note", viewModel)
            }
            runBlocking {
                withTimeout(10_000) {
                    viewModel.uiState.first {
                        it.vault?.treeUri == repository.firstTreeUri &&
                            !it.isLoading && !it.isRefreshing &&
                            it.files.any { file -> file.documentId == repository.firstFile.documentId }
                    }
                }
            }
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                viewModel.openNote(repository.firstFile)
            }
            runBlocking {
                withTimeout(10_000) {
                    viewModel.uiState.first {
                        it.selectedNote?.file?.documentId == repository.firstFile.documentId &&
                            it.savedAnswerCitations.isNotEmpty()
                    }
                }
            }

            repository.removeFirstFile()
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                viewModel.refresh()
            }
            runBlocking {
                withTimeout(10_000) {
                    viewModel.uiState.first {
                        !it.isLoading && !it.isRefreshing &&
                            it.files.none { file -> file.documentId == repository.firstFile.documentId } &&
                            it.selectedNote == null && it.savedAnswerCitations.isEmpty()
                    }
                }
            }
            assertEquals(null, viewModel.uiState.value.selectedNote)
            assertTrue(viewModel.uiState.value.savedAnswerCitations.isEmpty())
        } finally {
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                store.clear()
            }
        }
    }

    @Test
    fun previousVaultCacheClearCannotEraseNewVaultReaderAfterSwitch() {
        val repository = BlockingVaultCacheRepository()
        val store = ViewModelStore()
        lateinit var viewModel: VaultViewModel

        try {
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                viewModel = VaultViewModel(repository)
                store.put("vault-cache-switch", viewModel)
            }
            runBlocking {
                withTimeout(10_000) {
                    viewModel.uiState.first {
                        it.vault?.treeUri == repository.firstTreeUri &&
                            !it.isLoading && !it.isRefreshing
                    }
                }
            }

            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                viewModel.clearOfflineCopies()
            }
            assertTrue("Previous-vault cache clear should be in flight",
                repository.clearStarted.await(5, TimeUnit.SECONDS))

            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                viewModel.selectVault(repository.secondTreeUri)
            }
            runBlocking {
                withTimeout(10_000) {
                    viewModel.uiState.first {
                        it.vault?.treeUri == repository.secondTreeUri &&
                            !it.isLoading && !it.isRefreshing &&
                            it.files.any { file -> file.documentId == "note-b" }
                    }
                }
            }
            val secondFile = repository.secondFile
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                viewModel.openNote(secondFile)
            }
            runBlocking {
                withTimeout(10_000) {
                    viewModel.uiState.first {
                        it.selectedNote?.file?.documentId == secondFile.documentId &&
                            it.savedAnswerCitations.isNotEmpty()
                    }
                }
            }

            repository.releaseFirstClear.complete(Unit)
            assertTrue("Previous cache operation should finish",
                repository.clearFinished.await(5, TimeUnit.SECONDS))
            // Drain the Main dispatcher after the fake provider returns so the ViewModel's
            // completion reducer has run before asserting the new vault remains selected.
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync { }
            assertEquals("note-b", viewModel.uiState.value.selectedNote?.file?.documentId)
            assertEquals(
                SavedAnswerCitationStatus.LOOKUP_UNAVAILABLE,
                viewModel.uiState.value.savedAnswerCitations.single().status
            )
        } finally {
            repository.releaseFirstClear.complete(Unit)
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                store.clear()
            }
        }
    }

    private class LifecycleVaultRepository(
        private val first: VaultFile,
        private val second: VaultFile,
        private val offlineOnly: Boolean = false
    ) : VaultRepository {
        override suspend fun currentVault() =
            VaultLocation("content://vault/lifecycle", "Lifecycle vault", true, false)

        override suspend fun selectVault(treeUri: String) = Unit
        override suspend fun clearVault() = Unit
        override suspend fun listMarkdownFiles() = listOf(first, second)
        override suspend fun listFolders(): List<VaultFolder> = emptyList()
        override suspend fun listAttachments(): List<VaultAttachment> = emptyList()

        override suspend fun readMarkdown(file: VaultFile): VaultNote {
            if (offlineOnly) error("Simulated provider unavailability")
            return when (file.documentId) {
                first.documentId -> VaultNote(
                    first,
                    "# First answer\n\nEvidence [source:verified:document:doc-blocked:passage:0].",
                    "a".repeat(64)
                )
                second.documentId -> VaultNote(second, "# Second answer", "b".repeat(64))
                else -> error("Unexpected note identity.")
            }
        }

        override suspend fun readOfflineMarkdown(treeUri: String, file: VaultFile): VaultNote? =
            if (offlineOnly && file.documentId == first.documentId) {
                VaultNote(first, "# First answer offline\n\nEvidence [source:verified:document:doc-blocked:passage:0].", "d".repeat(64))
            } else null

        override suspend fun updateMarkdown(file: VaultFile, expectedRevision: String, content: String): VaultNote =
            error("Not used")
        override suspend fun createMarkdown(name: String, content: String, parentRelativePath: String): VaultFile =
            error("Not used")
        override suspend fun renameMarkdown(file: VaultFile, expectedRevision: String, newName: String): VaultFile =
            error("Not used")
        override suspend fun deleteMarkdown(file: VaultFile, expectedRevision: String) = error("Not used")
    }

    @Test
    fun largeNoteProviderFailureAfterBytesFailsClosedWithoutOfflineSourceSwitch() {
        val file = VaultFile(
            "large-stream-partial",
            "large-partial.md",
            "large-partial.md",
            40L * 1024 * 1024,
            1L,
            false
        )
        val repository = StreamingFallbackVaultRepository(file, emitPartialBeforeFailure = true)
        val store = ViewModelStore()
        lateinit var viewModel: VaultViewModel

        try {
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                viewModel = VaultViewModel(repository)
                store.put("vault-stream-partial-failure", viewModel)
            }
            runBlocking {
                withTimeout(10_000) {
                    viewModel.uiState.first {
                        !it.isLoading && !it.isRefreshing &&
                            it.files.any { listed -> listed.documentId == file.documentId }
                    }
                }
            }
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                viewModel.openNote(file)
            }
            runBlocking {
                withTimeout(10_000) {
                    viewModel.uiState.first {
                        it.streamedNote?.isLoading == false && it.streamedNote?.error != null
                    }
                }
            }

            assertEquals(0, repository.offlineReadCount.get())
            assertFalse(viewModel.uiState.value.streamedNote?.isOfflineCopy == true)
            assertTrue(viewModel.uiState.value.streamedNote?.linePages.orEmpty().isEmpty())
        } finally {
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                store.clear()
            }
        }
    }

    @Test
    fun largeNoteOfflineFallbackUsesOnlyCachedSourceAfterProviderFailsBeforeFirstByte() {
        val file = VaultFile(
            "large-stream",
            "large-answer.md",
            "large-answer.md",
            40L * 1024 * 1024,
            1L,
            false
        )
        val store = ViewModelStore()
        lateinit var viewModel: VaultViewModel

        try {
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                viewModel = VaultViewModel(StreamingFallbackVaultRepository(file))
                store.put("vault-stream-source-switch", viewModel)
            }
            runBlocking {
                withTimeout(10_000) {
                    viewModel.uiState.first {
                        !it.isLoading && !it.isRefreshing &&
                            it.files.any { listed -> listed.documentId == file.documentId }
                    }
                }
            }
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                viewModel.openNote(file)
            }
            runBlocking {
                withTimeout(10_000) {
                    viewModel.uiState.first {
                        it.streamedNote?.isLoading == false &&
                            it.streamedNote?.isOfflineCopy == true
                    }
                }
            }

            val rendered = viewModel.uiState.value.streamedNote!!.linePages.flatten().joinToString("\\n")
            assertTrue(rendered.contains("OFFLINE_CONTENT"))
            assertTrue("Partial provider text must be discarded before offline fallback",
                !rendered.contains("PROVIDER_PARTIAL"))
        } finally {
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                store.clear()
            }
        }
    }

    private class BlockingVaultCacheRepository : VaultRepository {
        val firstTreeUri = "content://vault/first"
        val secondTreeUri = "content://vault/second"
        val secondFile = VaultFile("note-b", "answer-b.md", "answer-b.md", 64L, 2L, false)
        val firstFile = VaultFile("note-a", "answer-a.md", "answer-a.md", 96L, 1L, false)
        private var firstFileRemoved = false
        private var currentTreeUri = firstTreeUri
        fun removeFirstFile() { firstFileRemoved = true }
        val clearStarted = CountDownLatch(1)
        val clearFinished = CountDownLatch(1)
        val releaseFirstClear = kotlinx.coroutines.CompletableDeferred<Unit>()

        override suspend fun currentVault() = VaultLocation(currentTreeUri, "Test vault", true, false)
        override suspend fun selectVault(treeUri: String) { currentTreeUri = treeUri }
        override suspend fun clearVault() { currentTreeUri = "" }
        override suspend fun listMarkdownFiles() =
            if (currentTreeUri == firstTreeUri) {
                if (firstFileRemoved) emptyList() else listOf(firstFile)
            } else listOf(secondFile)
        override suspend fun listFolders(): List<VaultFolder> = emptyList()
        override suspend fun listAttachments(): List<VaultAttachment> = emptyList()
        override suspend fun readMarkdown(file: VaultFile): VaultNote =
            VaultNote(file, "# Saved answer\n\n[source:verified:document:doc-unavailable:passage:0]", if (file.documentId == "note-a") "a".repeat(64) else "b".repeat(64))
        override suspend fun readOfflineMarkdown(treeUri: String, file: VaultFile): VaultNote? = null
        override suspend fun cacheUsage(treeUri: String) = com.irminsul.codex.domain.vault.VaultCacheUsage(
            offlineContentBytes = if (treeUri == firstTreeUri) 100L else 200L,
            offlineContentItems = 1
        )
        override suspend fun clearOfflineCopies(treeUri: String) {
            if (treeUri == firstTreeUri) {
                clearStarted.countDown()
                try {
                    releaseFirstClear.await()
                } finally {
                    clearFinished.countDown()
                }
            }
        }
        override suspend fun updateMarkdown(file: VaultFile, expectedRevision: String, content: String): VaultNote =
            error("Not used")
        override suspend fun createMarkdown(name: String, content: String, parentRelativePath: String): VaultFile =
            error("Not used")
        override suspend fun renameMarkdown(file: VaultFile, expectedRevision: String, newName: String): VaultFile =
            error("Not used")
        override suspend fun deleteMarkdown(file: VaultFile, expectedRevision: String) = error("Not used")
    }

    private class StreamingFallbackVaultRepository(
        private val file: VaultFile,
        private val emitPartialBeforeFailure: Boolean = false
    ) : VaultRepository {
        val offlineReadCount = java.util.concurrent.atomic.AtomicInteger()
        private val treeUri = "content://vault/stream-fallback"
        override suspend fun currentVault() = VaultLocation(treeUri, "Stream fallback", true, false)
        override suspend fun selectVault(treeUri: String) = Unit
        override suspend fun clearVault() = Unit
        override suspend fun listMarkdownFiles() = listOf(file)
        override suspend fun listFolders(): List<VaultFolder> = emptyList()
        override suspend fun listAttachments(): List<VaultAttachment> = emptyList()
        override suspend fun readMarkdown(file: VaultFile) =
            VaultNote(file, "# Large answer", "a".repeat(64))
        override suspend fun streamMarkdown(
            file: VaultFile,
            maxBytes: Long,
            chunkSizeBytes: Int,
            onChunk: suspend (ByteArray) -> Unit
        ): VaultStreamReadResult {
            if (emitPartialBeforeFailure) onChunk("PROVIDER_PARTIAL\\n".toByteArray())
            error("Simulated provider stream interruption")
        }
        override suspend fun streamOfflineMarkdown(
            treeUri: String,
            file: VaultFile,
            maxBytes: Long,
            onChunk: (ByteArray) -> Unit
        ): VaultStreamReadResult {
            offlineReadCount.incrementAndGet()
            val bytes = "# Offline copy\\nOFFLINE_CONTENT\\n".toByteArray()
            onChunk(bytes)
            return VaultStreamReadResult(bytes.size.toLong(), "b".repeat(64))
        }
        override suspend fun updateMarkdown(file: VaultFile, expectedRevision: String, content: String): VaultNote =
            error("Not used")
        override suspend fun createMarkdown(name: String, content: String, parentRelativePath: String): VaultFile =
            error("Not used")
        override suspend fun renameMarkdown(file: VaultFile, expectedRevision: String, newName: String): VaultFile =
            error("Not used")
        override suspend fun deleteMarkdown(file: VaultFile, expectedRevision: String) = error("Not used")
    }

    private class BlockingCitationDocumentRepository : DocumentRepository {
        val lookupStarted = CountDownLatch(1)
        val lookupCancelled = CountDownLatch(1)

        override suspend fun save(document: DocumentRecord) = Unit
        override suspend fun get(id: String): DocumentRecord? {
            lookupStarted.countDown()
            try {
                awaitCancellation()
            } finally {
                lookupCancelled.countDown()
            }
        }
        override suspend fun recent(limit: Int): List<DocumentRecord> = emptyList()
        override suspend fun search(query: String, limit: Int): List<DocumentSearchResult> = emptyList()
        override suspend fun delete(id: String) = Unit
    }
}
