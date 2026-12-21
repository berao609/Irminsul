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

    @Query("""
        UPDATE agent_runs
        SET status = :newStatus,
            finishedAtEpochMillis = :finishedAtEpochMillis,
            encryptedPayload = :encryptedPayload
        WHERE id = :id
          AND agentId = :agentId
          AND createdAtEpochMillis = :createdAtEpochMillis
          AND status = :expectedStatus
    """)
    suspend fun updateRunIfStatus(
        id: String,
        agentId: String,
        createdAtEpochMillis: Long,
        expectedStatus: String,
        newStatus: String,
        finishedAtEpochMillis: Long?,
        encryptedPayload: String
    ): Int


    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertExecutionStep(step: AgentExecutionStepRecord)

    @Query("SELECT * FROM agent_execution_steps WHERE id = :id")
    suspend fun getExecutionStep(id: String): AgentExecutionStepRecord?

    @Query("""
        UPDATE agent_execution_steps
        SET status = :newStatus,
            updatedAtEpochMillis = :updatedAtEpochMillis,
            encryptedPayload = :encryptedPayload
        WHERE id = :id
          AND runId = :runId
          AND idempotencyKey = :idempotencyKey
          AND status = :expectedStatus
          AND encryptedPayload = :expectedEncryptedPayload
    """)
    suspend fun updateExecutionStepIfStatus(
        id: String,
        runId: String,
        idempotencyKey: String,
        expectedStatus: String,
        expectedEncryptedPayload: String,
        newStatus: String,
        updatedAtEpochMillis: Long,
        encryptedPayload: String
    ): Int

    @Query("SELECT * FROM agent_execution_steps WHERE runId = :runId ORDER BY sequence ASC LIMIT :limit")
    suspend fun listExecutionSteps(runId: String, limit: Int): List<AgentExecutionStepRecord>

    @Query("SELECT * FROM agent_runs WHERE id = :id")
    suspend fun getRun(id: String): AgentRunRecord?

    @Query("SELECT * FROM agent_runs WHERE (:agentId IS NULL OR agentId = :agentId) ORDER BY createdAtEpochMillis DESC, id ASC LIMIT :limit")
    suspend fun listRuns(agentId: String?, limit: Int): List<AgentRunRecord>
}
