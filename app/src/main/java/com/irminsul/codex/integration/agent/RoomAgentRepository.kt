package com.irminsul.codex.integration.agent

import com.irminsul.codex.data.agent.AgentDao
import com.irminsul.codex.data.agent.AgentProfileRecord
import com.irminsul.codex.data.agent.AgentRunRecord
import com.irminsul.codex.domain.agent.AgentProfile
import com.irminsul.codex.domain.agent.AgentRepository
import com.irminsul.codex.domain.agent.AgentRun
import com.irminsul.codex.domain.agent.AgentRunStatus
import com.irminsul.codex.integration.security.AgentCipher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class RoomAgentRepository(
    private val dao: AgentDao,
    private val cipher: AgentCipher,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : AgentRepository {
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
        dao.listAgents(limit).map(cipher::decryptAgent)
    }

    override suspend fun deleteAgent(id: String) = withContext(ioDispatcher) {
        dao.deleteAgent(id)
        Unit
    }

    override suspend fun createRun(run: AgentRun) = withContext(ioDispatcher) {
        dao.insertRun(run.toRecord())
    }

    override suspend fun updateRun(run: AgentRun) = withContext(ioDispatcher) {
        check(dao.updateRun(run.toRecord()) == 1) { "Agent run '${run.id}' no longer exists." }
    }

    override suspend fun listRuns(agentId: String?, limit: Int): List<AgentRun> = withContext(ioDispatcher) {
        require(limit in 1..AgentRepository.MAX_PAGE_SIZE)
        dao.listRuns(agentId, limit).map(cipher::decryptRun)
    }

    private fun AgentRun.toRecord() = AgentRunRecord(
        id = id,
        agentId = agentId,
        status = status.name,
        createdAtEpochMillis = createdAtEpochMillis,
        finishedAtEpochMillis = finishedAtEpochMillis,
        encryptedPayload = cipher.encryptRun(this)
    )
}
