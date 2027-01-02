package com.irminsul.codex.domain.agent

/** Durable encrypted journal for tool-call checkpoints. Implementations must enforce CAS transitions. */
interface AgentExecutionJournal {
    suspend fun createStep(step: AgentExecutionStep)
    suspend fun updateStep(step: AgentExecutionStep)
    suspend fun getStep(id: String): AgentExecutionStep?
    suspend fun listSteps(runId: String, limit: Int = DEFAULT_PAGE_SIZE): List<AgentExecutionStep>

    /** Verifies that every persisted run-local identity key resolves to this exact checkpoint. */
    suspend fun hasUniqueStepIdentity(step: AgentExecutionStep): Boolean {
        val page = listSteps(step.runId, MAX_PAGE_SIZE)
        if (page.size == MAX_PAGE_SIZE) return false
        val candidates = page.filter {
            it.id == step.id || it.toolCallId == step.toolCallId ||
                it.sequence == step.sequence || it.idempotencyKey == step.idempotencyKey
        }
        return candidates.size == 1 && candidates.single() == step
    }

    suspend fun nextStepSequence(runId: String): Int {
        val page = listSteps(runId, MAX_PAGE_SIZE)
        check(page.size < MAX_PAGE_SIZE) { "This journal cannot determine the next sequence from a truncated page." }
        return Math.addExact(page.maxOfOrNull { it.sequence } ?: -1, 1)
    }

    suspend fun getStepByToolCallId(runId: String, toolCallId: String): AgentExecutionStep? {
        val page = listSteps(runId, MAX_PAGE_SIZE)
        val match = page.firstOrNull { it.toolCallId == toolCallId }
        check(match != null || page.size < MAX_PAGE_SIZE) {
            "This journal cannot verify a tool-call identity beyond its first page."
        }
        return match
    }

    suspend fun hasRecoverableCheckpoint(runId: String): Boolean {
        val page = listSteps(runId, MAX_PAGE_SIZE)
        if (page.size == MAX_PAGE_SIZE) return true
        return page.any {
            it.status == AgentExecutionStepStatus.OUTCOME_UNKNOWN ||
                it.status == AgentExecutionStepStatus.EXECUTING ||
                (
                    it.retrySafety == AgentExecutionRetrySafety.LOCAL_IDEMPOTENT &&
                        it.status in setOf(
                            AgentExecutionStepStatus.PREPARED,
                            AgentExecutionStepStatus.AWAITING_APPROVAL,
                            AgentExecutionStepStatus.APPROVED,
                            AgentExecutionStepStatus.RECOVERY_PENDING
                        )
                    )
        }
    }

    suspend fun hasUnresolvedCheckpoint(runId: String): Boolean {
        val page = listSteps(runId, MAX_PAGE_SIZE)
        if (page.size == MAX_PAGE_SIZE) return true
        return page.any {
            it.status in setOf(
                AgentExecutionStepStatus.OUTCOME_UNKNOWN,
                AgentExecutionStepStatus.RECOVERY_PENDING,
                AgentExecutionStepStatus.PREPARED,
                AgentExecutionStepStatus.AWAITING_APPROVAL,
                AgentExecutionStepStatus.APPROVED,
                AgentExecutionStepStatus.EXECUTING,
                AgentExecutionStepStatus.INTERRUPTED,
                AgentExecutionStepStatus.LEASE_EXPIRED,
                AgentExecutionStepStatus.CANCELLED
            )
        }
    }

    suspend fun hasConfirmedExternalFailure(runId: String): Boolean {
        val page = listSteps(runId, MAX_PAGE_SIZE)
        if (page.size == MAX_PAGE_SIZE) return true
        return page.any { it.status == AgentExecutionStepStatus.OUTCOME_CONFIRMED_FAILURE }
    }

    /** Returns the immutable owner/run record needed to validate a recovered checkpoint. */
    suspend fun getRun(runId: String): AgentRun? = null


