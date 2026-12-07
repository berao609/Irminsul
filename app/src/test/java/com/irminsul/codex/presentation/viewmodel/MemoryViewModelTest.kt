package com.irminsul.codex.presentation.viewmodel

import com.irminsul.codex.domain.memory.MemoryArchiveFileStore
import com.irminsul.codex.domain.memory.MemoryArchiveService
import com.irminsul.codex.domain.memory.MemoryCategory
import com.irminsul.codex.domain.memory.MemoryImportConflictException
import com.irminsul.codex.domain.memory.MemoryProvenance
import com.irminsul.codex.domain.memory.MemoryRecord
import com.irminsul.codex.domain.memory.MemoryRepository
import com.irminsul.codex.domain.memory.MemoryRevision
import com.irminsul.codex.domain.memory.MemorySourceType
import com.irminsul.codex.domain.memory.MemoryStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MemoryViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var repository: FakeMemoryRepository
    private lateinit var archiveService: FakeMemoryArchiveService
    private lateinit var archiveFileStore: FakeMemoryArchiveFileStore
    private lateinit var viewModel: MemoryViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        repository = FakeMemoryRepository()
        archiveService = FakeMemoryArchiveService(repository)
        archiveFileStore = FakeMemoryArchiveFileStore()
        viewModel = MemoryViewModel(repository, archiveService, archiveFileStore)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun captureCreatesCandidateWithUserProvidedProvenance() = runTest(dispatcher) {
        advanceUntilIdle()
        viewModel.capture("Remember this preference", MemoryCategory.PROFILE)
        advanceUntilIdle()

        val saved = repository.records.single()
        assertEquals("Remember this preference", saved.content)
        assertEquals(MemoryCategory.PROFILE, saved.category)
        assertEquals(MemoryStatus.CANDIDATE, saved.status)
        assertEquals(MemorySourceType.USER_PROVIDED, saved.provenance.sourceType)
        assertEquals("manual-capture", saved.provenance.sourceId)
        assertEquals("Memory saved on this device.", viewModel.uiState.value.message)
    }

    @Test
    fun searchIsCaseInsensitiveAndRequiresEveryTerm() = runTest(dispatcher) {
        repository.create(sampleRecord())
        advanceUntilIdle()

        viewModel.search("ORIGINAL preference")
        advanceUntilIdle()
        assertEquals(listOf("memory-test"), viewModel.uiState.value.searchResults?.map { it.id })

        viewModel.search("original missing")
        advanceUntilIdle()
        assertEquals(emptyList<MemoryRecord>(), viewModel.uiState.value.searchResults)
    }

    @Test
    fun emptySearchRestoresRecentMemories() = runTest(dispatcher) {
        viewModel.search("anything")
        advanceUntilIdle()
        viewModel.search("  ")
        advanceUntilIdle()
        assertEquals(null, viewModel.uiState.value.searchResults)
        assertEquals(false, viewModel.uiState.value.isSearching)
    }

    @Test
    fun revisionAppendsHistoryInsteadOfReplacingOriginal() = runTest(dispatcher) {
        val original = sampleRecord()
        repository.create(original)
        advanceUntilIdle()
        viewModel.selectRecord(original.id)
        advanceUntilIdle()

        viewModel.reviseSelected("Revised preference")
        advanceUntilIdle()

        val saved = repository.get(original.id)
        assertNotNull(saved)
        assertEquals(listOf("Original preference", "Revised preference"), saved!!.revisions.map { it.content })
        assertEquals(2, saved.revisions.last().revision)
        assertEquals("Revised preference", viewModel.uiState.value.selectedRecord?.content)
    }

    @Test
    fun activeSearchRefreshesAfterCaptureAndRevision() = runTest(dispatcher) {
        val original = sampleRecord()
        repository.create(original)
        advanceUntilIdle()
        viewModel.search("preference")
        advanceUntilIdle()
        assertEquals(listOf("memory-test"), viewModel.uiState.value.searchResults?.map { it.id })

        viewModel.capture("Another preference", MemoryCategory.PROFILE)
        advanceUntilIdle()
        assertEquals(2, viewModel.uiState.value.searchResults?.size)

        viewModel.selectRecord(original.id)
        advanceUntilIdle()
        viewModel.reviseSelected("Updated preference")
        advanceUntilIdle()
        assertEquals(2, viewModel.uiState.value.searchResults?.size)
        assertEquals("preference", viewModel.uiState.value.searchQuery)
    }

    @Test
    fun failedSearchDoesNotExposeRecentRecordsAsSearchResults() = runTest(dispatcher) {
        repository.create(sampleRecord())
        advanceUntilIdle()
        repository.failSearch = true

        viewModel.search("preference")
        advanceUntilIdle()

        assertEquals(true, viewModel.uiState.value.searchFailed)
        assertEquals(null, viewModel.uiState.value.searchResults)
        assertNotNull(viewModel.uiState.value.error)
    }

    @Test
    fun exportWritesEncryptedBytesAndReportsSaveCompletion() = runTest(dispatcher) {
        advanceUntilIdle()
        val recoveryKey = "user-owned recovery phrase".toCharArray()

        viewModel.exportArchive("content://backup/export", recoveryKey)
        advanceUntilIdle()

        assertEquals(listOf(listOf<Byte>(1, 2, 3)), archiveFileStore.writtenArchives.map { it.toList() })
        assertTrue(recoveryKey.all { it == '\u0000' })
        assertEquals(false, viewModel.uiState.value.isExportingArchive)
        assertEquals(
            "Encrypted memory backup saved. Keep your recovery key separate from this file.",
            viewModel.uiState.value.message
        )
    }

    @Test
    fun restoreAddsRecordsAndRefreshesVisibleMemory() = runTest(dispatcher) {
        advanceUntilIdle()
        val restored = sampleRecord()
        archiveService.recordsToRestore = listOf(restored)

        viewModel.restoreArchive("content://backup/import", "user-owned recovery phrase".toCharArray())
        advanceUntilIdle()

        assertEquals(restored, repository.get(restored.id))
        assertEquals(false, viewModel.uiState.value.isRestoringArchive)
        assertEquals(
            "Restored 1 memories. Existing records were not overwritten.",
            viewModel.uiState.value.message
        )
    }

    @Test
    fun restoreConflictLeavesExistingMemoryUnchanged() = runTest(dispatcher) {
        val existing = sampleRecord()
        repository.create(existing)
        archiveService.recordsToRestore = listOf(
            existing.appendRevision("Conflicting imported revision", 200, provenance(200))
        )
        advanceUntilIdle()

        viewModel.restoreArchive("content://backup/import", "user-owned recovery phrase".toCharArray())
        advanceUntilIdle()

        assertEquals("Original preference", repository.get(existing.id)?.content)
        assertTrue(viewModel.uiState.value.error?.contains("No records were imported or overwritten.") == true)
    }

    private fun sampleRecord(): MemoryRecord {
        val provenance = provenance(100L)
        return MemoryRecord(
            id = "memory-test",
            category = MemoryCategory.PROFILE,
            content = "Original preference",
            createdAtEpochMillis = 100L,
            updatedAtEpochMillis = 100L,
            provenance = provenance,
            revisions = listOf(
                MemoryRevision(1, "Original preference", 100L, provenance)
            )
        )
    }

    private fun provenance(time: Long) = MemoryProvenance(
        sourceType = MemorySourceType.USER_PROVIDED,
        sourceId = "test-source",
        capturedAtEpochMillis = time
    )

    private class FakeMemoryArchiveFileStore : MemoryArchiveFileStore {
        var archiveToRead: ByteArray = byteArrayOf(9, 8, 7)
        val writtenArchives = mutableListOf<ByteArray>()

        override suspend fun write(destination: String, archive: ByteArray) {
            writtenArchives += archive.copyOf()
        }

        override suspend fun read(source: String): ByteArray = archiveToRead.copyOf()
    }

    private class FakeMemoryArchiveService(
        private val repository: FakeMemoryRepository
    ) : MemoryArchiveService {
        var recordsToRestore: List<MemoryRecord> = emptyList()

        override suspend fun createArchive(
            recoveryKey: CharArray,
            createdAtEpochMillis: Long
        ): ByteArray {
            recoveryKey.fill('\u0000')
            return byteArrayOf(1, 2, 3)
        }

        override suspend fun restoreArchive(archive: ByteArray, recoveryKey: CharArray): Int {
            try {
                repository.importAll(recordsToRestore)
                return recordsToRestore.size
            } finally {
                recoveryKey.fill('\u0000')
            }
        }
    }

    private class FakeMemoryRepository : MemoryRepository {
        val records = mutableListOf<MemoryRecord>()
        var failSearch = false

        override suspend fun create(record: MemoryRecord) {
            require(records.none { it.id == record.id })
            records += record
        }

        override suspend fun get(id: String): MemoryRecord? =
            records.firstOrNull { it.id == id }

        override suspend fun recent(limit: Int): List<MemoryRecord> =
            records.sortedByDescending { it.updatedAtEpochMillis }.take(limit)

        override suspend fun search(query: String, limit: Int): List<MemoryRecord> {
            check(!failSearch) { "Simulated search failure" }
            val terms = query.trim().lowercase().split(Regex("\\s+")).filter(String::isNotBlank)
            if (terms.isEmpty()) return emptyList()
            return records.sortedByDescending { it.updatedAtEpochMillis }
                .filter { record -> terms.all { term -> record.content.lowercase().contains(term) } }
                .take(limit)
        }

        override suspend fun exportAll(): List<MemoryRecord> = records.toList()

        override suspend fun importAll(records: List<MemoryRecord>) {
            require(records.map { it.id }.distinct().size == records.size)
            val conflicts = records.filter { imported -> this.records.any { it.id == imported.id } }
            if (conflicts.isNotEmpty()) {
                throw MemoryImportConflictException(conflicts.map { it.id })
            }
            this.records.addAll(records)
        }

        override suspend fun appendRevision(
            id: String,
            expectedRevision: Int,
            content: String,
            recordedAtEpochMillis: Long,
            provenance: MemoryProvenance
        ): MemoryRecord {
            val index = records.indexOfFirst { it.id == id }
            require(index >= 0)
            val current = records[index]
            check(current.revisions.last().revision == expectedRevision)
            return current.appendRevision(content, recordedAtEpochMillis, provenance)
                .also { records[index] = it }
        }
    }
}
