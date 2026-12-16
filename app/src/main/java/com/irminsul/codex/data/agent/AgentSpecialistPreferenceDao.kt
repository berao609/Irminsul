package com.irminsul.codex.data.agent

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AgentSpecialistPreferenceDao {
    @Query("SELECT * FROM agent_specialist_preferences WHERE specialistId = :specialistId")
    suspend fun get(specialistId: String): AgentSpecialistPreferenceEntity?

    @Query("SELECT * FROM agent_specialist_preferences ORDER BY specialistId ASC")
    fun observeAll(): Flow<List<AgentSpecialistPreferenceEntity>>

    @Query("""
        INSERT INTO agent_specialist_preferences (specialistId, enabled, updatedAtEpochMillis)
        VALUES (:specialistId, :enabled, :updatedAtEpochMillis)
        ON CONFLICT(specialistId) DO UPDATE SET
            enabled = excluded.enabled,
            updatedAtEpochMillis = excluded.updatedAtEpochMillis
        WHERE excluded.updatedAtEpochMillis >= agent_specialist_preferences.updatedAtEpochMillis
    """)
    suspend fun upsertIfNotStale(
        specialistId: String,
        enabled: Boolean,
        updatedAtEpochMillis: Long
    ): Int

    @Query("DELETE FROM agent_specialist_preferences WHERE specialistId = :specialistId")
    suspend fun delete(specialistId: String): Int
}
