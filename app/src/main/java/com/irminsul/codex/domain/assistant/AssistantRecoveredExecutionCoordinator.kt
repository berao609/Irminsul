package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.agent.AgentExecutionJournal
import com.irminsul.codex.domain.agent.AgentExecutionStep
import com.irminsul.codex.domain.agent.AgentExecutionStepStatus
import com.irminsul.codex.domain.agent.AgentRunStatus
import com.irminsul.codex.domain.agent.AgentRunLease
import com.irminsul.codex.domain.agent.AgentRunOwnershipRepository
import com.irminsul.codex.domain.agent.AgentEffectReconciliationRepository
import com.irminsul.codex.domain.agent.AgentEffectReconciliationReceipt
import com.irminsul.codex.domain.agent.AgentEffectReconciliationOutcome
import com.irminsul.codex.domain.agent.AgentExternalEffectReconciliationResult
import com.irminsul.codex.domain.agent.AgentExecutionRetrySafety
import com.irminsul.codex.domain.model.StructuredData
import java.time.Clock
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

enum class AssistantRecoveryResumeStatus { RESUMED, RECONCILED_SUCCESS, RECONCILED_FAILURE, CONFLICT, UNSUPPORTED, BLOCKED, DENIED, FAILED, OUTCOME_UNKNOWN }

data class AssistantRecoveryResumeResult(
    val status: AssistantRecoveryResumeStatus,
    val message: String,
    val dispatchResult: AssistantToolDispatchResult? = null
)

/**
 * Explicit, one-checkpoint recovery path. Startup recovery never calls this class.
 * The checkpoint is claimed with a CAS transition before asking for approval, so
 * concurrent/repeated requests cannot dispatch the same step twice.
 */
