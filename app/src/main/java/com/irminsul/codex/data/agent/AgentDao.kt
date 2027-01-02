package com.irminsul.codex.data.agent

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Transaction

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

    @Query("""
        DELETE FROM agent_profiles
        WHERE id = :id
          AND NOT EXISTS (
              SELECT 1
              FROM agent_runs
              INNER JOIN agent_run_ownership
                  ON agent_run_ownership.runId = agent_runs.id
              WHERE agent_runs.agentId = :id
                AND agent_run_ownership.ownerTokenHash IS NOT NULL
                AND agent_run_ownership.leaseExpiresAtEpochMillis > :nowEpochMillis
          )
          AND NOT EXISTS (
              SELECT 1
              FROM agent_runs
              WHERE agent_runs.agentId = :id
                AND (
                    agent_runs.status IN ('QUEUED', 'RUNNING')
                    OR EXISTS (
                        SELECT 1
                        FROM agent_execution_steps
                        WHERE agent_execution_steps.runId = agent_runs.id
                          AND agent_execution_steps.status IN (
                              'PREPARED',
                              'AWAITING_APPROVAL',
                              'APPROVED',
                              'EXECUTING',
                              'OUTCOME_UNKNOWN',
                              'RECOVERY_PENDING'
                          )
                    )
                )
          )
    """)
    suspend fun deleteAgentIfNoActiveOrUnresolvedExecution(id: String, nowEpochMillis: Long): Int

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
          AND NOT EXISTS (
              SELECT 1 FROM agent_run_ownership WHERE runId = :id
          )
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



    @Query("""
        INSERT INTO agent_effect_reconciliation_receipts
            (observationId, idempotencyKey, runId, stepId, callId, adapterId, outcome, observedAtEpochMillis, encryptedPayload, adapterVersion, requestFingerprintSha256, resourceIdentitySha256, providerConfigurationFingerprintSha256, credentialGenerationReference)
        SELECT :observationId, :idempotencyKey, :runId, :stepId, :callId, :adapterId, :outcome, :observedAtEpochMillis, :encryptedPayload, :adapterVersion, :requestFingerprintSha256, :resourceIdentitySha256, :providerConfigurationFingerprintSha256, :credentialGenerationReference
        WHERE EXISTS (
            SELECT 1 FROM agent_run_ownership
            WHERE runId = :runId
              AND ownerTokenHash = :ownerTokenHash
              AND fencingGeneration = :fencingGeneration
              AND leaseExpiresAtEpochMillis > :nowEpochMillis
              AND heartbeatAtEpochMillis = :expectedHeartbeatAtEpochMillis
                AND heartbeatAtEpochMillis <= :nowEpochMillis
        )
        AND EXISTS (
            SELECT 1 FROM agent_execution_steps
            WHERE id = :stepId AND runId = :runId AND toolCallId = :callId
              AND idempotencyKey = :idempotencyKey AND status = 'OUTCOME_UNKNOWN'
              AND resourceIdentitySha256 = :resourceIdentitySha256
              AND resourceIdentitySha256 IS NOT NULL
              AND providerConfigurationFingerprintSha256 = :providerConfigurationFingerprintSha256
              AND credentialGenerationReference = :credentialGenerationReference
              AND providerConfigurationFingerprintSha256 IS NOT NULL
              AND credentialGenerationReference IS NOT NULL
        )
        AND EXISTS (SELECT 1 FROM agent_runs WHERE id = :runId AND status IN ('RUNNING', 'FAILED', 'INTERRUPTED', 'LEASE_EXPIRED', 'CANCELLED'))
    """)
    suspend fun insertEffectReconciliationReceiptOwned(
        observationId: String,
        idempotencyKey: String,
        runId: String,
        stepId: String,
        callId: String,
        adapterId: String,
        outcome: String,
        observedAtEpochMillis: Long,
        encryptedPayload: String,
        adapterVersion: String?,
        requestFingerprintSha256: String?,
        resourceIdentitySha256: String?,
        providerConfigurationFingerprintSha256: String?,
        credentialGenerationReference: String?,
        ownerTokenHash: String,
        fencingGeneration: Long,
        nowEpochMillis: Long,
        expectedHeartbeatAtEpochMillis: Long
    ): Long

    @Query("SELECT * FROM agent_effect_reconciliation_receipts WHERE idempotencyKey = :idempotencyKey ORDER BY observedAtEpochMillis DESC, rowid DESC LIMIT 1")
    suspend fun getEffectReconciliationReceipt(idempotencyKey: String): AgentEffectReconciliationReceiptRecord?

    @Query("SELECT * FROM agent_effect_reconciliation_receipts WHERE observationId = :observationId")
    suspend fun getEffectReconciliationObservation(observationId: String): AgentEffectReconciliationReceiptRecord?

    @Query("SELECT * FROM agent_effect_reconciliation_receipts WHERE runId = :runId ORDER BY observedAtEpochMillis ASC, rowid ASC LIMIT :limit")
    suspend fun listEffectReconciliationReceipts(runId: String, limit: Int): List<AgentEffectReconciliationReceiptRecord>

    @Query("""
        INSERT INTO agent_execution_steps
            (id, runId, sequence, toolCallId, idempotencyKey, status,
             createdAtEpochMillis, updatedAtEpochMillis, encryptedPayload, resourceIdentitySha256, providerConfigurationFingerprintSha256, credentialGenerationReference)
        SELECT :id, :runId, :sequence, :toolCallId, :idempotencyKey, :status,
               :createdAtEpochMillis, :updatedAtEpochMillis, :encryptedPayload, :resourceIdentitySha256, :providerConfigurationFingerprintSha256, :credentialGenerationReference
        WHERE EXISTS (SELECT 1 FROM agent_runs WHERE id = :runId AND status = 'RUNNING')
          AND NOT EXISTS (
              SELECT 1 FROM agent_run_ownership WHERE runId = :runId
          )
    """)
    suspend fun insertExecutionStepIfUnowned(
        id: String,
        runId: String,
        sequence: Int,
        toolCallId: String,
        idempotencyKey: String,
        status: String,
        createdAtEpochMillis: Long,
        updatedAtEpochMillis: Long,
        encryptedPayload: String,
        resourceIdentitySha256: String?,
        providerConfigurationFingerprintSha256: String?,
        credentialGenerationReference: String?
    ): Long

    @Query("""
        INSERT INTO agent_execution_steps
            (id, runId, sequence, toolCallId, idempotencyKey, status,
             createdAtEpochMillis, updatedAtEpochMillis, encryptedPayload, resourceIdentitySha256, providerConfigurationFingerprintSha256, credentialGenerationReference)
        SELECT :id, :runId, :sequence, :toolCallId, :idempotencyKey, :status,
               :createdAtEpochMillis, :updatedAtEpochMillis, :encryptedPayload, :resourceIdentitySha256, :providerConfigurationFingerprintSha256, :credentialGenerationReference
        WHERE EXISTS (
            SELECT 1 FROM agent_run_ownership
            WHERE runId = :runId
              AND ownerTokenHash = :ownerTokenHash
              AND fencingGeneration = :fencingGeneration
              AND leaseExpiresAtEpochMillis > :nowEpochMillis
              AND heartbeatAtEpochMillis = :expectedHeartbeatAtEpochMillis
                AND heartbeatAtEpochMillis <= :nowEpochMillis
        )
        AND EXISTS (SELECT 1 FROM agent_runs WHERE id = :runId AND status = 'RUNNING')
    """)
    suspend fun insertExecutionStepOwned(
        id: String,
        runId: String,
        sequence: Int,
        toolCallId: String,
        idempotencyKey: String,
        status: String,
        createdAtEpochMillis: Long,
        updatedAtEpochMillis: Long,
        encryptedPayload: String,
        resourceIdentitySha256: String?,
        providerConfigurationFingerprintSha256: String?,
        credentialGenerationReference: String?,
        ownerTokenHash: String,
        fencingGeneration: Long,
        nowEpochMillis: Long,
        expectedHeartbeatAtEpochMillis: Long
    ): Long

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
          AND resourceIdentitySha256 IS :resourceIdentitySha256
          AND providerConfigurationFingerprintSha256 IS :providerConfigurationFingerprintSha256
          AND credentialGenerationReference IS :credentialGenerationReference
          AND EXISTS (
              SELECT 1 FROM agent_runs WHERE id = :runId AND status = 'RUNNING'
          )
          AND NOT EXISTS (
              SELECT 1 FROM agent_run_ownership WHERE runId = :runId
          )
    """)
    suspend fun updateExecutionStepIfStatus(
        id: String,
        runId: String,
        idempotencyKey: String,
        expectedStatus: String,
        expectedEncryptedPayload: String,
        newStatus: String,
        updatedAtEpochMillis: Long,
        encryptedPayload: String,
        resourceIdentitySha256: String?,
        providerConfigurationFingerprintSha256: String?,
        credentialGenerationReference: String?
    ): Int

    @Query("SELECT * FROM agent_execution_steps WHERE runId = :runId ORDER BY sequence ASC LIMIT :limit")
    suspend fun listExecutionSteps(runId: String, limit: Int): List<AgentExecutionStepRecord>

    @Query("""
        SELECT COUNT(*)
        FROM agent_execution_steps
        WHERE runId = :runId
          AND (
              id = :id
              OR toolCallId = :toolCallId
              OR sequence = :sequence
              OR idempotencyKey = :idempotencyKey
          )
    """)
    suspend fun countExecutionStepIdentityCandidates(
        runId: String,
        id: String,
        toolCallId: String,
        sequence: Int,
        idempotencyKey: String
    ): Int

    @Query("SELECT * FROM agent_execution_steps WHERE runId = :runId AND toolCallId = :toolCallId LIMIT 1")
    suspend fun getExecutionStepByToolCallId(
        runId: String,
        toolCallId: String
    ): AgentExecutionStepRecord?

    @Query("SELECT MAX(sequence) FROM agent_execution_steps WHERE runId = :runId")
    suspend fun getMaxExecutionStepSequence(runId: String): Int?

    @Query("""
        SELECT EXISTS(
            SELECT 1 FROM agent_execution_steps
            WHERE runId = :runId
              AND status IN (
                  'OUTCOME_UNKNOWN', 'EXECUTING',
                  'PREPARED', 'AWAITING_APPROVAL', 'APPROVED', 'RECOVERY_PENDING'
              )
              AND (
                  status IN ('OUTCOME_UNKNOWN', 'EXECUTING')
                  OR resourceIdentitySha256 IS NULL
                  OR 1 = 1
              )
        )
    """)
    suspend fun hasRecoverableExecutionStep(runId: String): Boolean

    @Query("""
        SELECT EXISTS(
            SELECT 1 FROM agent_execution_steps
            WHERE runId = :runId
              AND status IN (
                  'OUTCOME_UNKNOWN', 'RECOVERY_PENDING', 'PREPARED',
                  'AWAITING_APPROVAL', 'APPROVED', 'EXECUTING',
                  'INTERRUPTED', 'LEASE_EXPIRED', 'CANCELLED'
              )
        )
    """)
    suspend fun hasUnresolvedExecutionStep(runId: String): Boolean

    @Query("""
        SELECT EXISTS(
            SELECT 1 FROM agent_execution_steps
            WHERE runId = :runId AND status = 'OUTCOME_CONFIRMED_FAILURE'
        )
    """)
    suspend fun hasConfirmedExternalFailure(runId: String): Boolean

    @Query("""
        SELECT * FROM agent_execution_steps
        WHERE runId = :runId AND sequence > :afterSequence
        ORDER BY sequence ASC
        LIMIT :limit
    """)
    suspend fun listExecutionStepsAfter(
        runId: String,
        afterSequence: Int,
        limit: Int
    ): List<AgentExecutionStepRecord>

    @Query("""
        INSERT OR IGNORE INTO agent_run_ownership
            (runId, ownerTokenHash, fencingGeneration, leaseExpiresAtEpochMillis, heartbeatAtEpochMillis)
        VALUES (:runId, NULL, 0, 0, 0)
    """)
    suspend fun ensureRunOwnershipRow(runId: String): Long

    /** Atomic claim/takeover. Exactly one competing worker can advance the generation. */
    @Query("""
        UPDATE agent_run_ownership
        SET ownerTokenHash = :ownerTokenHash,
            fencingGeneration = fencingGeneration + 1,
            leaseExpiresAtEpochMillis = :leaseExpiresAtEpochMillis,
            heartbeatAtEpochMillis = :nowEpochMillis
        WHERE runId = :runId
          AND (ownerTokenHash IS NULL OR leaseExpiresAtEpochMillis <= :nowEpochMillis)
          AND fencingGeneration < 9223372036854775807
          AND EXISTS (SELECT 1 FROM agent_runs WHERE id = :runId AND status IN ('QUEUED', 'RUNNING', 'FAILED', 'INTERRUPTED', 'LEASE_EXPIRED', 'CANCELLED'))
    """)
    suspend fun claimRunOwnershipIfExpired(
        runId: String,
        ownerTokenHash: String,
        nowEpochMillis: Long,
        leaseExpiresAtEpochMillis: Long
    ): Int


    @Query("""
        UPDATE agent_run_ownership
        SET ownerTokenHash = NULL,
            leaseExpiresAtEpochMillis = 0,
            heartbeatAtEpochMillis = CASE
                WHEN heartbeatAtEpochMillis > :releasedAtEpochMillis THEN heartbeatAtEpochMillis
                ELSE :releasedAtEpochMillis
            END
        WHERE runId = :runId
          AND EXISTS (
              SELECT 1 FROM agent_runs
              WHERE id = :runId
                AND status IN ('COMPLETED', 'FAILED', 'INTERRUPTED', 'CANCELLED', 'REJECTED', 'LEASE_EXPIRED')
          )
    """)
    suspend fun releaseTerminalRunOwnershipIfTerminal(
        runId: String,
        releasedAtEpochMillis: Long
    ): Int

    /** Cleanup-only release: never clear a lease that is still owned by any worker. */
    @Query("""
        UPDATE agent_run_ownership
        SET leaseExpiresAtEpochMillis = 0,
            heartbeatAtEpochMillis = CASE
                WHEN heartbeatAtEpochMillis > :releasedAtEpochMillis THEN heartbeatAtEpochMillis
                ELSE :releasedAtEpochMillis
            END
        WHERE runId = :runId
          AND ownerTokenHash IS NULL
          AND EXISTS (
              SELECT 1 FROM agent_runs
              WHERE id = :runId
                AND status IN ('COMPLETED', 'FAILED', 'INTERRUPTED', 'CANCELLED', 'REJECTED', 'LEASE_EXPIRED')
          )
    """)
    suspend fun releaseTerminalRunOwnershipIfUnowned(
        runId: String,
        releasedAtEpochMillis: Long
    ): Int

    @Query("SELECT * FROM agent_run_ownership WHERE runId = :runId")
    suspend fun getRunOwnership(runId: String): AgentRunOwnershipRecord?

    @Query("""
        UPDATE agent_run_ownership
        SET leaseExpiresAtEpochMillis = :leaseExpiresAtEpochMillis,
            heartbeatAtEpochMillis = :nowEpochMillis
        WHERE runId = :runId
          AND ownerTokenHash = :ownerTokenHash
          AND fencingGeneration = :fencingGeneration
          AND leaseExpiresAtEpochMillis > :nowEpochMillis
          AND heartbeatAtEpochMillis = :expectedHeartbeatAtEpochMillis
                AND heartbeatAtEpochMillis <= :nowEpochMillis
          AND EXISTS (SELECT 1 FROM agent_runs WHERE id = :runId AND status IN ('QUEUED', 'RUNNING', 'FAILED', 'INTERRUPTED', 'LEASE_EXPIRED', 'CANCELLED'))
    """)
    suspend fun renewRunOwnershipIfCurrent(
        runId: String,
        ownerTokenHash: String,
        fencingGeneration: Long,
        nowEpochMillis: Long,
        leaseExpiresAtEpochMillis: Long,
        expectedHeartbeatAtEpochMillis: Long
    ): Int

    @Query("""
        UPDATE agent_run_ownership
        SET ownerTokenHash = NULL,
            leaseExpiresAtEpochMillis = 0,
            heartbeatAtEpochMillis = :releasedAtEpochMillis
        WHERE runId = :runId
          AND ownerTokenHash = :ownerTokenHash
          AND fencingGeneration = :fencingGeneration
          AND leaseExpiresAtEpochMillis > :releasedAtEpochMillis
          AND heartbeatAtEpochMillis = :expectedHeartbeatAtEpochMillis
          AND heartbeatAtEpochMillis <= :releasedAtEpochMillis
    """)
    suspend fun releaseRunOwnershipIfCurrent(
        runId: String,
        ownerTokenHash: String,
        fencingGeneration: Long,
        releasedAtEpochMillis: Long,
        expectedHeartbeatAtEpochMillis: Long
    ): Int

    @Query("""
        SELECT EXISTS(
            SELECT 1 FROM agent_run_ownership
            WHERE runId = :runId
              AND ownerTokenHash = :ownerTokenHash
              AND fencingGeneration = :fencingGeneration
              AND leaseExpiresAtEpochMillis > :nowEpochMillis
              AND heartbeatAtEpochMillis = :expectedHeartbeatAtEpochMillis
                AND heartbeatAtEpochMillis <= :nowEpochMillis
        )
    """)
    suspend fun isCurrentRunOwner(
        runId: String,
        ownerTokenHash: String,
        fencingGeneration: Long,
        nowEpochMillis: Long,
        expectedHeartbeatAtEpochMillis: Long
    ): Boolean

    @Query("""
        SELECT agent_run_ownership.* FROM agent_run_ownership
        INNER JOIN agent_runs ON agent_runs.id = agent_run_ownership.runId
        WHERE agent_runs.status IN ('QUEUED', 'RUNNING')
          AND ownerTokenHash IS NOT NULL
          AND leaseExpiresAtEpochMillis <= :nowEpochMillis
        ORDER BY leaseExpiresAtEpochMillis ASC, runId ASC
        LIMIT :limit
    """)
    suspend fun listExpiredRunOwnership(nowEpochMillis: Long, limit: Int): List<AgentRunOwnershipRecord>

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
          AND resourceIdentitySha256 IS :resourceIdentitySha256
          AND providerConfigurationFingerprintSha256 IS :providerConfigurationFingerprintSha256
          AND credentialGenerationReference IS :credentialGenerationReference
          AND EXISTS (
              SELECT 1 FROM agent_run_ownership
              WHERE runId = :runId
                AND ownerTokenHash = :ownerTokenHash
                AND fencingGeneration = :fencingGeneration
                AND leaseExpiresAtEpochMillis > :nowEpochMillis
                AND heartbeatAtEpochMillis = :expectedHeartbeatAtEpochMillis
                AND heartbeatAtEpochMillis <= :nowEpochMillis
          )
          AND EXISTS (SELECT 1 FROM agent_runs WHERE id = :runId AND status IN ('RUNNING', 'FAILED', 'INTERRUPTED', 'LEASE_EXPIRED', 'CANCELLED'))
          AND (
              :newStatus NOT IN ('OUTCOME_CONFIRMED_SUCCESS', 'OUTCOME_CONFIRMED_FAILURE')
              OR EXISTS (
                  SELECT 1 FROM agent_effect_reconciliation_receipts
                  WHERE observationId = (
                      SELECT observationId FROM agent_effect_reconciliation_receipts
                      WHERE idempotencyKey = :idempotencyKey
                      ORDER BY observedAtEpochMillis DESC, rowid DESC LIMIT 1
                  )
                    AND runId = :runId
                    AND stepId = :id
                    AND callId = (SELECT toolCallId FROM agent_execution_steps WHERE id = :id)
                    AND adapterId = :effectAdapterId
                    AND adapterVersion = :effectAdapterVersion
                    AND requestFingerprintSha256 = :requestFingerprintSha256
                    AND resourceIdentitySha256 = (
                        SELECT resourceIdentitySha256 FROM agent_execution_steps WHERE id = :id
                    )
                    AND resourceIdentitySha256 IS NOT NULL
                    AND providerConfigurationFingerprintSha256 = (
                        SELECT providerConfigurationFingerprintSha256 FROM agent_execution_steps WHERE id = :id
                    )
                    AND credentialGenerationReference = (
                        SELECT credentialGenerationReference FROM agent_execution_steps WHERE id = :id
                    )
                    AND providerConfigurationFingerprintSha256 IS NOT NULL
                    AND credentialGenerationReference IS NOT NULL
                    AND outcome = CASE :newStatus
                        WHEN 'OUTCOME_CONFIRMED_SUCCESS' THEN 'CONFIRMED_SUCCESS'
                        ELSE 'CONFIRMED_FAILURE'
                    END
              )
          )
    """)
    suspend fun updateExecutionStepIfStatusOwned(
        id: String,
        runId: String,
        idempotencyKey: String,
        expectedStatus: String,
        expectedEncryptedPayload: String,
        newStatus: String,
        updatedAtEpochMillis: Long,
        encryptedPayload: String,
        ownerTokenHash: String,
        fencingGeneration: Long,
        nowEpochMillis: Long,
        effectAdapterId: String?,
        effectAdapterVersion: String?,
        requestFingerprintSha256: String,
        resourceIdentitySha256: String?,
        providerConfigurationFingerprintSha256: String?,
        credentialGenerationReference: String?,
        expectedHeartbeatAtEpochMillis: Long
    ): Int


    @Query("""
        UPDATE agent_runs
        SET status = :newStatus,
            finishedAtEpochMillis = :finishedAtEpochMillis,
            encryptedPayload = :encryptedPayload
        WHERE id = :id
          AND status = :expectedStatus
          AND encryptedPayload = :expectedEncryptedPayload
          AND EXISTS (
              SELECT 1 FROM agent_run_ownership
              WHERE runId = :id
                AND ownerTokenHash = :ownerTokenHash
                AND fencingGeneration = :fencingGeneration
                AND leaseExpiresAtEpochMillis > :nowEpochMillis
                AND heartbeatAtEpochMillis = :expectedHeartbeatAtEpochMillis
                AND heartbeatAtEpochMillis <= :nowEpochMillis
          )
    """)
    suspend fun updateRunIfStatusOwned(
        id: String,
        expectedStatus: String,
        expectedEncryptedPayload: String,
        newStatus: String,
        finishedAtEpochMillis: Long?,
        encryptedPayload: String,
        ownerTokenHash: String,
        fencingGeneration: Long,
        nowEpochMillis: Long,
        expectedHeartbeatAtEpochMillis: Long
    ): Int


    @Transaction
    suspend fun finalizeRunIfStatusOwned(
        id: String,
        expectedStatus: String,
        expectedEncryptedPayload: String,
        newStatus: String,
        finishedAtEpochMillis: Long?,
        encryptedPayload: String,
        ownerTokenHash: String,
        fencingGeneration: Long,
        nowEpochMillis: Long,
        expectedHeartbeatAtEpochMillis: Long
    ): Int {
        val updated = updateRunIfStatusOwned(
            id, expectedStatus, expectedEncryptedPayload, newStatus, finishedAtEpochMillis,
            encryptedPayload, ownerTokenHash, fencingGeneration, nowEpochMillis, expectedHeartbeatAtEpochMillis
        )
        if (updated == 1) check(releaseTerminalRunOwnershipIfTerminal(id, nowEpochMillis) == 1) {
            "Terminal run ownership row could not be released atomically."
        }
        return updated
    }

    @Query("SELECT * FROM agent_runs WHERE id = :id")
    suspend fun getRun(id: String): AgentRunRecord?

    @Query("SELECT * FROM agent_runs WHERE (:agentId IS NULL OR agentId = :agentId) ORDER BY createdAtEpochMillis DESC, id ASC LIMIT :limit")
    suspend fun listRuns(agentId: String?, limit: Int): List<AgentRunRecord>
}
