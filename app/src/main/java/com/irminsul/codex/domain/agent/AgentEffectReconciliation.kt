package com.irminsul.codex.domain.agent

import java.util.UUID

/** Stable identity supplied to an adapter that can independently inspect an external effect. */
data class AgentExternalEffectIdentity(
    val runId: String,
    val stepId: String,
    val callId: String,
    val idempotencyKey: String,
    val toolName: String,
    val argumentsSha256: String,
    val adapterVersion: String,
    val resourceIdentitySha256: String,
    val providerConfigurationFingerprintSha256: String? = null,
    val credentialGenerationReference: String? = null
) {
    init {
        require(runId.isNotBlank() && stepId.isNotBlank() && callId.isNotBlank())
        require(idempotencyKey.isNotBlank() && toolName.isNotBlank())
        require(argumentsSha256.matches(Regex("[0-9a-f]{64}")))
        require(adapterVersion.matches(Regex("[A-Za-z0-9][A-Za-z0-9._+-]{0,63}")))
        require(resourceIdentitySha256.matches(Regex("[0-9a-f]{64}")))
        require(providerConfigurationFingerprintSha256 == null || providerConfigurationFingerprintSha256.matches(Regex("[0-9a-f]{64}")))
        require(credentialGenerationReference == null || credentialGenerationReference.matches(Regex("[0-9a-fA-F-]{36}")))
    }
}

enum class AgentEffectReconciliationOutcome {
    CONFIRMED_SUCCESS,
    CONFIRMED_FAILURE,
    CONFLICT,
    OUTCOME_UNKNOWN,
    UNSUPPORTED
}

/** Adapter result. Confirmation requires an independently observed, bounded receipt. */
sealed interface AgentExternalEffectReconciliationResult {
    data class ConfirmedSuccess(
        val receiptPayloadJson: String,
        val observedAtEpochMillis: Long,
        val resourceRevision: String? = null
    ) : AgentExternalEffectReconciliationResult

    data class ConfirmedFailure(
        val receiptPayloadJson: String,
        val observedAtEpochMillis: Long,
        val reason: String,
        val resourceRevision: String? = null
    ) : AgentExternalEffectReconciliationResult

    data class Conflict(
        val observedAtEpochMillis: Long,
        val reason: String,
        val resourceRevision: String? = null
    ) : AgentExternalEffectReconciliationResult

    data class StillUnknown(
        val observedAtEpochMillis: Long,
        val reason: String
    ) : AgentExternalEffectReconciliationResult

    data class Unsupported(
        val observedAtEpochMillis: Long,
        val reason: String
    ) : AgentExternalEffectReconciliationResult
}

/** Encrypted durable evidence tying an adapter observation to the original tool call. */
data class AgentEffectReconciliationReceipt(
    val runId: String,
    val stepId: String,
    val callId: String,
    val idempotencyKey: String,
    val adapterId: String,
    val outcome: AgentEffectReconciliationOutcome,
    val observedAtEpochMillis: Long,
    val receiptPayloadJson: String? = null,
    val reason: String? = null,
    val resourceRevision: String? = null,
    /** Unique immutable observation identity; a call may have many observations. */
    val observationId: String = UUID.randomUUID().toString(),
    /** SHA-256 of the canonical original request arguments; never raw arguments. */
    val requestFingerprintSha256: String? = null,
    /** Version of the reconciler implementation that produced this evidence. */
    val adapterVersion: String? = null,
    /** SQL-visible digest binding this observation to the original external resource. */
    val resourceIdentitySha256: String? = null,
    val providerConfigurationFingerprintSha256: String? = null,
    val credentialGenerationReference: String? = null
) {
    init {
        require(observationId.matches(Regex("[0-9a-fA-F-]{36}")))
        require(requestFingerprintSha256 == null || requestFingerprintSha256.matches(Regex("[0-9a-f]{64}")))
        require(adapterVersion == null || adapterVersion.matches(Regex("[A-Za-z0-9][A-Za-z0-9._+-]{0,63}")))
        require(runId.isNotBlank() && stepId.isNotBlank() && callId.isNotBlank())
        require(idempotencyKey.isNotBlank() && adapterId.isNotBlank())
        require(observedAtEpochMillis >= 0)
        require(resourceIdentitySha256 == null || resourceIdentitySha256.matches(Regex("[0-9a-f]{64}")))
        require(providerConfigurationFingerprintSha256 == null || providerConfigurationFingerprintSha256.matches(Regex("[0-9a-f]{64}")))
        require(credentialGenerationReference == null || credentialGenerationReference.matches(Regex("[0-9a-fA-F-]{36}")))
        require(receiptPayloadJson == null || receiptPayloadJson.length <= 64_000)
        require(reason == null || reason.length <= 2_000)
        require(resourceRevision == null || resourceRevision.length <= 1_000)
        val requiresPayload = outcome == AgentEffectReconciliationOutcome.CONFIRMED_SUCCESS ||
            outcome == AgentEffectReconciliationOutcome.CONFIRMED_FAILURE
        require(requiresPayload == !receiptPayloadJson.isNullOrBlank()) {
            "Only independently confirmed outcomes may carry a receipt payload."
        }
        require(outcome == AgentEffectReconciliationOutcome.CONFIRMED_FAILURE ||
            outcome == AgentEffectReconciliationOutcome.CONFLICT ||
            outcome == AgentEffectReconciliationOutcome.OUTCOME_UNKNOWN ||
            outcome == AgentEffectReconciliationOutcome.UNSUPPORTED || reason == null || reason.isNotBlank())
        require(outcome !in setOf(
            AgentEffectReconciliationOutcome.CONFLICT,
            AgentEffectReconciliationOutcome.OUTCOME_UNKNOWN,
            AgentEffectReconciliationOutcome.UNSUPPORTED
        ) || !reason.isNullOrBlank())
        require(outcome != AgentEffectReconciliationOutcome.CONFIRMED_FAILURE || !reason.isNullOrBlank())
    }
}

interface AgentExternalEffectReconciler {
    /** Stable adapter identity; it must not be inferred from a tool name or provider brand. */
    val reconciliationAdapterId: String
    suspend fun reconcileExternalEffect(
        identity: AgentExternalEffectIdentity
    ): AgentExternalEffectReconciliationResult
}

interface AgentEffectReconciliationRepository {
    /** Exact duplicate receipt persistence is idempotent; conflicting evidence is rejected. */
    suspend fun persistReconciliationReceipt(
        receipt: AgentEffectReconciliationReceipt,
        lease: AgentRunLease,
        nowEpochMillis: Long
    )
    suspend fun getReconciliationReceipt(idempotencyKey: String): AgentEffectReconciliationReceipt?
}
