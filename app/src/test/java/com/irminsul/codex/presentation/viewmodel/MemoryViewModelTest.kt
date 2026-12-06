package com.irminsul.codex.presentation.viewmodel

import com.irminsul.codex.domain.memory.MemoryCategory
import com.irminsul.codex.domain.memory.MemoryProvenance
import com.irminsul.codex.domain.memory.MemoryRecord
import com.irminsul.codex.domain.memory.MemoryRepository
import com.irminsul.codex.domain.memory.MemoryRevision
import com.irminsul.codex.domain.memory.MemorySourceType
import com.irminsul.codex.domain.memory.MemoryStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MemoryViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var repository: FakeMemoryRepository
    private lateinit var viewModel: MemoryViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        repository = FakeMemoryRepository()
        viewModel = MemoryViewModel(repository)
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

    private fun sampleRecord(): MemoryRecord {
        val provenance = MemoryProvenance(
            sourceType = MemorySourceType.USER_PROVIDED,
            sourceId = "test-source",
            capturedAtEpochMillis = 100L
        )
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
            require(records.none { imported -> this.records.any { it.id == imported.id } })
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
