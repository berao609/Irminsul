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
import com.irminsul.codex.integration.security.AgentCipher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class RoomAgentRepository(
    private val dao: AgentDao,
    private val cipher: AgentCipher,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : AgentRepository, AgentExecutionJournal {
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
                            com.irminsul.codex.domain.agent.AgentExecutionStepStatus.CANCELLED
                        com.irminsul.codex.domain.agent.AgentExecutionStepStatus.APPROVED,
                        com.irminsul.codex.domain.agent.AgentExecutionStepStatus.EXECUTING ->
                            if (step.retrySafety ==
                                com.irminsul.codex.domain.agent.AgentExecutionRetrySafety.LOCAL_IDEMPOTENT
                            ) com.irminsul.codex.domain.agent.AgentExecutionStepStatus.RECOVERY_PENDING
                            else if (step.status ==
                                com.irminsul.codex.domain.agent.AgentExecutionStepStatus.EXECUTING
                            ) com.irminsul.codex.domain.agent.AgentExecutionStepStatus.OUTCOME_UNKNOWN
                            else com.irminsul.codex.domain.agent.AgentExecutionStepStatus.CANCELLED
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
