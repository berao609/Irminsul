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
    val mutationBeforeImageJson: String? = null,
    /** Persisted adapter guarantee; legacy/missing metadata is always non-retryable. */
    val retrySafety: AgentExecutionRetrySafety = AgentExecutionRetrySafety.NEVER,
    /** Immutable adapter identity captured when the original call was prepared. */
    val effectAdapterId: String? = null,
    /** Exact adapter implementation contract captured before the original dispatch. */
    val effectAdapterVersion: String? = null,
    /** SHA-256 of the normalized external resource identity, captured before dispatch. */
    val resourceIdentitySha256: String? = null,
    /** Exact provider configuration fingerprint that produced this tool proposal. */
    val providerConfigurationFingerprintSha256: String? = null,
    /** Opaque reference to the credential generation used for the provider request. */
    val credentialGenerationReference: String? = null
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
        require(effectAdapterId == null || (effectAdapterId.isNotBlank() && effectAdapterId.length <= 128))
        require(effectAdapterVersion == null || effectAdapterVersion.matches(Regex("[A-Za-z0-9][A-Za-z0-9._+-]{0,63}")))
        require(resourceIdentitySha256 == null || resourceIdentitySha256.matches(Regex("[0-9a-f]{64}")))
        require(providerConfigurationFingerprintSha256 == null || providerConfigurationFingerprintSha256.matches(Regex("[0-9a-f]{64}")))
        require(credentialGenerationReference == null || credentialGenerationReference.matches(Regex("[0-9a-fA-F-]{36}")))
        require(status !in setOf(AgentExecutionStepStatus.OUTCOME_CONFIRMED_SUCCESS,
            AgentExecutionStepStatus.OUTCOME_CONFIRMED_FAILURE) || !effectAdapterId.isNullOrBlank())
        require(createdAtEpochMillis >= 0 && updatedAtEpochMillis >= createdAtEpochMillis)
        require(status == AgentExecutionStepStatus.SUCCEEDED ||
            status == AgentExecutionStepStatus.OUTCOME_CONFIRMED_SUCCESS || resultJson == null)
        require(status != AgentExecutionStepStatus.RECOVERY_PENDING || retrySafety == AgentExecutionRetrySafety.LOCAL_IDEMPOTENT) {
            "Only explicitly local-idempotent steps can enter recovery pending."
        }
        require(status in setOf(AgentExecutionStepStatus.FAILED, AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            AgentExecutionStepStatus.RECOVERY_PENDING, AgentExecutionStepStatus.INTERRUPTED,
            AgentExecutionStepStatus.LEASE_EXPIRED, AgentExecutionStepStatus.OUTCOME_CONFIRMED_FAILURE) || failureReason == null)
    }

    /** True only for interrupted local effects protected by the same durable idempotency key. */
    val isRecoveryEligible: Boolean
        get() = status == AgentExecutionStepStatus.RECOVERY_PENDING &&
            retrySafety == AgentExecutionRetrySafety.LOCAL_IDEMPOTENT

    companion object {
        const val MAX_TOOL_NAME_CHARS = 128
        const val MAX_PAYLOAD_CHARS = 64_000
        const val MAX_FAILURE_CHARS = 2_000
    }
}

enum class AgentExecutionRetrySafety {
    /** Default for legacy handlers, external effects, and adapters without a proven guarantee. */
    NEVER,
    /** Local canonical-store mutation is idempotent under the persisted execution key. */
    LOCAL_IDEMPOTENT,
    /** External adapter may have committed; independently reconcile before any further action. */
    EXTERNAL_RECONCILIATION_REQUIRED
}