    /** Owner-bound variants are mandatory for production durable execution. */
    suspend fun createStepOwned(step: AgentExecutionStep, lease: AgentRunLease, nowEpochMillis: Long) {
        throw UnsupportedOperationException("This journal does not enforce fenced checkpoint creation.")
    }

    suspend fun updateStepOwned(step: AgentExecutionStep, lease: AgentRunLease, nowEpochMillis: Long) {
        throw UnsupportedOperationException("This journal does not enforce fenced checkpoint updates.")
    }

    suspend fun recordMutationBeforeImageOwned(
        stepId: String,
        beforeImageJson: String,
        recordedAtEpochMillis: Long,
        lease: AgentRunLease,
        nowEpochMillis: Long
    ) {
        require(beforeImageJson.isNotBlank() && beforeImageJson.length <= AgentExecutionStep.MAX_PAYLOAD_CHARS)
        require(recordedAtEpochMillis >= 0 && nowEpochMillis >= 0)
        val current = getStep(stepId) ?: error("Agent execution step '$stepId' no longer exists.")
        current.mutationBeforeImageJson?.let { existing ->
            check(existing == beforeImageJson) { "A different mutation before-image is already recorded." }
            // Idempotency must not bypass the current owner's fencing check.
            updateStepOwned(current, lease, nowEpochMillis)
            return
        }
        check(current.status == AgentExecutionStepStatus.EXECUTING)
        updateStepOwned(
            current.copy(
                mutationBeforeImageJson = beforeImageJson,
                updatedAtEpochMillis = maxOf(recordedAtEpochMillis, current.updatedAtEpochMillis + 1)
            ),
            lease,
            nowEpochMillis
        )
    }

    /**
     * Records a bounded before-image while the step is EXECUTING. Repeating the exact
     * same image is idempotent; changing it or recording after a terminal transition fails.
     */
    suspend fun recordMutationBeforeImage(
        stepId: String,
        beforeImageJson: String,
        recordedAtEpochMillis: Long
    ) {
        require(beforeImageJson.isNotBlank() && beforeImageJson.length <= AgentExecutionStep.MAX_PAYLOAD_CHARS)
        require(recordedAtEpochMillis >= 0)
        val current = getStep(stepId) ?: error("Agent execution step '$stepId' no longer exists.")
        current.mutationBeforeImageJson?.let { existing ->
            check(existing == beforeImageJson) { "A different mutation before-image is already recorded." }
            // Route the no-op through the repository so an active owner still fences
            // this legacy/unowned entry point.
            updateStep(current)
            return
        }
        check(current.status == AgentExecutionStepStatus.EXECUTING) {
            "Mutation before-images can only be recorded while a step is executing."
        }
        updateStep(current.copy(
            mutationBeforeImageJson = beforeImageJson,
            updatedAtEpochMillis = maxOf(recordedAtEpochMillis, current.updatedAtEpochMillis + 1)
        ))
    }

    /**
     * Closes unstarted work. Only explicitly local-idempotent approved/in-flight steps
     * become RECOVERY_PENDING; every other interrupted in-flight effect remains OUTCOME_UNKNOWN.
     * This classification never dispatches or resumes a tool.
     */
    @Deprecated("Use recoverInterruptedStepsOwned with a persisted fencing lease.")
    suspend fun recoverInterruptedSteps(runId: String, recoveredAtEpochMillis: Long) {
        throw UnsupportedOperationException("Unowned interrupted-step recovery is disabled.")
    }

    /** Classifies interrupted checkpoints only while holding the current durable run lease. */
    suspend fun recoverInterruptedStepsOwned(
        runId: String,
        lease: AgentRunLease,
        recoveredAtEpochMillis: Long
    ): AgentRunLease {
        throw UnsupportedOperationException("This journal does not support owner-fenced recovery.")
    }

    companion object {
        const val DEFAULT_PAGE_SIZE = 100
        const val MAX_PAGE_SIZE = 500
    }
}
