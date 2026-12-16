package com.irminsul.codex.data.agent

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AgentSpecialistPreferenceDao {
    @Query("SELECT * FROM agent_specialist_preferences WHERE specialistId = :specialistId")
    suspend fun get(specialistId: String): AgentSpecialistPreferenceEntity?

    @Query("SELECT * FROM agent_specialist_preferences ORDER BY specialistId ASC")
    fun observeAll(): Flow<List<AgentSpecialistPreferenceEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(preference: AgentSpecialistPreferenceEntity)

    @Query("DELETE FROM agent_specialist_preferences WHERE specialistId = :specialistId")
    suspend fun delete(specialistId: String): Int
}
