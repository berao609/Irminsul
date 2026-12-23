package com.irminsul.codex.integration.agent

import com.irminsul.codex.data.agent.AgentDao
import com.irminsul.codex.data.agent.AgentProfileRecord
import com.irminsul.codex.data.agent.AgentRunRecord
import com.irminsul.codex.data.agent.AgentExecutionStepRecord
import com.irminsul.codex.domain.agent.AgentProfile
import com.irminsul.codex.domain.agent.AgentExecutionJournal
import com.irminsul.codex.domain.agent.AgentExecutionStep
import com.irminsul.codex.domain.agent.AgentExecutionStepTransition
import com.irminsul.codex.domain.agent.AgentRepository
import com.irminsul.codex.domain.agent.AgentRun
import com.irminsul.codex.domain.agent.AgentRunTransition
import com.irminsul.codex.domain.agent.AgentRunLease
import com.irminsul.codex.domain.agent.AgentRunOwnershipRepository
import com.irminsul.codex.domain.agent.ExpiredAgentRunOwnership
import com.irminsul.codex.domain.agent.AgentEffectReconciliationRepository
import com.irminsul.codex.domain.agent.AgentEffectReconciliationReceipt
import java.security.MessageDigest
import com.irminsul.codex.integration.security.AgentCipher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class RoomAgentRepository(
    private val dao: AgentDao,
    private val cipher: AgentCipher,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : AgentRepository, AgentExecutionJournal, AgentRunOwnershipRepository, AgentEffectReconciliationRepository {
    override suspend fun createAgent(agent: AgentProfile) = withContext(ioDispatcher) {
        dao.insertAgent(AgentProfileRecord(agent.id, agent.createdAtEpochMillis,
            agent.updatedAtEpochMillis, cipher.encryptAgent(agent)))
    }

    override suspend fun updateAgent(agent: AgentProfile) = withContext(ioDispatcher) {
        check(dao.updateAgent(AgentProfileRecord(agent.id, agent.createdAtEpochMillis,
            agent.updatedAtEpochMillis, cipher.encryptAgent(agent))) == 1) {
            "Agent '${agent.id}' no longer exists."
        }
    }

    override suspend fun getAgent(id: String): AgentProfile? = withContext(ioDispatcher) {
        dao.getAgent(id)?.let(cipher::decryptAgent)
    }

    override suspend fun listAgents(limit: Int): List<AgentProfile> = withContext(ioDispatcher) {
        require(limit in 1..AgentRepository.MAX_PAGE_SIZE)
        dao.listAgents(limit).filterNot { it.id == AgentProfile.ASSISTANT_CHAT_AGENT_ID }.map(cipher::decryptAgent)
    }

    override suspend fun deleteAgent(id: String) = withContext(ioDispatcher) {
        dao.deleteAgent(id)
        Unit
    }

    override suspend fun createRun(run: AgentRun) = withContext(ioDispatcher) {
        dao.insertRun(run.toRecord())
    }

    override suspend fun updateRun(run: AgentRun) = withContext(ioDispatcher) {
        val currentRecord = dao.getRun(run.id)
            ?: error("Agent run '${run.id}' no longer exists.")
        val current = cipher.decryptRun(currentRecord)
        AgentRunTransition.validate(current, run)
        if (current == run) return@withContext

        val updated = dao.updateRunIfStatus(
            id = currentRecord.id,
            agentId = currentRecord.agentId,
            createdAtEpochMillis = currentRecord.createdAtEpochMillis,
            expectedStatus = currentRecord.status,
            newStatus = run.status.name,
            finishedAtEpochMillis = run.finishedAtEpochMillis,
            encryptedPayload = cipher.encryptRun(run)
        )
        check(updated == 1) {
            "Agent run '${run.id}' changed during this update. Reload it before retrying."
        }
    }

    override suspend fun listRuns(agentId: String?, limit: Int): List<AgentRun> = withContext(ioDispatcher) {
        require(limit in 1..AgentRepository.MAX_PAGE_SIZE)
        dao.listRuns(agentId, limit).map(cipher::decryptRun)
    }

    override suspend fun getRun(runId: String): AgentRun? = withContext(ioDispatcher) {
        dao.getRun(runId)?.let(cipher::decryptRun)
    }


    override suspend fun createStep(step: AgentExecutionStep) = withContext(ioDispatcher) {
        val runRecord = dao.getRun(step.runId)
            ?: error("Agent run '${step.runId}' no longer exists.")
        check(cipher.decryptRun(runRecord).status == com.irminsul.codex.domain.agent.AgentRunStatus.RUNNING) {
            "Execution checkpoints can only be added to a running agent run."
        }
        dao.insertExecutionStep(step.toExecutionStepRecord())
    }

    override suspend fun updateStep(step: AgentExecutionStep) = withContext(ioDispatcher) {
        val currentRecord = dao.getExecutionStep(step.id)
            ?: error("Agent execution step '${step.id}' no longer exists.")
        val current = cipher.decryptExecutionStep(currentRecord)
        AgentExecutionStepTransition.validate(current, step)
        if (current == step) return@withContext
        check(step.updatedAtEpochMillis > current.updatedAtEpochMillis) {
            "An execution step update must advance its timestamp."
        }
        val updated = dao.updateExecutionStepIfStatus(
            id = currentRecord.id,
            runId = currentRecord.runId,
            idempotencyKey = currentRecord.idempotencyKey,
            expectedStatus = currentRecord.status,
            expectedEncryptedPayload = currentRecord.encryptedPayload,
            newStatus = step.status.name,
            updatedAtEpochMillis = step.updatedAtEpochMillis,
            encryptedPayload = cipher.encryptExecutionStep(step)
        )
        check(updated == 1) {
            "Agent execution step '${step.id}' changed during this update. Reload it before retrying."
        }
    }

    override suspend fun getStep(id: String): AgentExecutionStep? = withContext(ioDispatcher) {
        dao.getExecutionStep(id)?.let(cipher::decryptExecutionStep)
    }

    override suspend fun listSteps(runId: String, limit: Int): List<AgentExecutionStep> = withContext(ioDispatcher) {
        require(limit in 1..AgentExecutionJournal.MAX_PAGE_SIZE)
        dao.listExecutionSteps(runId, limit).map(cipher::decryptExecutionStep)
    }


    override suspend fun recoverInterruptedSteps(runId: String, recoveredAtEpochMillis: Long) =
        withContext(ioDispatcher) {
            require(recoveredAtEpochMillis >= 0)
            dao.listExecutionSteps(runId, AgentExecutionJournal.MAX_PAGE_SIZE)
                .map(cipher::decryptExecutionStep)
                .forEach { step ->
                    val recoveredStatus = when (step.status) {
                        com.irminsul.codex.domain.agent.AgentExecutionStepStatus.PREPARED,
                        com.irminsul.codex.domain.agent.AgentExecutionStepStatus.AWAITING_APPROVAL ->
                            com.irminsul.codex.domain.agent.AgentExecutionStepStatus.INTERRUPTED
                        com.irminsul.codex.domain.agent.AgentExecutionStepStatus.APPROVED,
                        com.irminsul.codex.domain.agent.AgentExecutionStepStatus.EXECUTING ->
                            if (step.retrySafety ==
                                com.irminsul.codex.domain.agent.AgentExecutionRetrySafety.LOCAL_IDEMPOTENT
                            ) com.irminsul.codex.domain.agent.AgentExecutionStepStatus.RECOVERY_PENDING
                            else if (step.status ==
                                com.irminsul.codex.domain.agent.AgentExecutionStepStatus.EXECUTING
                            ) com.irminsul.codex.domain.agent.AgentExecutionStepStatus.OUTCOME_UNKNOWN
                            else com.irminsul.codex.domain.agent.AgentExecutionStepStatus.INTERRUPTED
                        else -> null
                    }
                    if (recoveredStatus != null) {
                        val recovered = step.copy(
                            status = recoveredStatus,
                            failureReason = when (recoveredStatus) {
                                com.irminsul.codex.domain.agent.AgentExecutionStepStatus.OUTCOME_UNKNOWN ->
                                    "Execution was interrupted; verify the external effect before proceeding."
                                com.irminsul.codex.domain.agent.AgentExecutionStepStatus.RECOVERY_PENDING ->
                                    "Local idempotent execution may be resumed only after fresh authorization, current-state validation, and renewed user approval."
                                else -> null
                            },
                            updatedAtEpochMillis = maxOf(
                                recoveredAtEpochMillis,
                                step.updatedAtEpochMillis + 1
                            )
                        )
                        try {
                            updateStep(recovered)
                        } catch (conflict: Exception) {
                            // Another recovery worker or the original executor won the
                            // checkpoint CAS. Never overwrite its newer state. Treat the
                            // conflict as converged only when a fresh read proves that the
                            // checkpoint changed; storage/decryption failures still escape.
                            val latest = getStep(step.id) ?: throw conflict
                            if (latest == step) throw conflict
                        }
                    }
                }
        }



    override suspend fun persistReconciliationReceipt(
        receipt: AgentEffectReconciliationReceipt,
        lease: AgentRunLease,
        nowEpochMillis: Long
    ) = withContext(ioDispatcher) {
            require(lease.runId == receipt.runId && nowEpochMillis >= 0)
            check(dao.isCurrentRunOwner(lease.runId, lease.ownerToken.sha256Hex(), lease.fencingGeneration, nowEpochMillis)) {
                "Reconciliation receipt persistence requires the current run owner."
            }
            val stepRecord = dao.getExecutionStep(receipt.stepId)
                ?: error("The original execution checkpoint no longer exists.")
            val step = cipher.decryptExecutionStep(stepRecord)
            check(step.runId == receipt.runId && step.toolCallId == receipt.callId &&
                step.idempotencyKey == receipt.idempotencyKey) {
                "Reconciliation receipt does not match the original run/step/call identity."
            }
            check(step.retrySafety == com.irminsul.codex.domain.agent.AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED &&
                step.status == com.irminsul.codex.domain.agent.AgentExecutionStepStatus.OUTCOME_UNKNOWN) {
                "Only an uncertain external effect may receive reconciliation evidence."
            }
            val existing = dao.getEffectReconciliationReceipt(receipt.idempotencyKey)
            if (existing != null) {
                check(cipher.decryptReconciliationReceipt(existing) == receipt) {
                    "A conflicting reconciliation receipt already exists for this idempotency key."
                }
                return@withContext
            }
            val record = com.irminsul.codex.data.agent.AgentEffectReconciliationReceiptRecord(
                idempotencyKey = receipt.idempotencyKey,
                runId = receipt.runId,
                stepId = receipt.stepId,
                callId = receipt.callId,
                adapterId = receipt.adapterId,
                outcome = receipt.outcome.name,
                observedAtEpochMillis = receipt.observedAtEpochMillis,
                encryptedPayload = cipher.encryptReconciliationReceipt(receipt)
            )
            try {
                val inserted = dao.insertEffectReconciliationReceiptOwned(
                    record.idempotencyKey, record.runId, record.stepId, record.callId, record.adapterId,
                    record.outcome, record.observedAtEpochMillis, record.encryptedPayload,
                    lease.ownerToken.sha256Hex(), lease.fencingGeneration, nowEpochMillis
                )
                check(inserted != -1L) { "Ownership or checkpoint identity changed before receipt persistence." }
            } catch (conflict: Exception) {
                val winner = dao.getEffectReconciliationReceipt(receipt.idempotencyKey) ?: throw conflict
                check(cipher.decryptReconciliationReceipt(winner) == receipt) {
                    "A competing worker persisted conflicting reconciliation evidence."
                }
            }
        }

    override suspend fun getReconciliationReceipt(
        idempotencyKey: String
    ): AgentEffectReconciliationReceipt? = withContext(ioDispatcher) {
        require(idempotencyKey.isNotBlank())
        dao.getEffectReconciliationReceipt(idempotencyKey)?.let(cipher::decryptReconciliationReceipt)
    }

    override suspend fun claimRunOwnership(
        runId: String,
        ownerToken: String,
        nowEpochMillis: Long,
        leaseDurationMillis: Long
    ): AgentRunLease? = withContext(ioDispatcher) {
        validateLeaseRequest(ownerToken, nowEpochMillis, leaseDurationMillis)
        val run = dao.getRun(runId) ?: return@withContext null
        if (run.status !in setOf(
                com.irminsul.codex.domain.agent.AgentRunStatus.RUNNING.name,
                com.irminsul.codex.domain.agent.AgentRunStatus.FAILED.name
            )) return@withContext null
        val expiresAt = Math.addExact(nowEpochMillis, leaseDurationMillis)
        val tokenHash = ownerToken.sha256Hex()
        dao.ensureRunOwnershipRow(runId)
        val claimed = dao.claimRunOwnershipIfExpired(runId, tokenHash, nowEpochMillis, expiresAt)
        if (claimed != 1) return@withContext null
        val record = dao.getRunOwnership(runId) ?: error("Claimed run ownership row disappeared.")
        check(record.ownerTokenHash == tokenHash && record.leaseExpiresAtEpochMillis == expiresAt)
        AgentRunLease(runId, ownerToken, record.fencingGeneration, nowEpochMillis,
            record.heartbeatAtEpochMillis, record.leaseExpiresAtEpochMillis)
    }

    override suspend fun renewRunOwnership(
        lease: AgentRunLease,
        nowEpochMillis: Long,
        leaseDurationMillis: Long
    ): AgentRunLease? = withContext(ioDispatcher) {
        validateLeaseRequest(lease.ownerToken, nowEpochMillis, leaseDurationMillis)
        if (nowEpochMillis < lease.heartbeatAtEpochMillis) return@withContext null
        val expiresAt = Math.addExact(nowEpochMillis, leaseDurationMillis)
        val renewed = dao.renewRunOwnershipIfCurrent(
            lease.runId, lease.ownerToken.sha256Hex(), lease.fencingGeneration,
            nowEpochMillis, expiresAt
        )
        if (renewed != 1) return@withContext null
        AgentRunLease(lease.runId, lease.ownerToken, lease.fencingGeneration,
            lease.acquiredAtEpochMillis, nowEpochMillis, expiresAt)
    }

    override suspend fun releaseRunOwnership(
        lease: AgentRunLease,
        releasedAtEpochMillis: Long
    ): Boolean = withContext(ioDispatcher) {
        require(releasedAtEpochMillis >= lease.heartbeatAtEpochMillis)
        dao.releaseRunOwnershipIfCurrent(
            lease.runId, lease.ownerToken.sha256Hex(), lease.fencingGeneration, releasedAtEpochMillis
        ) == 1
    }

    override suspend fun releaseTerminalRunOwnership(runId: String, releasedAtEpochMillis: Long): Boolean =
        withContext(ioDispatcher) {
            require(runId.isNotBlank() && releasedAtEpochMillis >= 0)
            dao.releaseTerminalRunOwnership(runId, releasedAtEpochMillis) == 1
        }

    override suspend fun isCurrentRunOwner(
        lease: AgentRunLease,
        nowEpochMillis: Long
    ): Boolean = withContext(ioDispatcher) {
        require(nowEpochMillis >= 0)
        dao.isCurrentRunOwner(
            lease.runId, lease.ownerToken.sha256Hex(), lease.fencingGeneration, nowEpochMillis
        )
    }

    override suspend fun listExpiredRunOwnership(
        nowEpochMillis: Long,
        limit: Int
    ): List<ExpiredAgentRunOwnership> = withContext(ioDispatcher) {
        require(nowEpochMillis >= 0 && limit in 1..AgentRunOwnershipRepository.MAX_PAGE_SIZE)
        dao.listExpiredRunOwnership(nowEpochMillis, limit).map {
            ExpiredAgentRunOwnership(it.runId, it.fencingGeneration,
                it.heartbeatAtEpochMillis, it.leaseExpiresAtEpochMillis)
        }
    }

    /** Owner and fencing generation are checked inside the same SQL statement as insertion. */
    override suspend fun createStepOwned(step: AgentExecutionStep, lease: AgentRunLease, nowEpochMillis: Long) =
        withContext(ioDispatcher) {
            require(step.runId == lease.runId && nowEpochMillis >= 0)
            val record = step.toExecutionStepRecord()
            val inserted = dao.insertExecutionStepOwned(
                record.id, record.runId, record.sequence, record.toolCallId, record.idempotencyKey,
                record.status, record.createdAtEpochMillis, record.updatedAtEpochMillis,
                record.encryptedPayload, lease.ownerToken.sha256Hex(), lease.fencingGeneration, nowEpochMillis
            )
            check(inserted != -1L) { "Run ownership expired or was superseded before checkpoint creation." }
        }

    /** Fencing and checkpoint CAS are enforced atomically by SQLite, not by a prior read. */
    override suspend fun updateStepOwned(step: AgentExecutionStep, lease: AgentRunLease, nowEpochMillis: Long) =
        withContext(ioDispatcher) {
            require(step.runId == lease.runId && nowEpochMillis >= 0)
            val currentRecord = dao.getExecutionStep(step.id)
                ?: error("Agent execution step '${step.id}' no longer exists.")
            val current = cipher.decryptExecutionStep(currentRecord)
            AgentExecutionStepTransition.validate(current, step)
            if (current == step) {
                check(dao.isCurrentRunOwner(lease.runId, lease.ownerToken.sha256Hex(), lease.fencingGeneration, nowEpochMillis)) {
                    "Execution owner lease expired or was superseded."
                }
                return@withContext
            }
            check(step.updatedAtEpochMillis > current.updatedAtEpochMillis)
            val updated = dao.updateExecutionStepIfStatusOwned(
                currentRecord.id, currentRecord.runId, currentRecord.idempotencyKey,
                currentRecord.status, currentRecord.encryptedPayload, step.status.name,
                step.updatedAtEpochMillis, cipher.encryptExecutionStep(step),
                lease.ownerToken.sha256Hex(), lease.fencingGeneration, nowEpochMillis
            )
            check(updated == 1) {
                "Execution owner lease or checkpoint changed; reload ownership and checkpoint before retrying."
            }
        }

    private fun validateLeaseRequest(ownerToken: String, nowEpochMillis: Long, leaseDurationMillis: Long) {
        require(ownerToken.length in AgentRunLease.MIN_OWNER_TOKEN_CHARS..AgentRunLease.MAX_OWNER_TOKEN_CHARS)
        require(nowEpochMillis >= 0)
        require(leaseDurationMillis in AgentRunOwnershipRepository.MIN_LEASE_DURATION_MILLIS..
            AgentRunOwnershipRepository.MAX_LEASE_DURATION_MILLIS)
        Math.addExact(nowEpochMillis, leaseDurationMillis)
    }

    private fun String.sha256Hex(): String =
        MessageDigest.getInstance("SHA-256")
            .digest(toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    override suspend fun recoverInterruptedStepsOwned(runId: String, lease: AgentRunLease, recoveredAtEpochMillis: Long) =
        withContext(ioDispatcher) {
            require(recoveredAtEpochMillis >= 0 && lease.runId == runId)
            check(dao.isCurrentRunOwner(runId, lease.ownerToken.sha256Hex(), lease.fencingGeneration, recoveredAtEpochMillis)) {
                "Recovery requires the current unexpired run owner."
            }
            dao.listExecutionSteps(runId, AgentExecutionJournal.MAX_PAGE_SIZE)
                .map(cipher::decryptExecutionStep)
                .forEach { step ->
                    val recoveredStatus = when (step.status) {
                        com.irminsul.codex.domain.agent.AgentExecutionStepStatus.PREPARED,
                        com.irminsul.codex.domain.agent.AgentExecutionStepStatus.AWAITING_APPROVAL ->
                            com.irminsul.codex.domain.agent.AgentExecutionStepStatus.INTERRUPTED
                        com.irminsul.codex.domain.agent.AgentExecutionStepStatus.APPROVED,
                        com.irminsul.codex.domain.agent.AgentExecutionStepStatus.EXECUTING ->
                            if (step.retrySafety ==
                                com.irminsul.codex.domain.agent.AgentExecutionRetrySafety.LOCAL_IDEMPOTENT
                            ) com.irminsul.codex.domain.agent.AgentExecutionStepStatus.RECOVERY_PENDING
                            else if (step.status ==
                                com.irminsul.codex.domain.agent.AgentExecutionStepStatus.EXECUTING
                            ) com.irminsul.codex.domain.agent.AgentExecutionStepStatus.OUTCOME_UNKNOWN
                            else com.irminsul.codex.domain.agent.AgentExecutionStepStatus.INTERRUPTED
                        else -> null
                    }
                    if (recoveredStatus != null) {
                        val recovered = step.copy(
                            status = recoveredStatus,
                            failureReason = when (recoveredStatus) {
                                com.irminsul.codex.domain.agent.AgentExecutionStepStatus.OUTCOME_UNKNOWN ->
                                    "Execution was interrupted after dispatch; verify the external effect before proceeding."
                                com.irminsul.codex.domain.agent.AgentExecutionStepStatus.RECOVERY_PENDING ->
                                    "Local idempotent execution may be resumed only after fresh authorization, current-state validation, and renewed user approval."
                                else -> null
                            },
                            updatedAtEpochMillis = maxOf(
                                recoveredAtEpochMillis,
                                step.updatedAtEpochMillis + 1
                            )
                        )
                        try {
                            updateStepOwned(recovered, lease, recoveredAtEpochMillis)
                        } catch (conflict: Exception) {
                            // Another recovery worker or the original executor won the
                            // checkpoint CAS. Never overwrite its newer state. Treat the
                            // conflict as converged only when a fresh read proves that the
                            // checkpoint changed; storage/decryption failures still escape.
                            val latest = getStep(step.id) ?: throw conflict
                            if (latest == step) throw conflict
                        }
                    }
                }
        }


    override suspend fun claimRunOwnership(
        runId: String,
        ownerToken: String,
        nowEpochMillis: Long,
        leaseDurationMillis: Long
    ): AgentRunLease? = withContext(ioDispatcher) {
        validateLeaseRequest(ownerToken, nowEpochMillis, leaseDurationMillis)
        val run = dao.getRun(runId) ?: return@withContext null
        if (run.status != com.irminsul.codex.domain.agent.AgentRunStatus.RUNNING.name) return@withContext null
        val expiresAt = Math.addExact(nowEpochMillis, leaseDurationMillis)
        val tokenHash = ownerToken.sha256Hex()
        dao.ensureRunOwnershipRow(runId)
        val claimed = dao.claimRunOwnershipIfExpired(runId, tokenHash, nowEpochMillis, expiresAt)
        if (claimed != 1) return@withContext null
        val record = dao.getRunOwnership(runId) ?: error("Claimed run ownership row disappeared.")
        check(record.ownerTokenHash == tokenHash && record.leaseExpiresAtEpochMillis == expiresAt)
        AgentRunLease(runId, ownerToken, record.fencingGeneration, nowEpochMillis,
            record.heartbeatAtEpochMillis, record.leaseExpiresAtEpochMillis)
    }

    override suspend fun renewRunOwnership(
        lease: AgentRunLease,
        nowEpochMillis: Long,
        leaseDurationMillis: Long
    ): AgentRunLease? = withContext(ioDispatcher) {
        validateLeaseRequest(lease.ownerToken, nowEpochMillis, leaseDurationMillis)
        if (nowEpochMillis < lease.heartbeatAtEpochMillis) return@withContext null
        val expiresAt = Math.addExact(nowEpochMillis, leaseDurationMillis)
        val renewed = dao.renewRunOwnershipIfCurrent(
            lease.runId, lease.ownerToken.sha256Hex(), lease.fencingGeneration,
            nowEpochMillis, expiresAt
        )
        if (renewed != 1) return@withContext null
        AgentRunLease(lease.runId, lease.ownerToken, lease.fencingGeneration,
            lease.acquiredAtEpochMillis, nowEpochMillis, expiresAt)
    }

    override suspend fun releaseRunOwnership(
        lease: AgentRunLease,
        releasedAtEpochMillis: Long
    ): Boolean = withContext(ioDispatcher) {
        require(releasedAtEpochMillis >= lease.heartbeatAtEpochMillis)
        dao.releaseRunOwnershipIfCurrent(
            lease.runId, lease.ownerToken.sha256Hex(), lease.fencingGeneration, releasedAtEpochMillis
        ) == 1
    }

    override suspend fun isCurrentRunOwner(
        lease: AgentRunLease,
        nowEpochMillis: Long
    ): Boolean = withContext(ioDispatcher) {
        require(nowEpochMillis >= 0)
        dao.isCurrentRunOwner(
            lease.runId, lease.ownerToken.sha256Hex(), lease.fencingGeneration, nowEpochMillis
        )
    }

    override suspend fun listExpiredRunOwnership(
        nowEpochMillis: Long,
        limit: Int
    ): List<ExpiredAgentRunOwnership> = withContext(ioDispatcher) {
        require(nowEpochMillis >= 0 && limit in 1..AgentRunOwnershipRepository.MAX_PAGE_SIZE)
        dao.listExpiredRunOwnership(nowEpochMillis, limit).map {
            ExpiredAgentRunOwnership(it.runId, it.fencingGeneration,
                it.heartbeatAtEpochMillis, it.leaseExpiresAtEpochMillis)
        }
    }

    /** Owner and fencing generation are checked inside the same SQL statement as insertion. */
    override suspend fun createStepOwned(step: AgentExecutionStep, lease: AgentRunLease, nowEpochMillis: Long) =
        withContext(ioDispatcher) {
            require(step.runId == lease.runId && nowEpochMillis >= 0)
            val record = step.toExecutionStepRecord()
            val inserted = dao.insertExecutionStepOwned(
                record.id, record.runId, record.sequence, record.toolCallId, record.idempotencyKey,
                record.status, record.createdAtEpochMillis, record.updatedAtEpochMillis,
                record.encryptedPayload, lease.ownerToken.sha256Hex(), lease.fencingGeneration, nowEpochMillis
            )
            check(inserted != -1L) { "Run ownership expired or was superseded before checkpoint creation." }
        }

    /** Fencing and checkpoint CAS are enforced atomically by SQLite, not by a prior read. */
    override suspend fun updateStepOwned(step: AgentExecutionStep, lease: AgentRunLease, nowEpochMillis: Long) =
        withContext(ioDispatcher) {
            require(step.runId == lease.runId && nowEpochMillis >= 0)
            val currentRecord = dao.getExecutionStep(step.id)
                ?: error("Agent execution step '${step.id}' no longer exists.")
            val current = cipher.decryptExecutionStep(currentRecord)
            AgentExecutionStepTransition.validate(current, step)
            if (current == step) {
                check(dao.isCurrentRunOwner(lease.runId, lease.ownerToken.sha256Hex(), lease.fencingGeneration, nowEpochMillis)) {
                    "Execution owner lease expired or was superseded."
                }
                return@withContext
            }
            check(step.updatedAtEpochMillis > current.updatedAtEpochMillis)
            val updated = dao.updateExecutionStepIfStatusOwned(
                currentRecord.id, currentRecord.runId, currentRecord.idempotencyKey,
                currentRecord.status, currentRecord.encryptedPayload, step.status.name,
                step.updatedAtEpochMillis, cipher.encryptExecutionStep(step),
                lease.ownerToken.sha256Hex(), lease.fencingGeneration, nowEpochMillis
            )
            check(updated == 1) {
                "Execution owner lease or checkpoint changed; reload ownership and checkpoint before retrying."
            }
        }

    private fun validateLeaseRequest(ownerToken: String, nowEpochMillis: Long, leaseDurationMillis: Long) {
        require(ownerToken.length in AgentRunLease.MIN_OWNER_TOKEN_CHARS..AgentRunLease.MAX_OWNER_TOKEN_CHARS)
        require(nowEpochMillis >= 0)
        require(leaseDurationMillis in AgentRunOwnershipRepository.MIN_LEASE_DURATION_MILLIS..
            AgentRunOwnershipRepository.MAX_LEASE_DURATION_MILLIS)
        Math.addExact(nowEpochMillis, leaseDurationMillis)
    }

    private fun String.sha256Hex(): String =
        MessageDigest.getInstance("SHA-256")
            .digest(toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun AgentExecutionStep.toExecutionStepRecord() = AgentExecutionStepRecord(
        id = id,
        runId = runId,
        sequence = sequence,
        toolCallId = toolCallId,
        idempotencyKey = idempotencyKey,
        status = status.name,
        createdAtEpochMillis = createdAtEpochMillis,
        updatedAtEpochMillis = updatedAtEpochMillis,
        encryptedPayload = cipher.encryptExecutionStep(this)
    )

    private fun AgentRun.toRecord() = AgentRunRecord(
        id = id,
        agentId = agentId,
        status = status.name,
        createdAtEpochMillis = createdAtEpochMillis,
        finishedAtEpochMillis = finishedAtEpochMillis,
        encryptedPayload = cipher.encryptRun(this)
    )
}
