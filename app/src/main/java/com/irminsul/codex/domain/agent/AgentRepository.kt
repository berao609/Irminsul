package com.irminsul.codex.domain.agent

interface AgentRepository {
    suspend fun createAgent(agent: AgentProfile)
    suspend fun updateAgent(agent: AgentProfile)
    suspend fun getAgent(id: String): AgentProfile?
    suspend fun listAgents(limit: Int = DEFAULT_PAGE_SIZE): List<AgentProfile>
    suspend fun deleteAgent(id: String)
    suspend fun createRun(run: AgentRun)
    suspend fun updateRun(run: AgentRun)
    suspend fun listRuns(agentId: String? = null, limit: Int = DEFAULT_PAGE_SIZE): List<AgentRun>

    companion object {
        const val DEFAULT_PAGE_SIZE = 50
        const val MAX_PAGE_SIZE = 200
    }
}
