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
