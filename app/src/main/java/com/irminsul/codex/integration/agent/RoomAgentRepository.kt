package com.irminsul.codex.integration.agent

import com.irminsul.codex.data.agent.AgentDao
import com.irminsul.codex.data.agent.AgentProfileRecord
import com.irminsul.codex.data.agent.AgentRunRecord
import com.irminsul.codex.data.agent.AgentExecutionStepRecord
import com.irminsul.codex.data.agent.AgentEffectReconciliationReceiptRecord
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
import java.time.Clock
import com.irminsul.codex.integration.security.AgentCipher
import java.util.concurrent.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class RoomAgentRepository(
    private val dao: AgentDao,
    private val cipher: AgentCipher,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: Clock = Clock.systemUTC()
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
        val deleted = dao.deleteAgentIfNoActiveOrUnresolvedExecution(id, clock.millis().coerceAtLeast(0))
        check(deleted == 1) {
            "The agent is missing or still has active or unresolved execution history."
        }
    }

    override suspend fun createRun(run: AgentRun) = withContext(ioDispatcher) {
        dao.insertRun(run.toRecord())
    }

    override suspend fun updateRun(run: AgentRun) = withContext(ioDispatcher) {
        check(dao.getRunOwnership(run.id) == null) {
            "This run has entered fenced ownership; finalize it with the active lease."
        }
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

    override suspend fun updateRunOwned(
        run: AgentRun,
        lease: AgentRunLease,
        nowEpochMillis: Long
    ): Boolean = withContext(ioDispatcher) {
        require(run.id == lease.runId && nowEpochMillis >= lease.heartbeatAtEpochMillis)
        val currentRecord = dao.getRun(run.id) ?: return@withContext false
        val current = cipher.decryptRun(currentRecord)
        check(current.status in setOf(
            com.irminsul.codex.domain.agent.AgentRunStatus.QUEUED,
            com.irminsul.codex.domain.agent.AgentRunStatus.RUNNING
        )) {
            "Only a queued or running run can be advanced by its current execution owner."
        }
        AgentRunTransition.validate(current, run)
        val encryptedPayload = cipher.encryptRun(run)
        val ownerTokenHash = lease.ownerToken.sha256Hex()
        if (run.status in com.irminsul.codex.domain.agent.AgentRunStatus.TERMINAL) {
            dao.finalizeRunIfStatusOwned(
                currentRecord.id,
                currentRecord.status,
                currentRecord.encryptedPayload,
                run.status.name,
                run.finishedAtEpochMillis,
                encryptedPayload,
                ownerTokenHash,
                lease.fencingGeneration,
                nowEpochMillis,
                lease.heartbeatAtEpochMillis
            ) == 1
        } else {
            check(current.status == com.irminsul.codex.domain.agent.AgentRunStatus.QUEUED &&
                run.status == com.irminsul.codex.domain.agent.AgentRunStatus.RUNNING
            ) {
                "The only nonterminal owner-fenced run transition is QUEUED to RUNNING."
            }
            dao.updateRunIfStatusOwned(
                currentRecord.id,
                currentRecord.status,
                currentRecord.encryptedPayload,
                run.status.name,
                run.finishedAtEpochMillis,
                encryptedPayload,
                ownerTokenHash,
                lease.fencingGeneration,
                nowEpochMillis,
                lease.heartbeatAtEpochMillis
            ) == 1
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
        val record = step.toExecutionStepRecord()
        val inserted = dao.insertExecutionStepIfUnowned(
            record.id,
            record.runId,
            record.sequence,
            record.toolCallId,
            record.idempotencyKey,
            record.status,
            record.createdAtEpochMillis,
            record.updatedAtEpochMillis,
            record.encryptedPayload,
            record.resourceIdentitySha256,
            record.providerConfigurationFingerprintSha256,
            record.credentialGenerationReference
        )
        check(inserted != -1L) {
            "The run is not running or has entered fenced ownership; create checkpoints with the active lease."
        }
    }

    override suspend fun updateStep(step: AgentExecutionStep) = withContext(ioDispatcher) {
        check(dao.getRunOwnership(step.runId) == null) {
            "This run has entered fenced ownership; update checkpoints with the active lease."
        }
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
            encryptedPayload = cipher.encryptExecutionStep(step),
            resourceIdentitySha256 = step.resourceIdentitySha256,
            providerConfigurationFingerprintSha256 = step.providerConfigurationFingerprintSha256,
            credentialGenerationReference = step.credentialGenerationReference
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

    override suspend fun hasUniqueStepIdentity(step: AgentExecutionStep): Boolean =
        withContext(ioDispatcher) {
            val record = dao.getExecutionStep(step.id) ?: return@withContext false
            val persisted = cipher.decryptExecutionStep(record)
            if (persisted.runId != step.runId ||
                persisted.toolCallId != step.toolCallId ||
                persisted.sequence != step.sequence ||
                persisted.idempotencyKey != step.idempotencyKey
            ) return@withContext false
            dao.countExecutionStepIdentityCandidates(
                step.runId,
                step.id,
                step.toolCallId,
                step.sequence,
                step.idempotencyKey
            ) == 1
        }

    override suspend fun nextStepSequence(runId: String): Int = withContext(ioDispatcher) {
        Math.addExact(dao.getLastExecutionStep(runId)?.let(cipher::decryptExecutionStep)?.sequence ?: -1, 1)
    }

    override suspend fun getStepByToolCallId(
        runId: String,
        toolCallId: String
    ): AgentExecutionStep? = withContext(ioDispatcher) {
        dao.getExecutionStepByToolCallId(runId, toolCallId)?.let(cipher::decryptExecutionStep)
    }

    override suspend fun hasUnresolvedCheckpoint(runId: String): Boolean =
        withContext(ioDispatcher) {
            anyCheckpoint(runId) {
                it.status in setOf(
                    com.irminsul.codex.domain.agent.AgentExecutionStepStatus.OUTCOME_UNKNOWN,
                    com.irminsul.codex.domain.agent.AgentExecutionStepStatus.RECOVERY_PENDING,
                    com.irminsul.codex.domain.agent.AgentExecutionStepStatus.PREPARED,
                    com.irminsul.codex.domain.agent.AgentExecutionStepStatus.AWAITING_APPROVAL,
                    com.irminsul.codex.domain.agent.AgentExecutionStepStatus.APPROVED,
                    com.irminsul.codex.domain.agent.AgentExecutionStepStatus.EXECUTING,
                    com.irminsul.codex.domain.agent.AgentExecutionStepStatus.INTERRUPTED,
                    com.irminsul.codex.domain.agent.AgentExecutionStepStatus.LEASE_EXPIRED,
                    com.irminsul.codex.domain.agent.AgentExecutionStepStatus.CANCELLED
                )
            }
        }

    override suspend fun hasConfirmedExternalFailure(runId: String): Boolean =
        withContext(ioDispatcher) {
            anyCheckpoint(runId) {
                it.status == com.irminsul.codex.domain.agent.AgentExecutionStepStatus.OUTCOME_CONFIRMED_FAILURE
            }
        }


    @Deprecated("Use recoverInterruptedStepsOwned with a persisted fencing lease.")
    override suspend fun recoverInterruptedSteps(runId: String, recoveredAtEpochMillis: Long) {
        throw UnsupportedOperationException("Unowned interrupted-step recovery is disabled.")
    }

    override suspend fun recoverInterruptedStepsOwned(runId: String, lease: AgentRunLease, recoveredAtEpochMillis: Long) =
        withContext(ioDispatcher) {
            require(recoveredAtEpochMillis >= 0 && lease.runId == runId)
            var currentLease = lease
            val leaseDuration = (lease.expiresAtEpochMillis - lease.heartbeatAtEpochMillis).coerceIn(
                AgentRunOwnershipRepository.MIN_LEASE_DURATION_MILLIS,
                AgentRunOwnershipRepository.MAX_LEASE_DURATION_MILLIS
            )
            val initialNow = maxOf(clock.millis().coerceAtLeast(0), recoveredAtEpochMillis, currentLease.heartbeatAtEpochMillis)
            check(dao.isCurrentRunOwner(
                runId, currentLease.ownerToken.sha256Hex(), currentLease.fencingGeneration,
                initialNow, currentLease.heartbeatAtEpochMillis
            )) {
                "Recovery requires the current unexpired run owner."
            }
            var afterSequence = Int.MIN_VALUE
            while (true) {
                val page = dao.listExecutionStepsAfter(
                    runId,
                    afterSequence,
                    AgentExecutionJournal.MAX_PAGE_SIZE
                ).map(cipher::decryptExecutionStep)
                if (page.isEmpty()) break
                afterSequence = page.last().sequence
                page.forEach { step ->
                    val now = maxOf(clock.millis().coerceAtLeast(0), recoveredAtEpochMillis, currentLease.heartbeatAtEpochMillis)
                    currentLease = renewRunOwnership(currentLease, now, leaseDuration)
                        ?: error("Recovery lease expired or was superseded before the next checkpoint.")
                    val recoveredStatus = when (step.status) {
                        com.irminsul.codex.domain.agent.AgentExecutionStepStatus.PREPARED,
                        com.irminsul.codex.domain.agent.AgentExecutionStepStatus.AWAITING_APPROVAL ->
                            if (step.retrySafety == com.irminsul.codex.domain.agent.AgentExecutionRetrySafety.LOCAL_IDEMPOTENT)
                                com.irminsul.codex.domain.agent.AgentExecutionStepStatus.RECOVERY_PENDING
                            else com.irminsul.codex.domain.agent.AgentExecutionStepStatus.INTERRUPTED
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
                            updatedAtEpochMillis = maxOf(now, step.updatedAtEpochMillis + 1)
                        )
                        try {
                            updateStepOwned(recovered, currentLease, now)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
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
            currentLease
        }


    private fun AgentExecutionStep.requiresRecovery(): Boolean = when (status) {
        com.irminsul.codex.domain.agent.AgentExecutionStepStatus.OUTCOME_UNKNOWN,
        com.irminsul.codex.domain.agent.AgentExecutionStepStatus.EXECUTING -> true
        com.irminsul.codex.domain.agent.AgentExecutionStepStatus.PREPARED,
        com.irminsul.codex.domain.agent.AgentExecutionStepStatus.AWAITING_APPROVAL,
        com.irminsul.codex.domain.agent.AgentExecutionStepStatus.APPROVED,
        com.irminsul.codex.domain.agent.AgentExecutionStepStatus.RECOVERY_PENDING ->
            retrySafety == com.irminsul.codex.domain.agent.AgentExecutionRetrySafety.LOCAL_IDEMPOTENT
        else -> false
    }

    override suspend fun hasRecoverableCheckpoint(runId: String): Boolean =
        withContext(ioDispatcher) {
            var afterSequence = Int.MIN_VALUE
            while (true) {
                val page = dao.listExecutionStepsAfter(
                    runId,
                    afterSequence,
                    AgentExecutionJournal.MAX_PAGE_SIZE
                )
                if (page.isEmpty()) return@withContext false
                val steps = page.map(cipher::decryptExecutionStep)
                if (steps.any { it.requiresRecovery() }) return@withContext true
                afterSequence = steps.last().sequence
            }
        }

    private suspend fun anyCheckpoint(
        runId: String,
        predicate: (AgentExecutionStep) -> Boolean
    ): Boolean {
        var afterSequence = Int.MIN_VALUE
        while (true) {
            val page = dao.listExecutionStepsAfter(
                runId,
                afterSequence,
                AgentExecutionJournal.MAX_PAGE_SIZE
            )
            if (page.isEmpty()) return false
            val steps = page.map(cipher::decryptExecutionStep)
            if (steps.any(predicate)) return true
            afterSequence = steps.last().sequence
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
        if (run.status !in setOf(
                com.irminsul.codex.domain.agent.AgentRunStatus.QUEUED.name,
                com.irminsul.codex.domain.agent.AgentRunStatus.RUNNING.name,
                com.irminsul.codex.domain.agent.AgentRunStatus.FAILED.name,
                com.irminsul.codex.domain.agent.AgentRunStatus.INTERRUPTED.name,
                com.irminsul.codex.domain.agent.AgentRunStatus.LEASE_EXPIRED.name,
                com.irminsul.codex.domain.agent.AgentRunStatus.CANCELLED.name
            )) return@withContext null
        if (run.status in setOf(
                com.irminsul.codex.domain.agent.AgentRunStatus.FAILED.name,
                com.irminsul.codex.domain.agent.AgentRunStatus.INTERRUPTED.name,
                com.irminsul.codex.domain.agent.AgentRunStatus.LEASE_EXPIRED.name,
                com.irminsul.codex.domain.agent.AgentRunStatus.CANCELLED.name
            )
        ) {
            // Terminal runs are reclaimable only when a durable checkpoint still needs
            // explicit recovery or independent reconciliation. A queued run interrupted
            // before dispatch has nothing left to recover and must not acquire a new lease.
            if (!hasRecoverableCheckpoint(runId)) return@withContext null
        }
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
            nowEpochMillis, expiresAt, lease.heartbeatAtEpochMillis
        )
        if (renewed != 1) return@withContext null
        AgentRunLease(lease.runId, lease.ownerToken, lease.fencingGeneration,
            lease.acquiredAtEpochMillis, nowEpochMillis, expiresAt)
    }

    override suspend fun releaseTerminalRunOwnership(
        runId: String,
        releasedAtEpochMillis: Long
    ): Boolean = withContext(ioDispatcher) {
        require(runId.isNotBlank() && releasedAtEpochMillis >= 0)
        dao.releaseTerminalRunOwnershipIfUnowned(runId, releasedAtEpochMillis) == 1
    }

    override suspend fun releaseRunOwnership(
        lease: AgentRunLease,
        releasedAtEpochMillis: Long
    ): Boolean = withContext(ioDispatcher) {
        require(releasedAtEpochMillis >= lease.heartbeatAtEpochMillis)
        dao.releaseRunOwnershipIfCurrent(
            lease.runId, lease.ownerToken.sha256Hex(), lease.fencingGeneration,
            releasedAtEpochMillis, lease.heartbeatAtEpochMillis
        ) == 1
    }

    override suspend fun isCurrentRunOwner(
        lease: AgentRunLease,
        nowEpochMillis: Long
    ): Boolean = withContext(ioDispatcher) {
        require(nowEpochMillis >= 0)
        dao.isCurrentRunOwner(
            lease.runId, lease.ownerToken.sha256Hex(), lease.fencingGeneration,
            nowEpochMillis, lease.heartbeatAtEpochMillis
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
            require(step.runId == lease.runId && nowEpochMillis >= lease.heartbeatAtEpochMillis)
            val record = step.toExecutionStepRecord()
            val inserted = dao.insertExecutionStepOwned(
                record.id, record.runId, record.sequence, record.toolCallId, record.idempotencyKey,
                record.status, record.createdAtEpochMillis, record.updatedAtEpochMillis,
                record.encryptedPayload, record.resourceIdentitySha256,
                record.providerConfigurationFingerprintSha256, record.credentialGenerationReference,
                lease.ownerToken.sha256Hex(), lease.fencingGeneration,
                nowEpochMillis, lease.heartbeatAtEpochMillis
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
                check(dao.isCurrentRunOwner(
                lease.runId, lease.ownerToken.sha256Hex(), lease.fencingGeneration,
                nowEpochMillis, lease.heartbeatAtEpochMillis
            )) {
                    "Execution owner lease expired or was superseded."
                }
                return@withContext
            }
            check(step.updatedAtEpochMillis > current.updatedAtEpochMillis)
            val updated = dao.updateExecutionStepIfStatusOwned(
                currentRecord.id, currentRecord.runId, currentRecord.idempotencyKey,
                currentRecord.status, currentRecord.encryptedPayload, step.status.name,
                step.updatedAtEpochMillis, cipher.encryptExecutionStep(step),
                lease.ownerToken.sha256Hex(), lease.fencingGeneration, nowEpochMillis,
                step.effectAdapterId, step.effectAdapterVersion,
                step.argumentsJson.sha256Hex(), step.resourceIdentitySha256,
                step.providerConfigurationFingerprintSha256, step.credentialGenerationReference,
                lease.heartbeatAtEpochMillis
            )
            check(updated == 1) {
                "Execution owner lease or checkpoint changed; reload ownership and checkpoint before retrying."
            }
        }

    override suspend fun persistReconciliationReceipt(
        receipt: AgentEffectReconciliationReceipt,
        lease: AgentRunLease,
        nowEpochMillis: Long
    ) = withContext(ioDispatcher) {
        require(receipt.runId == lease.runId && nowEpochMillis >= receipt.observedAtEpochMillis)
        check(dao.isCurrentRunOwner(
            lease.runId, lease.ownerToken.sha256Hex(), lease.fencingGeneration,
            nowEpochMillis, lease.heartbeatAtEpochMillis
        )) { "Reconciliation receipt requires the current unexpired run owner." }

        val stepRecord = dao.getExecutionStep(receipt.stepId)
            ?: error("Reconciliation checkpoint '${receipt.stepId}' no longer exists.")
        val step = cipher.decryptExecutionStep(stepRecord)
        check(step.runId == receipt.runId && step.toolCallId == receipt.callId &&
            step.idempotencyKey == receipt.idempotencyKey &&
            step.argumentsJson.sha256Hex() == receipt.requestFingerprintSha256 &&
            step.effectAdapterId == receipt.adapterId &&
            step.effectAdapterVersion == receipt.adapterVersion &&
            step.resourceIdentitySha256 != null &&
            step.resourceIdentitySha256 == receipt.resourceIdentitySha256 &&
            step.providerConfigurationFingerprintSha256 != null &&
            step.providerConfigurationFingerprintSha256 == receipt.providerConfigurationFingerprintSha256 &&
            step.credentialGenerationReference != null &&
            step.credentialGenerationReference == receipt.credentialGenerationReference &&
            step.status == com.irminsul.codex.domain.agent.AgentExecutionStepStatus.OUTCOME_UNKNOWN
        ) { "Reconciliation receipt does not match the unresolved original external call." }

        val existing = dao.getEffectReconciliationObservation(receipt.observationId)
        if (existing != null) {
            check(cipher.decryptReconciliationReceipt(existing) == receipt) {
                "Conflicting reconciliation evidence already exists for this observation."
            }
            return@withContext
        }
        val inserted = dao.insertEffectReconciliationReceiptOwned(
            receipt.observationId,
            receipt.idempotencyKey,
            receipt.runId,
            receipt.stepId,
            receipt.callId,
            receipt.adapterId,
            receipt.outcome.name,
            receipt.observedAtEpochMillis,
            cipher.encryptReconciliationReceipt(receipt),
            receipt.adapterVersion,
            receipt.requestFingerprintSha256,
            receipt.resourceIdentitySha256,
            receipt.providerConfigurationFingerprintSha256,
            receipt.credentialGenerationReference,
            lease.ownerToken.sha256Hex(),
            lease.fencingGeneration,
            nowEpochMillis,
            lease.heartbeatAtEpochMillis
        )
        check(inserted != -1L) {
            "Run ownership expired, was superseded, or the original checkpoint changed before receipt persistence."
        }
    }

    override suspend fun getReconciliationReceipt(
        idempotencyKey: String
    ): AgentEffectReconciliationReceipt? = withContext(ioDispatcher) {
        require(idempotencyKey.isNotBlank())
        dao.getEffectReconciliationReceipt(idempotencyKey)?.let(cipher::decryptReconciliationReceipt)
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
        encryptedPayload = cipher.encryptExecutionStep(this),
        resourceIdentitySha256 = resourceIdentitySha256,
        providerConfigurationFingerprintSha256 = providerConfigurationFingerprintSha256,
        credentialGenerationReference = credentialGenerationReference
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
