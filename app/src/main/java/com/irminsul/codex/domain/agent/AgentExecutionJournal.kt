package com.irminsul.codex.domain.agent

/** Durable encrypted journal for tool-call checkpoints. Implementations must enforce CAS transitions. */
interface AgentExecutionJournal {
    suspend fun createStep(step: AgentExecutionStep)
    suspend fun updateStep(step: AgentExecutionStep)
    suspend fun getStep(id: String): AgentExecutionStep?
    suspend fun listSteps(runId: String, limit: Int = DEFAULT_PAGE_SIZE): List<AgentExecutionStep>

    /** Closes unstarted work and marks in-flight side effects uncertain after process interruption. */
    suspend fun recoverInterruptedSteps(runId: String, recoveredAtEpochMillis: Long)

    companion object {
        const val DEFAULT_PAGE_SIZE = 100
        const val MAX_PAGE_SIZE = 500
    }
}