enum class AgentExecutionStepStatus {
    PREPARED,
    AWAITING_APPROVAL,
    APPROVED,
    EXECUTING,
    SUCCEEDED,
    FAILED,
    REJECTED,
    INTERRUPTED,
    LEASE_EXPIRED,
    OUTCOME_UNKNOWN,
    OUTCOME_CONFIRMED_SUCCESS,
    OUTCOME_CONFIRMED_FAILURE,
    CANCELLED,
    RECOVERY_PENDING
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
        require(previous.retrySafety == next.retrySafety) { "A persisted retry-safety guarantee is immutable." }
        require(previous.effectAdapterId == next.effectAdapterId) { "The original effect adapter identity is immutable." }
        require(previous.effectAdapterVersion == next.effectAdapterVersion) { "The original effect adapter version is immutable." }
        require(previous.resourceIdentitySha256 == next.resourceIdentitySha256) { "The original external resource identity is immutable." }
        require(previous.providerConfigurationFingerprintSha256 == next.providerConfigurationFingerprintSha256) { "The original provider configuration identity is immutable." }
        require(previous.credentialGenerationReference == next.credentialGenerationReference) { "The original provider credential generation is immutable." }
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
                    next.status == AgentExecutionStepStatus.REJECTED ||
                    next.status == AgentExecutionStepStatus.INTERRUPTED ||
                    next.status == AgentExecutionStepStatus.CANCELLED ||
                    (next.status == AgentExecutionStepStatus.RECOVERY_PENDING &&
                        previous.retrySafety == AgentExecutionRetrySafety.LOCAL_IDEMPOTENT)
            AgentExecutionStepStatus.AWAITING_APPROVAL ->
                next.status == AgentExecutionStepStatus.APPROVED ||
                    next.status == AgentExecutionStepStatus.FAILED ||
                    next.status == AgentExecutionStepStatus.REJECTED ||
                    next.status == AgentExecutionStepStatus.INTERRUPTED ||
                    next.status == AgentExecutionStepStatus.CANCELLED ||
                    (next.status == AgentExecutionStepStatus.RECOVERY_PENDING &&
                        previous.retrySafety == AgentExecutionRetrySafety.LOCAL_IDEMPOTENT)
            AgentExecutionStepStatus.APPROVED ->
                next.status == AgentExecutionStepStatus.EXECUTING ||
                    next.status == AgentExecutionStepStatus.FAILED ||
                    next.status == AgentExecutionStepStatus.REJECTED ||
                    next.status == AgentExecutionStepStatus.INTERRUPTED ||
                    next.status == AgentExecutionStepStatus.CANCELLED ||
                    (next.status == AgentExecutionStepStatus.RECOVERY_PENDING &&
                        previous.retrySafety == AgentExecutionRetrySafety.LOCAL_IDEMPOTENT)
            AgentExecutionStepStatus.EXECUTING ->
                next.status == AgentExecutionStepStatus.EXECUTING ||
                    next.status == AgentExecutionStepStatus.SUCCEEDED ||
                    next.status == AgentExecutionStepStatus.FAILED ||
                    next.status == AgentExecutionStepStatus.OUTCOME_UNKNOWN ||
                    next.status == AgentExecutionStepStatus.INTERRUPTED ||
                    next.status == AgentExecutionStepStatus.LEASE_EXPIRED ||
                    (next.status == AgentExecutionStepStatus.RECOVERY_PENDING &&
                        previous.retrySafety == AgentExecutionRetrySafety.LOCAL_IDEMPOTENT)
            AgentExecutionStepStatus.RECOVERY_PENDING ->
                next.status == AgentExecutionStepStatus.AWAITING_APPROVAL ||
                    next.status == AgentExecutionStepStatus.CANCELLED
            AgentExecutionStepStatus.OUTCOME_UNKNOWN ->
                next.status == AgentExecutionStepStatus.OUTCOME_CONFIRMED_SUCCESS ||
                    next.status == AgentExecutionStepStatus.OUTCOME_CONFIRMED_FAILURE
            AgentExecutionStepStatus.SUCCEEDED,
            AgentExecutionStepStatus.FAILED,
            AgentExecutionStepStatus.REJECTED,
            AgentExecutionStepStatus.INTERRUPTED,
            AgentExecutionStepStatus.LEASE_EXPIRED,
            AgentExecutionStepStatus.OUTCOME_CONFIRMED_SUCCESS,
            AgentExecutionStepStatus.OUTCOME_CONFIRMED_FAILURE,
            AgentExecutionStepStatus.CANCELLED -> false
        }
        require(allowed) { "Invalid execution step transition: ${previous.status} -> ${next.status}." }
    }
}
