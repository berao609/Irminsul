package com.irminsul.codex.domain.agent

/**
 * Validates durable agent-run state changes.
 *
 * Runs are deliberately not replayed after interruption: only the original
 * execution may advance a queued/running record, and terminal records are immutable.
 */
object AgentRunTransition {
    fun validate(previous: AgentRun, next: AgentRun) {
        require(previous.id == next.id) { "An agent run ID cannot change." }
        require(previous.agentId == next.agentId) { "An agent run cannot change its owner." }
        require(previous.prompt == next.prompt) { "An agent run prompt is immutable." }
        require(previous.createdAtEpochMillis == next.createdAtEpochMillis) {
            "An agent run creation time is immutable."
        }

        if (previous == next) return

        val allowed = when (previous.status) {
            AgentRunStatus.QUEUED -> next.status == AgentRunStatus.RUNNING ||
                next.status == AgentRunStatus.FAILED
            AgentRunStatus.RUNNING -> next.status == AgentRunStatus.COMPLETED ||
                next.status == AgentRunStatus.FAILED
            AgentRunStatus.COMPLETED, AgentRunStatus.FAILED -> false
        }
        require(allowed) {
            "Invalid agent run transition: ${previous.status} -> ${next.status}."
        }
    }
}
