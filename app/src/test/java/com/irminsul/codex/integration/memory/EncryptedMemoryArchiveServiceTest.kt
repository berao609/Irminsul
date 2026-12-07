package com.irminsul.codex.integration.memory

import com.irminsul.codex.domain.memory.MemoryArchiveService
import com.irminsul.codex.domain.memory.MemoryCategory
import com.irminsul.codex.domain.memory.MemoryImportConflictException
import com.irminsul.codex.domain.memory.MemoryProvenance
import com.irminsul.codex.domain.memory.MemoryRecord
import com.irminsul.codex.domain.memory.MemoryRepository
import com.irminsul.codex.domain.memory.MemoryRevision
import com.irminsul.codex.domain.memory.MemorySourceType
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EncryptedMemoryArchiveServiceTest {

    @Test
    fun archiveRestoresAllRecordsAndRevisionHistoryAcrossRepositories() = runTest {
        val source = FakeMemoryRepository()
        val original = sampleRecord().appendRevision(
            "Updated content",
            200,
            provenance(200)
        )
        source.create(original)
        val destination = FakeMemoryRepository()
        val service = EncryptedMemoryArchiveService(source)
        val restoreService = EncryptedMemoryArchiveService(destination)
        val exportKey = RECOVERY_KEY.toCharArray()

        val archive = service.createArchive(exportKey, 300)
        val restoredCount = restoreService.restoreArchive(archive, RECOVERY_KEY.toCharArray())

        assertEquals(1, restoredCount)
        assertEquals(listOf(original), destination.exportAll())
        assertTrue(exportKey.all { it == '\u0000' })
    }

    @Test
    fun incorrectRecoveryKeyDoesNotImportAnythingAndIsCleared() = runTest {
        val source = FakeMemoryRepository().apply { create(sampleRecord()) }
        val destination = FakeMemoryRepository()
        val archive = EncryptedMemoryArchiveService(source)
            .createArchive(RECOVERY_KEY.toCharArray(), 300)
        val wrongKey = "incorrect-recovery-key".toCharArray()

        assertThrows(MemoryArchiveException::class.java) {
            kotlinx.coroutines.runBlocking {
                EncryptedMemoryArchiveService(destination)
                    .restoreArchive(archive, wrongKey)
            }
        }

        assertTrue(destination.exportAll().isEmpty())
        assertTrue(wrongKey.all { it == '\u0000' })
    }

    @Test
    fun conflictingIdsRejectEntireRestoreWithoutOverwritingExistingRecords() = runTest {
        val source = FakeMemoryRepository().apply { create(sampleRecord()) }
        val destination = FakeMemoryRepository().apply {
            create(sampleRecord().copy(content = "Existing local content").let { record ->
                record.copy(revisions = listOf(
                    MemoryRevision(1, record.content, record.createdAtEpochMillis, record.provenance)
                ))
            })
        }
        val archive = EncryptedMemoryArchiveService(source)
            .createArchive(RECOVERY_KEY.toCharArray(), 300)

        assertThrows(MemoryImportConflictException::class.java) {
            kotlinx.coroutines.runBlocking {
                EncryptedMemoryArchiveService(destination)
                    .restoreArchive(archive, RECOVERY_KEY.toCharArray())
            }
        }

        assertEquals(1, destination.exportAll().size)
        assertEquals("Existing local content", destination.get("archive-test")?.content)
    }

    private fun sampleRecord() = MemoryRecord(
        id = "archive-test",
        category = MemoryCategory.KNOWLEDGE,
        content = "Original content",
        createdAtEpochMillis = 100,
        updatedAtEpochMillis = 100,
        provenance = provenance(100)
    )

    private fun provenance(time: Long) = MemoryProvenance(
        sourceType = MemorySourceType.USER_PROVIDED,
        sourceId = "archive-service-test",
        capturedAtEpochMillis = time
    )

    private class FakeMemoryRepository : MemoryRepository {
        private val records = mutableListOf<MemoryRecord>()

        override suspend fun create(record: MemoryRecord) {
            require(records.none { it.id == record.id })
            records += record
        }

        override suspend fun get(id: String): MemoryRecord? = records.firstOrNull { it.id == id }

        override suspend fun recent(limit: Int): List<MemoryRecord> = records.take(limit)

        override suspend fun search(query: String, limit: Int): List<MemoryRecord> =
            records.filter { it.content.contains(query, ignoreCase = true) }.take(limit)

        override suspend fun exportAll(): List<MemoryRecord> = records.toList()

        override suspend fun importAll(records: List<MemoryRecord>) {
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
            val updated = records[index].appendRevision(content, recordedAtEpochMillis, provenance)
            records[index] = updated
            return updated
        }
    }

    companion object {
        private const val RECOVERY_KEY = "user-owned recovery phrase"
    }
}
