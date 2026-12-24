package com.irminsul.codex.presentation.viewmodel

import com.irminsul.codex.domain.document.DocumentFileStore
import com.irminsul.codex.domain.document.DocumentImportService
import com.irminsul.codex.domain.document.DocumentPassage
import com.irminsul.codex.domain.document.DocumentRecord
import com.irminsul.codex.domain.document.DocumentRepository
import com.irminsul.codex.domain.document.DocumentSearchResult
import com.irminsul.codex.domain.document.ImportedDocumentFile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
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

    private class TestDocumentFileStore : DocumentFileStore {
        override suspend fun read(uri: String): ImportedDocumentFile = ImportedDocumentFile(
            title = "notes.txt",
            mediaType = "text/plain",
            sourceUri = uri,
            bytes = "A durable imported note.".toByteArray()
        )

        override suspend fun release(uri: String) = Unit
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
            return records.take(limit)
        }

        override suspend fun search(query: String, limit: Int): List<DocumentSearchResult> = emptyList()

        override suspend fun delete(id: String) {
            records.removeAll { it.id == id }
        }
    }
}
