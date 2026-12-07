package com.irminsul.codex.data.agent

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

@Dao
interface AgentDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAgent(agent: AgentProfileRecord)

    @Update
    suspend fun updateAgent(agent: AgentProfileRecord): Int

    @Query("SELECT * FROM agent_profiles WHERE id = :id")
    suspend fun getAgent(id: String): AgentProfileRecord?

    @Query("SELECT * FROM agent_profiles ORDER BY updatedAtEpochMillis DESC, id ASC LIMIT :limit")
    suspend fun listAgents(limit: Int): List<AgentProfileRecord>

    @Query("DELETE FROM agent_profiles WHERE id = :id")
    suspend fun deleteAgent(id: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRun(run: AgentRunRecord)

    @Update
    suspend fun updateRun(run: AgentRunRecord): Int

    @Query("SELECT * FROM agent_runs WHERE id = :id")
    suspend fun getRun(id: String): AgentRunRecord?

    @Query("SELECT * FROM agent_runs WHERE (:agentId IS NULL OR agentId = :agentId) ORDER BY createdAtEpochMillis DESC, id ASC LIMIT :limit")
    suspend fun listRuns(agentId: String?, limit: Int): List<AgentRunRecord>
}
