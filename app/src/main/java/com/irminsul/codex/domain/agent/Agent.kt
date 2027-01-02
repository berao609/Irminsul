package com.irminsul.codex.domain.agent

data class AgentProfile(
    val id: String,
    val name: String,
    val role: String,
    val instructions: String,
    val enabled: Boolean = true,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long
) {
    init {
        require(id.isNotBlank())
        require(name.isNotBlank() && name.length <= MAX_NAME_CHARS)
        require(role.isNotBlank() && role.length <= MAX_ROLE_CHARS)
        require(instructions.isNotBlank() && instructions.length <= MAX_INSTRUCTION_CHARS)
        require(createdAtEpochMillis >= 0 && updatedAtEpochMillis >= createdAtEpochMillis)
    }

    companion object {
        const val ASSISTANT_CHAT_AGENT_ID = "__assistant_chat_lifecycle__"
        const val MAX_NAME_CHARS = 80
        const val MAX_ROLE_CHARS = 80
        const val MAX_INSTRUCTION_CHARS = 8_000
    }
}

data class AgentRun(
    val id: String,
    val agentId: String,
    val prompt: String,
    val status: AgentRunStatus,
    val result: String? = null,
    val createdAtEpochMillis: Long,
    val startedAtEpochMillis: Long? = null,
    val finishedAtEpochMillis: Long? = null
) {
    init {
        require(id.isNotBlank() && agentId.isNotBlank())
        require(prompt.isNotBlank() && prompt.length <= MAX_PROMPT_CHARS)
        require(result == null || (result.isNotBlank() && result.length <= MAX_RESULT_CHARS))
        require(createdAtEpochMillis >= 0)
        require(startedAtEpochMillis == null || startedAtEpochMillis >= createdAtEpochMillis)
        require(status != AgentRunStatus.RUNNING || startedAtEpochMillis != null)
        require(status != AgentRunStatus.QUEUED || startedAtEpochMillis == null)
        require(finishedAtEpochMillis == null || finishedAtEpochMillis >= (startedAtEpochMillis ?: createdAtEpochMillis))
        require((status in AgentRunStatus.TERMINAL) == (finishedAtEpochMillis != null))
    }

    companion object {
        const val MAX_PROMPT_CHARS = 8_000
        const val MAX_RESULT_CHARS = 20_000
    }
}

enum class AgentRunStatus {
    QUEUED, RUNNING, COMPLETED, FAILED, INTERRUPTED, CANCELLED, REJECTED, LEASE_EXPIRED;

    companion object {
        val TERMINAL = setOf(COMPLETED, FAILED, INTERRUPTED, CANCELLED, REJECTED, LEASE_EXPIRED)
    }
}
