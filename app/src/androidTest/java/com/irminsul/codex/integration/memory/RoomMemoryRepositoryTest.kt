package com.irminsul.codex.integration.memory

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.irminsul.codex.data.memory.IrminsulDatabase
import com.irminsul.codex.domain.memory.MemoryCategory
import com.irminsul.codex.domain.memory.MemoryProvenance
import com.irminsul.codex.domain.memory.MemoryRecord
import com.irminsul.codex.domain.memory.MemoryRepository
import com.irminsul.codex.domain.memory.MemoryRevision
import com.irminsul.codex.domain.memory.MemorySourceType
import com.irminsul.codex.domain.memory.MemoryStatus
import com.irminsul.codex.domain.memory.MemoryRevisionConflictException
import com.irminsul.codex.domain.memory.MemoryImportConflictException
import com.irminsul.codex.integration.security.MemoryRecordCipher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.util.UUID

class RoomMemoryRepositoryTest {
    private lateinit var database: IrminsulDatabase
    private lateinit var repository: RoomMemoryRepository
    private lateinit var memoryCipher: MemoryRecordCipher

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(
            context,
            IrminsulDatabase::class.java
        ).build()
        memoryCipher = MemoryRecordCipher(context)
        repository = RoomMemoryRepository(database.memoryDao(), memoryCipher)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun createAndRetrievePreservesProvenanceAndRevisionHistory() = runBlocking {
        val record = sampleRecord()
        repository.create(record)
        val stored = database.memoryDao().getRecordWithRevisions(record.id)
        assertFalse(stored!!.record.encryptedPayload.contains(record.content))
        assertFalse(stored.revisions.any { it.encryptedPayload.contains(record.content) })

        val retrieved = repository.get(record.id)

        assertEquals(record, retrieved)
        assertEquals(MemorySourceType.USER_PROVIDED, retrieved?.provenance?.sourceType)
        assertEquals(1, retrieved?.revisions?.size)
        assertEquals("Original preference", retrieved?.revisions?.single()?.content)
    }

    @Test
    fun duplicateRecordIdIsRejectedWithoutReplacingExistingMemory() = runBlocking {
        val original = sampleRecord()
        repository.create(original)

        assertThrows(SQLiteConstraintException::class.java) {
            runBlocking { repository.create(sampleRecord()) }
        }

        assertEquals(original, repository.get(original.id))
    }

    @Test
    fun appendingRevisionPreservesHistoryAndUpdatesCurrentRecord() = runBlocking {
        val original = sampleRecord()
        repository.create(original)
        val newProvenance = MemoryProvenance(
            sourceType = MemorySourceType.USER_PROVIDED,
            sourceId = "conversation-2",
            capturedAtEpochMillis = 200L,
            confidence = 1f
        )

        val updated = repository.appendRevision(
            id = original.id,
            expectedRevision = 1,
            content = "Updated preference",
            recordedAtEpochMillis = 200L,
            provenance = newProvenance
        )

        assertEquals("Updated preference", updated.content)
        assertEquals(2, updated.revisions.size)
        assertEquals("Original preference", updated.revisions[0].content)
        assertEquals("Updated preference", updated.revisions[1].content)
        assertEquals(newProvenance, updated.provenance)
        assertEquals(updated, repository.get(original.id))
    }

    @Test
    fun staleRevisionCannotOverwriteNewerMemory() = runBlocking {
        val original = sampleRecord()
        repository.create(original)
        repository.appendRevision(
            id = original.id,
            expectedRevision = 1,
            content = "Newer content",
            recordedAtEpochMillis = 200L,
            provenance = original.provenance
        )

        val conflict = assertThrows(MemoryRevisionConflictException::class.java) {
            runBlocking {
                repository.appendRevision(
                    id = original.id,
                    expectedRevision = 1,
                    content = "Stale overwrite",
                    recordedAtEpochMillis = 300L,
                    provenance = original.provenance
                )
            }
        }

        assertEquals(1, conflict.expectedRevision)
        assertEquals("Newer content", repository.get(original.id)?.content)
        assertEquals(2, repository.get(original.id)?.revisions?.size)
    }

    @Test
    fun recentRecordsAreOrderedByUpdateTimeAndBounded() = runBlocking {
        val first = sampleRecord(id = "first", createdAt = 100L)
        val second = sampleRecord(id = "second", createdAt = 200L)
        repository.create(first)
        repository.create(second)

        val recent = repository.recent(limit = 1)

        assertEquals(1, recent.size)
        assertEquals("second", recent.single().id)
    }


    @Test
    fun pagedExportReadsEveryMemoryRecordBeyondOnePageInStableOrder() = runBlocking {
        val records = (0 until 235).map { index ->
            sampleRecord(
                id = "paged-$index",
                createdAt = index.toLong(),
                content = "Memory record $index"
            )
        }
        repository.importAll(records)

        val paged = repository.exportAllPaged(pageSize = 37)

        assertEquals(235, paged.size)
        assertEquals(
            records.sortedWith(compareByDescending<MemoryRecord> { it.updatedAtEpochMillis }.thenBy { it.id })
                .map { it.id },
            paged.map { it.id }
        )
    }

