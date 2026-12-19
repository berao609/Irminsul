package com.irminsul.codex.domain.agent

data class AgentExecutionStep(
    val id: String,
    val runId: String,
    val sequence: Int,
    val toolCallId: String,
    val idempotencyKey: String,
    val toolName: String,
    val argumentsJson: String,
    val status: AgentExecutionStepStatus,
    val resultJson: String? = null,
    val failureReason: String? = null,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    /** Encrypted-at-rest before-image for a reversible local mutation, recorded before dispatch. */
    val mutationBeforeImageJson: String? = null
) {
    init {
        require(id.isNotBlank() && runId.isNotBlank())
        require(sequence >= 0)
        require(toolCallId.isNotBlank() && idempotencyKey.isNotBlank())
        require(toolName.isNotBlank() && toolName.length <= MAX_TOOL_NAME_CHARS)
        require(argumentsJson.isNotBlank() && argumentsJson.length <= MAX_PAYLOAD_CHARS)
        require(resultJson == null || resultJson.length <= MAX_PAYLOAD_CHARS)
        require(failureReason == null || failureReason.length <= MAX_FAILURE_CHARS)
        require(mutationBeforeImageJson == null || mutationBeforeImageJson.length <= MAX_PAYLOAD_CHARS)
        require(createdAtEpochMillis >= 0 && updatedAtEpochMillis >= createdAtEpochMillis)
        require(status == AgentExecutionStepStatus.SUCCEEDED || resultJson == null)
        require(status == AgentExecutionStepStatus.FAILED || status == AgentExecutionStepStatus.OUTCOME_UNKNOWN || failureReason == null)
    }

    companion object {
        const val MAX_TOOL_NAME_CHARS = 128
        const val MAX_PAYLOAD_CHARS = 64_000
        const val MAX_FAILURE_CHARS = 2_000
    }
}

enum class AgentExecutionStepStatus {
    PREPARED,
    AWAITING_APPROVAL,
    APPROVED,
    EXECUTING,
    SUCCEEDED,
    FAILED,
    OUTCOME_UNKNOWN,
    CANCELLED
}

object AgentExecutionStepTransition {
    fun validate(previous: AgentExecutionStep, next: AgentExecutionStep) {
        require(previous.id == next.id && previous.runId == next.runId)
        require(previous.sequence == next.sequence)
        require(previous.toolCallId == next.toolCallId)
        require(previous.idempotencyKey == next.idempotencyKey)
        require(previous.toolName == next.toolName)
        require(previous.argumentsJson == next.argumentsJson)
        require(previous.createdAtEpochMillis == next.createdAtEpochMillis)
        if (previous == next) return
        if (previous.mutationBeforeImageJson != null) {
            require(next.mutationBeforeImageJson == previous.mutationBeforeImageJson) {
                "A recorded mutation before-image is immutable."
            }
        } else if (next.mutationBeforeImageJson != null) {
            require(previous.status == AgentExecutionStepStatus.EXECUTING && next.status == AgentExecutionStepStatus.EXECUTING) {
                "A mutation before-image must be recorded while the step is executing."
            }
        }
        if (previous.status == AgentExecutionStepStatus.EXECUTING &&
            next.status == AgentExecutionStepStatus.EXECUTING
        ) {
            require(previous.mutationBeforeImageJson == null && next.mutationBeforeImageJson != null) {
                "An in-flight checkpoint may only update in place to persist its first mutation before-image."
            }
        }

        val allowed = when (previous.status) {
            AgentExecutionStepStatus.PREPARED ->
                next.status == AgentExecutionStepStatus.AWAITING_APPROVAL ||
                    next.status == AgentExecutionStepStatus.APPROVED ||
                    next.status == AgentExecutionStepStatus.FAILED ||
                    next.status == AgentExecutionStepStatus.CANCELLED
            AgentExecutionStepStatus.AWAITING_APPROVAL ->
                next.status == AgentExecutionStepStatus.APPROVED ||
                    next.status == AgentExecutionStepStatus.FAILED ||
                    next.status == AgentExecutionStepStatus.CANCELLED
            AgentExecutionStepStatus.APPROVED ->
                next.status == AgentExecutionStepStatus.EXECUTING ||
                    next.status == AgentExecutionStepStatus.FAILED ||
                    next.status == AgentExecutionStepStatus.CANCELLED
            AgentExecutionStepStatus.EXECUTING ->
                next.status == AgentExecutionStepStatus.EXECUTING ||
                    next.status == AgentExecutionStepStatus.SUCCEEDED ||
                    next.status == AgentExecutionStepStatus.FAILED ||
                    next.status == AgentExecutionStepStatus.OUTCOME_UNKNOWN
            AgentExecutionStepStatus.SUCCEEDED,
            AgentExecutionStepStatus.FAILED,
            AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            AgentExecutionStepStatus.CANCELLED -> false
        }
        require(allowed) { "Invalid execution step transition: ${previous.status} -> ${next.status}." }
    }
}
