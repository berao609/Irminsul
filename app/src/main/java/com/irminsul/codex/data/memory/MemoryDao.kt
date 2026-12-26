package com.irminsul.codex.data.memory

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update

@Dao
interface MemoryDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRecord(record: MemoryRecordEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRevisions(revisions: List<MemoryRevisionEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRevision(revision: MemoryRevisionEntity)

    @Update
    suspend fun updateRecord(record: MemoryRecordEntity): Int

    @Transaction
    @Query("SELECT * FROM memory_records WHERE id = :id")
    suspend fun getRecordWithRevisions(id: String): MemoryRecordWithRevisions?

    @Transaction
    @Query(
        """
        SELECT * FROM memory_records
        ORDER BY updatedAtEpochMillis DESC, id ASC
        LIMIT :limit
        """
    )
    suspend fun getRecentRecordsWithRevisions(limit: Int): List<MemoryRecordWithRevisions>

    @Transaction
    @Query("SELECT * FROM memory_records ORDER BY updatedAtEpochMillis DESC, id ASC")
    suspend fun getAllRecordsWithRevisions(): List<MemoryRecordWithRevisions>

    @Query(
        """
        SELECT * FROM memory_records
        ORDER BY updatedAtEpochMillis DESC, id ASC
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun getRecordsPageWithRevisions(limit: Int, offset: Int): List<MemoryRecordWithRevisions>

    /**
     * Room holds one read transaction across every bounded page. This prevents
     * inserts/updates from shifting OFFSET boundaries during a semantic scan.
     */
    @Transaction
    suspend fun getAllRecordsInPages(pageSize: Int): List<MemoryRecordWithRevisions> {
        require(pageSize in 1..100)
        val records = mutableListOf<MemoryRecordWithRevisions>()
        var offset = 0
        while (true) {
            val page = getRecordsPageWithRevisions(pageSize, offset)
            records.addAll(page)
            if (page.size < pageSize) return records
            offset += page.size
        }
    }

    @Query("SELECT id FROM memory_records WHERE id IN (:ids)")
    suspend fun getExistingRecordIds(ids: List<String>): List<String>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRecords(records: List<MemoryRecordEntity>)

    @Transaction
    suspend fun importRecords(
        records: List<MemoryRecordEntity>,
        revisions: List<MemoryRevisionEntity>
    ): List<String> {
        if (records.isEmpty()) return emptyList()
        val conflicts = records.map { it.id }.chunked(500).flatMap { getExistingRecordIds(it) }
        if (conflicts.isNotEmpty()) return conflicts
        insertRecords(records)
        insertRevisions(revisions)
        return emptyList()
    }

    @Query("SELECT MAX(revision) FROM memory_revisions WHERE recordId = :recordId")
    suspend fun latestRevisionNumber(recordId: String): Int?

    @Transaction
    suspend fun insert(record: MemoryRecordEntity, revisions: List<MemoryRevisionEntity>) {
        insertRecord(record)
        insertRevisions(revisions)
    }

    @Transaction
    suspend fun appendRevision(
        record: MemoryRecordEntity,
        revision: MemoryRevisionEntity,
        expectedRevision: Int
    ): Boolean {
        val actualRevision = latestRevisionNumber(record.id) ?: return false
        if (actualRevision != expectedRevision) return false

        insertRevision(revision)
        check(updateRecord(record) == 1) {
            "The memory record disappeared while its revision was being appended."
        }
        return true
    }
}