class AssistantRecoveredExecutionCoordinator(
    private val journal: AgentExecutionJournal,
    private val dispatcher: AssistantToolDispatcher,
    private val authorizer: AssistantExecutionAuthorizer,
    private val clock: Clock = Clock.systemUTC(),
    private val recoveryCapabilityVerifier: suspend (AgentExecutionStep) -> Boolean = { true },
    // Keep this verifier last: existing trailing-lambda callers must continue to
    // bind to provider identity validation rather than silently changing meaning.
    private val providerIdentityVerifier: suspend (AgentExecutionStep) -> Boolean = { false }
) {
    suspend fun resume(
        stepId: String,
        policy: AssistantToolExecutionPolicy,
        confirmationProvider: suspend (AssistantToolCall, AssistantToolDispatchResult) -> AssistantToolConfirmation
    ): AssistantRecoveryResumeResult {
        if (!policy.canExecuteActions) return blocked("Action execution is not currently authorized.")
        val step = journal.getStep(stepId) ?: return blocked("The recovery checkpoint no longer exists.")
        if (!step.isRecoveryEligible || !dispatcher.isRecoveryEligible(step)) {
            return blocked("This checkpoint is no longer eligible for automatic recovery.")
        }
        val run = journal.getRun(step.runId)
            ?: return blocked("The original run cannot be verified; recovery was not attempted.")
        if (run.id != step.runId || run.status !in setOf(
                AgentRunStatus.FAILED, AgentRunStatus.INTERRUPTED, AgentRunStatus.LEASE_EXPIRED,
                AgentRunStatus.CANCELLED
            )) {
            return blocked("The original run identity or interrupted state could not be verified.")
        }
        val ownership = journal as? AgentRunOwnershipRepository
            ?: return blocked("Durable run ownership is unavailable; recovery was not attempted.")
        var lease: AgentRunLease? = ownership.claimRunOwnership(
            run.id,
            UUID.randomUUID().toString().replace("-", ""),
            clock.millis().coerceAtLeast(0),
            RECOVERY_LEASE_DURATION_MILLIS
        ) ?: return blocked("Another worker owns this recovery attempt.")
        val leaseMutex = Mutex()
        suspend fun <T> withCurrentLease(block: suspend (AgentRunLease) -> T): T {
            leaseMutex.lock()
            try {
                return block(checkNotNull(lease) { "Recovery ownership lease is unavailable." })
            } finally {
                leaseMutex.unlock()
            }
        }
        suspend fun releaseCurrentLease() {
            leaseMutex.lock()
            try {
                val current = lease ?: return
                ownership.releaseRunOwnership(
                    current, clock.millis().coerceAtLeast(current.heartbeatAtEpochMillis)
                )
                lease = null
            } finally {
                leaseMutex.unlock()
            }
        }
        suspend fun cancelCurrent(stepToCancel: AgentExecutionStep) {
            withCurrentLease { current -> cancel(stepToCancel, current) }
        }
        val heartbeat = CoroutineScope(currentCoroutineContext()).launch {
            while (isActive) {
                delay(RECOVERY_LEASE_HEARTBEAT_INTERVAL_MILLIS)
                val renewed = withCurrentLease { current ->
                    val next = ownership.renewRunOwnership(
                        current,
                        clock.millis().coerceAtLeast(current.heartbeatAtEpochMillis),
                        RECOVERY_LEASE_DURATION_MILLIS
                    )
                    if (next != null) lease = next
                    next
                }
                check(renewed != null) { "Recovery ownership lease was lost." }
            }
        }
        try {
        val siblings = journal.listSteps(step.runId, AgentExecutionJournal.MAX_PAGE_SIZE)
        if (siblings.count { it.id == step.id } != 1 ||
            siblings.count { it.toolCallId == step.toolCallId } != 1 ||
            siblings.count { it.sequence == step.sequence } != 1 ||
            siblings.count { it.idempotencyKey == step.idempotencyKey } != 1
        ) return blocked("The original step/call identity is ambiguous.")
        val arguments = try {
            RecoveryArgumentsJson.decodeObject(step.argumentsJson)
        } catch (_: Exception) {
            return blocked("The saved tool arguments could not be safely decoded.")
        }
        if (RecoveryArgumentsJson.encode(arguments) != step.argumentsJson) {
            return blocked("The saved tool arguments are not in canonical form.")
        }
        if (!dispatcher.isRecoveryHandlerCompatible(step) ||
            step.retrySafety != AgentExecutionRetrySafety.LOCAL_IDEMPOTENT
        ) return blocked("The current tool handler no longer matches the persisted local-idempotency guarantee.")
        if (!recoveryCapabilityVerifier(step)) {
            cancelCurrent(step)
            return blocked("The tool capability is no longer granted; recovery was cancelled.")
        }

        val call = AssistantToolCall(step.toolCallId, step.toolName, arguments)
        when (val authorization = authorizer.authorize()) {
            is AssistantExecutionAuthorization.Blocked ->
                return blocked("Authorization must be restored before recovery: ${authorization.reason}.")
            AssistantExecutionAuthorization.Allowed -> Unit
        }

        val awaiting = step.copy(
            status = AgentExecutionStepStatus.AWAITING_APPROVAL,
            failureReason = null,
            updatedAtEpochMillis = nextTimestamp(step)
        )
        try {
            withCurrentLease { current ->
                journal.updateStepOwned(
                    awaiting,
                    current,
                    clock.millis().coerceAtLeast(current.heartbeatAtEpochMillis)
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return blocked("Another recovery request claimed or changed this checkpoint.")
        }

        val identity = executionIdentity(awaiting) { beforeImage ->
            withCurrentLease { current ->
                val now = clock.millis().coerceAtLeast(current.heartbeatAtEpochMillis)
                journal.recordMutationBeforeImageOwned(
                    step.id, beforeImage, now, current, now
                )
            }
        }
        val preview = dispatcher.dispatchAsync(
            call = call,
            policy = policy,
            executionIdentity = identity,
            requireFreshConfirmation = true
        )
        if (preview.status != AssistantToolDispatchStatus.CONFIRMATION_REQUIRED) {
            cancelCurrent(awaiting)
            return AssistantRecoveryResumeResult(
                AssistantRecoveryResumeStatus.BLOCKED,
                "The current target or tool configuration failed validation; no replay occurred.",
                preview
            )
        }

        val confirmation = try {
            confirmationProvider(call, preview)
        } catch (cancelled: CancellationException) {
            cancelCurrent(awaiting)
            throw cancelled
        } catch (_: Exception) {
            cancelCurrent(awaiting)
            return blocked("Fresh approval could not be obtained; recovery was cancelled.")
        }
        if (confirmation !is AssistantToolConfirmation.Approved ||
            confirmation.callId != call.callId || confirmation.arguments != call.arguments
        ) {
            cancelCurrent(awaiting)
            return AssistantRecoveryResumeResult(
                AssistantRecoveryResumeStatus.DENIED,
                "The exact recovered action was not approved; nothing was replayed."
            )
        }

        if (!recoveryCapabilityVerifier(step) || !dispatcher.isRecoveryHandlerCompatible(step)) {
            cancelCurrent(awaiting)
            return blocked("The tool capability changed while approval was pending.")
        }
        when (val authorization = authorizer.authorize()) {
            is AssistantExecutionAuthorization.Blocked -> {
                cancelCurrent(awaiting)
                return blocked("Authorization changed while approval was pending: ${authorization.reason}.")
            }
            AssistantExecutionAuthorization.Allowed -> Unit
        }
        if (!recoveryCapabilityVerifier(step)) {
            cancelCurrent(awaiting)
            return blocked("The tool capability changed while approval was pending.")
        }

        val approved = awaiting.copy(
            status = AgentExecutionStepStatus.APPROVED,
            updatedAtEpochMillis = nextTimestamp(awaiting)
        )
        try {
            withCurrentLease { current ->
                journal.updateStepOwned(
                    approved,
                    current,
                    clock.millis().coerceAtLeast(current.heartbeatAtEpochMillis)
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return blocked("The checkpoint changed before approval could be committed.")
        }

        when (val authorization = authorizer.authorize()) {
            is AssistantExecutionAuthorization.Blocked -> {
                cancelCurrent(approved)
                return blocked("Authorization changed before dispatch: ${authorization.reason}.")
            }
            AssistantExecutionAuthorization.Allowed -> Unit
        }
        if (!recoveryCapabilityVerifier(step) || !dispatcher.isRecoveryHandlerCompatible(step)) {
            cancelCurrent(approved)
            return blocked("The tool capability changed before dispatch.")
        }

        val executing = approved.copy(
            status = AgentExecutionStepStatus.EXECUTING,
            updatedAtEpochMillis = nextTimestamp(approved)
        )
        try {
            withCurrentLease { current ->
                journal.updateStepOwned(
                    executing,
                    current,
                    clock.millis().coerceAtLeast(current.heartbeatAtEpochMillis)
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return blocked("The checkpoint could not be claimed for dispatch.")
        }
        when (val authorization = authorizer.authorize()) {
            is AssistantExecutionAuthorization.Blocked -> {
                val failed = executing.copy(
                    status = AgentExecutionStepStatus.FAILED,
                    failureReason = "Authorization changed immediately before dispatch: ${authorization.reason}."
                        .take(AgentExecutionStep.MAX_FAILURE_CHARS),
                    updatedAtEpochMillis = nextTimestamp(executing)
                )
                try {
                    withCurrentLease { current ->
                journal.updateStepOwned(
                    failed,
                    current,
                    clock.millis().coerceAtLeast(current.heartbeatAtEpochMillis)
                )
            }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // The authorization denial remains authoritative; the stale or unavailable
                    // journal is left for the fenced startup-recovery path to classify.
                }
                return blocked("Authorization changed immediately before dispatch: ${authorization.reason}.")
            }
            AssistantExecutionAuthorization.Allowed -> Unit
        }
        // The authorization check above may suspend while grants or provider state change.
        // Re-read capability state after it and immediately before invoking the effect driver.
        if (!recoveryCapabilityVerifier(step) || !dispatcher.isRecoveryHandlerCompatible(step)) {
            val failed = executing.copy(
                status = AgentExecutionStepStatus.FAILED,
                failureReason = "The tool capability changed immediately before dispatch; no effect was invoked."
                    .take(AgentExecutionStep.MAX_FAILURE_CHARS),
                updatedAtEpochMillis = nextTimestamp(executing)
            )
            try {
                withCurrentLease { current ->
                        journal.updateStepOwned(
                            failed,
                            current,
                            clock.millis().coerceAtLeast(current.heartbeatAtEpochMillis)
                        )
                    }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep the checkpoint fenced for startup recovery if the denial cannot be persisted.
            }
            return blocked("The tool capability changed immediately before dispatch; recovery was cancelled.")
        }

        val dispatch = dispatcher.dispatchAsync(
            call = call,
            policy = policy,
            confirmation = confirmation,
            executionIdentity = executionIdentity(executing) { beforeImage ->
                withCurrentLease { current ->
                    val now = clock.millis().coerceAtLeast(current.heartbeatAtEpochMillis)
                    journal.recordMutationBeforeImageOwned(
                        executing.id, beforeImage, now, current, now
                    )
                }
            },
            requireFreshConfirmation = true,
            preDispatchGuard = {
                authorizer.authorize() is AssistantExecutionAuthorization.Allowed &&
                    recoveryCapabilityVerifier(step) &&
                    dispatcher.isRecoveryHandlerCompatible(step)
            }
        )
        val latest = journal.getStep(executing.id) ?: executing
        val terminal = when (dispatch.status) {
            AssistantToolDispatchStatus.SUCCESS -> latest.copy(
                status = AgentExecutionStepStatus.SUCCEEDED,
                resultJson = encodeResult(dispatch),
                failureReason = null,
                updatedAtEpochMillis = nextTimestamp(latest)
            )
            AssistantToolDispatchStatus.OUTCOME_UNKNOWN -> latest.copy(
                status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
                resultJson = null,
                failureReason = dispatch.message.take(AgentExecutionStep.MAX_FAILURE_CHARS),
                updatedAtEpochMillis = nextTimestamp(latest)
            )
            else -> latest.copy(
                status = AgentExecutionStepStatus.FAILED,
                resultJson = null,
                failureReason = dispatch.message.take(AgentExecutionStep.MAX_FAILURE_CHARS),
                updatedAtEpochMillis = nextTimestamp(latest)
            )
        }
        try {
            withCurrentLease { current ->
                journal.updateStepOwned(
                    terminal,
                    current,
                    clock.millis().coerceAtLeast(current.heartbeatAtEpochMillis)
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return AssistantRecoveryResumeResult(
                AssistantRecoveryResumeStatus.OUTCOME_UNKNOWN,
                "The adapter returned, but its terminal journal update failed. Verify the local target; do not create a new execution key.",
                dispatch
            )
        }
        val status = when (terminal.status) {
            AgentExecutionStepStatus.SUCCEEDED -> AssistantRecoveryResumeStatus.RESUMED
            AgentExecutionStepStatus.OUTCOME_UNKNOWN -> AssistantRecoveryResumeStatus.OUTCOME_UNKNOWN
            else -> AssistantRecoveryResumeStatus.FAILED
        }
        return AssistantRecoveryResumeResult(status, dispatch.message, dispatch)
        } finally {
            withContext(NonCancellable) {
                heartbeat.cancelAndJoin()
                releaseCurrentLease()
            }
        }
    }

    companion object {
        private const val RECOVERY_LEASE_DURATION_MILLIS = 60_000L
        private const val RECOVERY_LEASE_HEARTBEAT_INTERVAL_MILLIS = 20_000L
    }


    /**
     * Reconciles an uncertain external effect without replaying it. A confirmed
     * terminal checkpoint is impossible until its encrypted, identity-bound receipt
     * has been persisted by the canonical repository.
     */
    suspend fun reconcileUnknownEffect(stepId: String): AssistantRecoveryResumeResult {
        val step = journal.getStep(stepId) ?: return blocked("The uncertain checkpoint no longer exists.")
        if (step.providerConfigurationFingerprintSha256.isNullOrBlank() ||
            step.credentialGenerationReference.isNullOrBlank() ||
            !providerIdentityMatches(step)
        ) {
            return blocked("The provider configuration or credential generation changed; reconciliation was not attempted.")
        }
        if (step.status != AgentExecutionStepStatus.OUTCOME_UNKNOWN ||
            step.retrySafety != AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED
        ) return blocked("Only an uncertain external effect can enter adapter reconciliation.")
        val run = journal.getRun(step.runId)
            ?: return blocked("The original run cannot be verified; reconciliation was not attempted.")
        if (run.id != step.runId || run.status !in setOf(
                AgentRunStatus.FAILED, AgentRunStatus.INTERRUPTED, AgentRunStatus.LEASE_EXPIRED,
                AgentRunStatus.CANCELLED
            )) {
            return blocked("The original run identity or failed state could not be verified.")
        }
        if (!recoveryCapabilityVerifier(step)) {
            return blocked("The tool capability is no longer granted; reconciliation was not attempted.")
        }
        val ownership = journal as? AgentRunOwnershipRepository
            ?: return blocked("Durable ownership is unavailable; reconciliation was not attempted.")
        val receiptRepository = journal as? AgentEffectReconciliationRepository
            ?: return blocked("Encrypted reconciliation receipt storage is unavailable.")
        val requestFingerprint = MessageDigest.getInstance("SHA-256")
            .digest(step.argumentsJson.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val resourceIdentity = step.resourceIdentitySha256
            ?: return blocked("The original checkpoint has no resource identity; reconciliation remains disabled.")
        val adapterId = dispatcher.reconciliationAdapterId(step.toolName)
            ?.takeIf { it == step.effectAdapterId }
        val adapterVersion = dispatcher.effectAdapterVersion(step.toolName)
            ?.takeIf { it == step.effectAdapterVersion }
        if (adapterId == null || adapterVersion == null) return AssistantRecoveryResumeResult(
            AssistantRecoveryResumeStatus.UNSUPPORTED,
            "The current adapter identity/version does not match the original checkpoint. The external effect remains unknown."
        )
            ?: return AssistantRecoveryResumeResult(
                AssistantRecoveryResumeStatus.UNSUPPORTED,
                "No current adapter exposes an independent reconciliation contract. The external effect remains unknown."
            )
        var lease: AgentRunLease? = ownership.claimRunOwnership(
            run.id, UUID.randomUUID().toString().replace("-", ""),
            clock.millis().coerceAtLeast(0), RECOVERY_LEASE_DURATION_MILLIS
        ) ?: return blocked("Another worker owns this reconciliation attempt.")
        val leaseMutex = Mutex()
        suspend fun <T> withCurrentLease(block: suspend (AgentRunLease) -> T): T {
            leaseMutex.lock()
            try {
                return block(checkNotNull(lease) { "Reconciliation ownership lease is unavailable." })
            } finally {
                leaseMutex.unlock()
            }
        }
        suspend fun releaseCurrentLease() {
            leaseMutex.lock()
            try {
                val current = lease ?: return
                ownership.releaseRunOwnership(
                    current, clock.millis().coerceAtLeast(current.heartbeatAtEpochMillis)
                )
                lease = null
            } finally {
                leaseMutex.unlock()
            }
        }
        val heartbeat = CoroutineScope(currentCoroutineContext()).launch {
            while (isActive) {
                delay(RECOVERY_LEASE_HEARTBEAT_INTERVAL_MILLIS)
                val renewed = withCurrentLease { current ->
                    val next = ownership.renewRunOwnership(
                        current,
                        clock.millis().coerceAtLeast(current.heartbeatAtEpochMillis),
                        RECOVERY_LEASE_DURATION_MILLIS
                    )
                    if (next != null) lease = next
                    next
                }
                check(renewed != null) { "Reconciliation ownership lease was lost." }
            }
        }
        return try {
            when (val authorization = authorizer.authorize()) {
                is AssistantExecutionAuthorization.Blocked ->
                    return blocked("Current authorization does not permit reconciliation: ${authorization.reason}.")
                AssistantExecutionAuthorization.Allowed -> Unit
            }
            val existing = receiptRepository.getReconciliationReceipt(step.idempotencyKey)
            if (existing != null) {
                if (existing.runId != step.runId || existing.stepId != step.id ||
                    existing.callId != step.toolCallId || existing.idempotencyKey != step.idempotencyKey ||
                    existing.adapterId != adapterId ||
                    existing.resourceIdentitySha256 != resourceIdentity ||
                    (existing.adapterVersion != null && existing.adapterVersion != adapterVersion) ||
                    (existing.requestFingerprintSha256 != null && existing.requestFingerprintSha256 != requestFingerprint) ||
                    (existing.providerConfigurationFingerprintSha256 != null &&
                        existing.providerConfigurationFingerprintSha256 != step.providerConfigurationFingerprintSha256) ||
                    (existing.credentialGenerationReference != null &&
                        existing.credentialGenerationReference != step.credentialGenerationReference)
                ) return blocked("Persisted reconciliation observation does not match the current adapter or original request.")
            }
            val reusable = existing?.takeIf {
                it.requestFingerprintSha256 == requestFingerprint &&
                    it.resourceIdentitySha256 == resourceIdentity &&
                    it.adapterVersion == adapterVersion &&
                    it.providerConfigurationFingerprintSha256 == step.providerConfigurationFingerprintSha256 &&
                    it.credentialGenerationReference == step.credentialGenerationReference &&
                    it.outcome in setOf(AgentEffectReconciliationOutcome.CONFIRMED_SUCCESS,
                        AgentEffectReconciliationOutcome.CONFIRMED_FAILURE, AgentEffectReconciliationOutcome.CONFLICT)
            }
            val receipt = if (reusable != null) {
                reusable
            } else {
                when (val authorization = authorizer.authorize()) {
                    is AssistantExecutionAuthorization.Blocked ->
                        return blocked("Authorization changed before adapter reconciliation: ${authorization.reason}.")
                    AssistantExecutionAuthorization.Allowed -> Unit
                }
                if (!providerIdentityMatches(step)) {
                    return blocked("The provider configuration or credential generation changed before adapter reconciliation; the external effect remains unknown.")
                }
                if (!recoveryCapabilityVerifier(step)) {
                    return blocked("The tool capability changed before adapter reconciliation; the external effect remains unknown.")
                }
                val observed = dispatcher.reconcileExternalEffect(step)
                    ?: return AssistantRecoveryResumeResult(
                        AssistantRecoveryResumeStatus.UNSUPPORTED,
                        "The adapter no longer exposes reconciliation. The external effect remains unknown."
                    )
                if (!providerIdentityMatches(step)) {
                    return blocked("The provider configuration or credential generation changed during adapter reconciliation; its observation was not accepted.")
                }
                // Reconciliation can wait on a remote provider. Re-check authorization after
                // that wait and before persisting/accepting its observation so a revoked grant
                // cannot authorize a late receipt or terminal checkpoint transition.
                when (val authorization = authorizer.authorize()) {
                    is AssistantExecutionAuthorization.Blocked ->
                        return blocked("Authorization changed during adapter reconciliation: ${authorization.reason}. The observation was not accepted.")
                    AssistantExecutionAuthorization.Allowed -> Unit
                }
                if (!recoveryCapabilityVerifier(step)) {
                    return blocked("The tool capability changed during adapter reconciliation; the observation was not accepted.")
                }
                check(observed.adapterId == adapterId && observed.adapterVersion == adapterVersion) {
                    "Adapter identity or version changed during reconciliation."
                }
                val mapped = when (val result = observed.result) {
                    is AgentExternalEffectReconciliationResult.ConfirmedSuccess ->
                        AgentEffectReconciliationReceipt(
                            step.runId, step.id, step.toolCallId, step.idempotencyKey, adapterId,
                            AgentEffectReconciliationOutcome.CONFIRMED_SUCCESS,
                            result.observedAtEpochMillis, result.receiptPayloadJson, null, result.resourceRevision,
                            requestFingerprintSha256 = requestFingerprint,
                            adapterVersion = adapterVersion,
                            resourceIdentitySha256 = step.resourceIdentitySha256,
                            providerConfigurationFingerprintSha256 = step.providerConfigurationFingerprintSha256,
                            credentialGenerationReference = step.credentialGenerationReference
                        )
                    is AgentExternalEffectReconciliationResult.ConfirmedFailure ->
                        AgentEffectReconciliationReceipt(
                            step.runId, step.id, step.toolCallId, step.idempotencyKey, adapterId,
                            AgentEffectReconciliationOutcome.CONFIRMED_FAILURE,
                            result.observedAtEpochMillis, result.receiptPayloadJson, result.reason, result.resourceRevision,
                            requestFingerprintSha256 = requestFingerprint,
                            adapterVersion = adapterVersion,
                            resourceIdentitySha256 = step.resourceIdentitySha256,
                            providerConfigurationFingerprintSha256 = step.providerConfigurationFingerprintSha256,
                            credentialGenerationReference = step.credentialGenerationReference
                        )
                    is AgentExternalEffectReconciliationResult.Conflict ->
                        AgentEffectReconciliationReceipt(
                            step.runId, step.id, step.toolCallId, step.idempotencyKey, adapterId,
                            AgentEffectReconciliationOutcome.CONFLICT,
                            result.observedAtEpochMillis, null, result.reason, result.resourceRevision,
                            requestFingerprintSha256 = requestFingerprint,
                            adapterVersion = adapterVersion,
                            resourceIdentitySha256 = step.resourceIdentitySha256,
                            providerConfigurationFingerprintSha256 = step.providerConfigurationFingerprintSha256,
                            credentialGenerationReference = step.credentialGenerationReference
                        )
                    is AgentExternalEffectReconciliationResult.StillUnknown ->
                        AgentEffectReconciliationReceipt(
                            step.runId, step.id, step.toolCallId, step.idempotencyKey, adapterId,
                            AgentEffectReconciliationOutcome.OUTCOME_UNKNOWN,
                            result.observedAtEpochMillis, null, result.reason,
                            requestFingerprintSha256 = requestFingerprint,
                            adapterVersion = adapterVersion,
                            resourceIdentitySha256 = step.resourceIdentitySha256,
                            providerConfigurationFingerprintSha256 = step.providerConfigurationFingerprintSha256,
                            credentialGenerationReference = step.credentialGenerationReference
                        )
                    is AgentExternalEffectReconciliationResult.Unsupported ->
                        AgentEffectReconciliationReceipt(
                            step.runId, step.id, step.toolCallId, step.idempotencyKey, adapterId,
                            AgentEffectReconciliationOutcome.UNSUPPORTED,
                            result.observedAtEpochMillis, null, result.reason,
                            requestFingerprintSha256 = requestFingerprint,
                            adapterVersion = adapterVersion,
                            resourceIdentitySha256 = step.resourceIdentitySha256,
                            providerConfigurationFingerprintSha256 = step.providerConfigurationFingerprintSha256,
                            credentialGenerationReference = step.credentialGenerationReference
                        )
                }
                withCurrentLease { current ->
                    receiptRepository.persistReconciliationReceipt(
                        mapped, current, clock.millis().coerceAtLeast(current.heartbeatAtEpochMillis)
                    )
                }
                receiptRepository.getReconciliationReceipt(step.idempotencyKey)
                    ?.takeIf { it.observationId == mapped.observationId }
                    ?: error("Reconciliation observation was not durable after persistence.")
            }
            // A receipt can be durable before the checkpoint transition. Revalidate
            // the live provider configuration and credential generation at the final
            // acceptance boundary, including when a previously persisted receipt is reused.
            if (!providerIdentityMatches(step)) {
                return blocked("The provider configuration or credential generation changed before the reconciliation result could be accepted. The external effect remains recorded without terminal confirmation.")
            }
            when (val authorization = authorizer.authorize()) {
                is AssistantExecutionAuthorization.Blocked ->
                    return blocked("Authorization changed before the reconciliation result could be accepted: ${authorization.reason}. The external effect remains recorded without terminal confirmation.")
                AssistantExecutionAuthorization.Allowed -> Unit
            }
            if (!recoveryCapabilityVerifier(step)) {
                return blocked("The tool capability changed before the reconciliation result could be accepted. The external effect remains unknown.")
            }
            val latest = journal.getStep(step.id) ?: error("The original checkpoint disappeared.")
            check(latest.status == AgentExecutionStepStatus.OUTCOME_UNKNOWN &&
                latest.runId == receipt.runId && latest.toolCallId == receipt.callId &&
                latest.idempotencyKey == receipt.idempotencyKey &&
                latest.resourceIdentitySha256 == receipt.resourceIdentitySha256) {
                "The uncertain checkpoint changed while reconciliation was in progress."
            }
            when (receipt.outcome) {
                AgentEffectReconciliationOutcome.CONFIRMED_SUCCESS -> {
                    val confirmed = latest.copy(
                        status = AgentExecutionStepStatus.OUTCOME_CONFIRMED_SUCCESS,
                        resultJson = """{"reconciliation":"CONFIRMED_SUCCESS","adapter":${RecoveryArgumentsJson.quote(adapterId)}}""",
                        failureReason = null,
                        updatedAtEpochMillis = nextTimestamp(latest)
                    )
                    withCurrentLease { current ->
                journal.updateStepOwned(
                    confirmed,
                    current,
                    clock.millis().coerceAtLeast(current.heartbeatAtEpochMillis)
                )
            }
                    AssistantRecoveryResumeResult(
                        AssistantRecoveryResumeStatus.RECONCILED_SUCCESS,
                        "The adapter independently confirmed the original external effect. No replay occurred."
                    )
                }
                AgentEffectReconciliationOutcome.CONFLICT -> AssistantRecoveryResumeResult(
                    AssistantRecoveryResumeStatus.CONFLICT,
                    (receipt.reason ?: "The external resource changed after the original operation.") +
                        " No mutation was replayed; resolve the conflict before continuing."
                )
                AgentEffectReconciliationOutcome.OUTCOME_UNKNOWN -> AssistantRecoveryResumeResult(
                    AssistantRecoveryResumeStatus.OUTCOME_UNKNOWN,
                    receipt.reason ?: "The external effect remains unknown. No mutation was replayed."
                )
                AgentEffectReconciliationOutcome.UNSUPPORTED -> AssistantRecoveryResumeResult(
                    AssistantRecoveryResumeStatus.UNSUPPORTED,
                    receipt.reason ?: "The adapter does not support safe reconciliation. No mutation was replayed."
                )
                AgentEffectReconciliationOutcome.CONFIRMED_FAILURE -> {
                    val confirmed = latest.copy(
                        status = AgentExecutionStepStatus.OUTCOME_CONFIRMED_FAILURE,
                        resultJson = null,
                        failureReason = (receipt.reason ?: "The adapter independently confirmed failure.")
                            .take(AgentExecutionStep.MAX_FAILURE_CHARS),
                        updatedAtEpochMillis = nextTimestamp(latest)
                    )
                    withCurrentLease { current ->
                    journal.updateStepOwned(
                        confirmed,
                        current,
                        clock.millis().coerceAtLeast(current.heartbeatAtEpochMillis)
                    )
                }
                    AssistantRecoveryResumeResult(
                        AssistantRecoveryResumeStatus.RECONCILED_FAILURE,
                        "The adapter independently confirmed that the original external effect failed. No replay occurred."
                    )
                }

            }
        } finally {
            withContext(NonCancellable) {
                heartbeat.cancelAndJoin()
                releaseCurrentLease()
            }
        }
    }

    private suspend fun providerIdentityMatches(step: AgentExecutionStep): Boolean =
        try {
            providerIdentityVerifier(step)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }

    private fun executionIdentity(
        step: AgentExecutionStep,
        recordBeforeImage: suspend (String) -> Unit
    ) = AssistantToolExecutionIdentity(
        runId = step.runId,
        stepId = step.id,
        callId = step.toolCallId,
        idempotencyKey = step.idempotencyKey,
        resourceIdentitySha256 = step.resourceIdentitySha256,
        argumentsSha256 = MessageDigest.getInstance("SHA-256")
            .digest(step.argumentsJson.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) },
        providerConfigurationFingerprintSha256 = step.providerConfigurationFingerprintSha256,
        credentialGenerationReference = step.credentialGenerationReference
    ) { beforeImage -> recordBeforeImage(beforeImage) }

    private suspend fun cancel(step: AgentExecutionStep, lease: AgentRunLease) {
        val latest = journal.getStep(step.id) ?: return
        if (latest.status != AgentExecutionStepStatus.RECOVERY_PENDING &&
            latest.status != AgentExecutionStepStatus.AWAITING_APPROVAL &&
            latest.status != AgentExecutionStepStatus.APPROVED
        ) return
        journal.updateStepOwned(latest.copy(
            status = AgentExecutionStepStatus.CANCELLED,
            failureReason = null,
            updatedAtEpochMillis = nextTimestamp(latest)
        ), lease, clock.millis().coerceAtLeast(lease.heartbeatAtEpochMillis))
    }

    private fun nextTimestamp(step: AgentExecutionStep) =
        maxOf(clock.millis().coerceAtLeast(0), step.updatedAtEpochMillis + 1)

    private fun blocked(message: String) =
        AssistantRecoveryResumeResult(AssistantRecoveryResumeStatus.BLOCKED, message)

    private fun encodeResult(result: AssistantToolDispatchResult): String =
        """{"status":"${result.status.name}","message":${RecoveryArgumentsJson.quote(result.message)}}"""
}

/** Strict bounded parser/writer for the canonical JSON subset used by StructuredData. */
internal object RecoveryArgumentsJson {
    fun decodeObject(source: String): StructuredData.ObjectValue {
        require(source.length <= AgentExecutionStep.MAX_PAYLOAD_CHARS)
        val parser = Parser(source)
        val value = parser.value(0)
        parser.finish()
        return value as? StructuredData.ObjectValue ?: error("Arguments must be an object.")
    }

    fun encode(value: StructuredData): String = when (value) {
        is StructuredData.ObjectValue -> value.fields.toSortedMap().entries.joinToString(separator = ",", prefix = "{", postfix = "}") {
            "${quote(it.key)}:${encode(it.value)}"
        }
        is StructuredData.ArrayValue -> value.items.joinToString(separator = ",", prefix = "[", postfix = "]") { encode(it) }
        is StructuredData.StringValue -> quote(value.value)
        is StructuredData.NumberValue -> value.value.toBigDecimalOrNull()?.toPlainString()
            ?: error("Invalid number.")
        is StructuredData.BooleanValue -> value.value.toString()
        StructuredData.NullValue -> "null"
    }

    fun quote(value: String): String = buildString {
        append('"')
        value.forEach { ch ->
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) append("\\u%04x".format(ch.code)) else append(ch)
            }
        }
        append('"')
    }

    private class Parser(private val source: String) {
        private var index = 0
        fun finish() { whitespace(); require(index == source.length) { "Trailing JSON content." } }

        fun value(depth: Int): StructuredData {
            require(depth <= 32) { "JSON nesting is too deep." }
            whitespace()
            require(index < source.length) { "Unexpected end of JSON." }
            return when (source[index]) {
                '{' -> objectValue(depth + 1)
                '[' -> arrayValue(depth + 1)
                '"' -> StructuredData.StringValue(string())
                't' -> { literal("true"); StructuredData.BooleanValue(true) }
                'f' -> { literal("false"); StructuredData.BooleanValue(false) }
                'n' -> { literal("null"); StructuredData.NullValue }
                '-', in '0'..'9' -> number()
                else -> error("Invalid JSON value.")
            }
        }

        private fun objectValue(depth: Int): StructuredData.ObjectValue {
            index++
            whitespace()
            val fields = linkedMapOf<String, StructuredData>()
            if (take('}')) return StructuredData.ObjectValue(fields)
            while (true) {
                whitespace()
                require(index < source.length && source[index] == '"') { "Expected object key." }
                val key = string()
                require(!fields.containsKey(key)) { "Duplicate object key." }
                whitespace()
                require(take(':')) { "Expected colon." }
                fields[key] = value(depth)
                whitespace()
                if (take('}')) break
                require(take(',')) { "Expected comma." }
            }
            return StructuredData.ObjectValue(fields)
        }

        private fun arrayValue(depth: Int): StructuredData.ArrayValue {
            index++
            whitespace()
            val items = mutableListOf<StructuredData>()
            if (take(']')) return StructuredData.ArrayValue(items)
            while (true) {
                require(items.size < 10_000) { "Array is too large." }
                items += value(depth)
                whitespace()
                if (take(']')) break
                require(take(',')) { "Expected comma." }
            }
            return StructuredData.ArrayValue(items)
        }

        private fun string(): String {
            require(take('"'))
            val out = StringBuilder()
            while (index < source.length) {
                val ch = source[index++]
                when (ch) {
                    '"' -> return out.toString()
                    '\\' -> {
                        require(index < source.length)
                        when (val escaped = source[index++]) {
                            '"', '\\', '/' -> out.append(escaped)
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                require(index + 4 <= source.length)
                                out.append(source.substring(index, index + 4).toInt(16).toChar())
                                index += 4
                            }
                            else -> error("Invalid string escape.")
                        }
                    }
                    else -> {
                        require(ch.code >= 0x20) { "Control character in JSON string." }
                        out.append(ch)
                    }
                }
                require(out.length <= AgentExecutionStep.MAX_PAYLOAD_CHARS)
            }
            error("Unterminated JSON string.")
        }

        private fun number(): StructuredData.NumberValue {
            val start = index
            if (take('-')) Unit
            if (take('0')) {
                require(index == source.length || source[index] !in '0'..'9') { "Leading zero." }
            } else {
                require(index < source.length && source[index] in '1'..'9')
                while (index < source.length && source[index].isDigit()) index++
            }
            if (take('.')) {
                require(index < source.length && source[index].isDigit())
                while (index < source.length && source[index].isDigit()) index++
            }
            if (index < source.length && source[index] in "eE") {
                index++
                if (index < source.length && source[index] in "+-") index++
                require(index < source.length && source[index].isDigit())
                while (index < source.length && source[index].isDigit()) index++
            }
            val raw = source.substring(start, index)
            require(raw.toBigDecimalOrNull() != null)
            return StructuredData.NumberValue(raw)
        }

        private fun literal(text: String) {
            require(source.startsWith(text, index))
            index += text.length
        }
        private fun whitespace() { while (index < source.length && source[index].isWhitespace()) index++ }
        private fun take(ch: Char): Boolean {
            if (index < source.length && source[index] == ch) { index++; return true }
            return false
        }
    }
}
