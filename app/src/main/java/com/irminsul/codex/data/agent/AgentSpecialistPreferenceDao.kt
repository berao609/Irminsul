package com.irminsul.codex.data.agent

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface AgentSpecialistPreferenceDao {
    @Query("SELECT * FROM agent_specialist_preferences WHERE specialistId = :specialistId")
    suspend fun get(specialistId: String): AgentSpecialistPreferenceEntity?

    @Query("SELECT * FROM agent_specialist_preferences ORDER BY specialistId ASC")
    fun observeAll(): Flow<List<AgentSpecialistPreferenceEntity>>

    @Query("""
        UPDATE agent_specialist_preferences
        SET enabled = :enabled, updatedAtEpochMillis = :updatedAtEpochMillis
        WHERE specialistId = :specialistId
          AND updatedAtEpochMillis <= :updatedAtEpochMillis
    """)
    suspend fun updateIfNotStale(
        specialistId: String,
        enabled: Boolean,
        updatedAtEpochMillis: Long
    ): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfMissing(entity: AgentSpecialistPreferenceEntity): Long

    /** Atomically inserts a missing preference or updates it only when its timestamp is current. */
    @Transaction
    suspend fun upsertIfNotStale(
        specialistId: String,
        enabled: Boolean,
        updatedAtEpochMillis: Long
    ): Boolean {
        if (updateIfNotStale(specialistId, enabled, updatedAtEpochMillis) > 0) return true
        val insertedRowId = insertIfMissing(
            AgentSpecialistPreferenceEntity(specialistId, enabled, updatedAtEpochMillis)
        )
        return insertedRowId != -1L
    }

    @Query("DELETE FROM agent_specialist_preferences WHERE specialistId = :specialistId")
    suspend fun delete(specialistId: String): Int
}