    @Test
    fun searchIsCaseInsensitiveMatchesAllTermsAndReturnsNoResultsForBlankQuery() = runBlocking {
        repository.create(sampleRecord())
        assertEquals(listOf("memory-1"), repository.search("ORIGINAL preference").map { it.id })
        assertEquals(emptyList<MemoryRecord>(), repository.search("original absent"))
        assertEquals(emptyList<MemoryRecord>(), repository.search("   "))
    }

    @Test
    fun searchUsesWholeTokensRatherThanSubstringMatches() = runBlocking {
        repository.create(sampleRecord(content = "Retrieval quality uses whole tokens."))

        assertEquals(emptyList<MemoryRecord>(), repository.search("trieve"))
        assertEquals(listOf("memory-1"), repository.search("retrieval").map { it.id })
    }

    @Test
    fun searchScansOnlyTheNewestMaximumPage() = runBlocking {
        repository.create(sampleRecord(id = "oldest", createdAt = 1L))
        for (index in 1..MemoryRepository.MAX_PAGE_SIZE) {
            repository.create(sampleRecord(id = "record-$index", createdAt = index.toLong() + 1L, content = "unrelated note"))
        }
        assertEquals(emptyList<MemoryRecord>(), repository.search("original"))
    }

    @Test
    fun searchRejectsAnInvalidResultLimit() {
        runBlocking {
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { repository.search("original", MemoryRepository.MAX_PAGE_SIZE + 1) }
            }
        }
    }

    @Test
    fun fileBackedDatabaseRetainsMemoryAfterReopen() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "memory-test-${UUID.randomUUID()}.db"
        var fileDatabase = Room.databaseBuilder(
            context,
            IrminsulDatabase::class.java,
            databaseName
        ).build()

        try {
            val fileRepository = RoomMemoryRepository(fileDatabase.memoryDao(), memoryCipher)
            val record = sampleRecord(id = "persisted-memory")
            fileRepository.create(record)
            fileDatabase.close()

            fileDatabase = Room.databaseBuilder(
                context,
                IrminsulDatabase::class.java,
                databaseName
            ).build()
            val reopenedRepository = RoomMemoryRepository(fileDatabase.memoryDao(), memoryCipher)

            assertEquals(record, reopenedRepository.get(record.id))
        } finally {
            fileDatabase.close()
            context.deleteDatabase(databaseName)
        }
    }

    @Test
    fun invalidPageSizeIsRejected() {
        runBlocking {
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { repository.recent(limit = 0) }
            }
        }
    }

    @Test
    fun exportAndImportPreserveCompleteHistoryAndDoNotReplaceExistingRecords() = runBlocking {
        val original = sampleRecord(id = "portable-record")
        repository.create(original)
        val revised = repository.appendRevision(
            id = original.id,
            expectedRevision = 1,
            content = "Portable revised preference",
            recordedAtEpochMillis = 200L,
            provenance = original.provenance.copy(capturedAtEpochMillis = 200L)
        )

        val exported = repository.exportAll()
        val targetDatabase = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            IrminsulDatabase::class.java
        ).build()
        try {
            val target = RoomMemoryRepository(targetDatabase.memoryDao(), memoryCipher)
            target.importAll(exported)
            assertEquals(listOf(revised), target.exportAll())
            assertEquals(revised, target.get(original.id))
        } finally {
            targetDatabase.close()
        }
    }

    @Test
    fun importCollisionIsAtomicAndLeavesExistingAndUnrelatedRecordsUntouched() = runBlocking {
        val existing = sampleRecord(id = "collision", content = "Keep this original")
        repository.create(existing)
        val other = sampleRecord(id = "new-record", content = "Must not be partially imported")
        val conflict = assertThrows(MemoryImportConflictException::class.java) {
            runBlocking { repository.importAll(listOf(other, existing.appendRevision("overwrite attempt", 200L, existing.provenance.copy(capturedAtEpochMillis = 200L)))) }
        }

        assertEquals(listOf(existing.id), conflict.conflictingIds)
        assertEquals(existing, repository.get(existing.id))
        assertEquals(null, repository.get(other.id))
        assertEquals(listOf(existing), repository.exportAll())
    }

    @Test
    fun importWithDuplicateIdsIsRejectedBeforeDatabaseMutation() = runBlocking {
        val record = sampleRecord(id = "duplicate-import")
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repository.importAll(listOf(record, record)) }
        }
        assertEquals(emptyList<MemoryRecord>(), repository.exportAll())
    }

    private fun sampleRecord(
        id: String = "memory-1",
        createdAt: Long = 100L,
        content: String = "Original preference"
    ): MemoryRecord {
        val provenance = MemoryProvenance(
            sourceType = MemorySourceType.USER_PROVIDED,
            sourceId = "conversation-1",
            capturedAtEpochMillis = createdAt,
            confidence = 1f
        )
        return MemoryRecord(
            id = id,
            category = MemoryCategory.PROFILE,
            content = content,
            createdAtEpochMillis = createdAt,
            updatedAtEpochMillis = createdAt,
            provenance = provenance,
            status = MemoryStatus.ACCEPTED,
            revisions = listOf(
                MemoryRevision(
                    revision = 1,
                    content = content,
                    recordedAtEpochMillis = createdAt,
                    provenance = provenance
                )
            )
        )
    }
}
