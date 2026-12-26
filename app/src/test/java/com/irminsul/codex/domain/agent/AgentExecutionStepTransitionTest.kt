package com.irminsul.codex.domain.agent

import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentExecutionStepTransitionTest {
    private val prepared = AgentExecutionStep(
        id = "step-1",
        runId = "run-1",
        sequence = 0,
        toolCallId = "call-1",
        idempotencyKey = "run-1:0:call-1",
        toolName = "vault.note.update",
        argumentsJson = """{"path":"notes/a.md","content":"approved content"}""",
        status = AgentExecutionStepStatus.PREPARED,
        createdAtEpochMillis = 100,
        updatedAtEpochMillis = 100
    )

    @Test
    fun allowsApprovalAndSuccessfulExecutionPath() {
        val waiting = prepared.copy(status = AgentExecutionStepStatus.AWAITING_APPROVAL)
        AgentExecutionStepTransition.validate(prepared, waiting)
        val approved = waiting.copy(status = AgentExecutionStepStatus.APPROVED)
        AgentExecutionStepTransition.validate(waiting, approved)
        val executing = approved.copy(status = AgentExecutionStepStatus.EXECUTING)
        AgentExecutionStepTransition.validate(approved, executing)
        AgentExecutionStepTransition.validate(
            executing,
            executing.copy(
                status = AgentExecutionStepStatus.SUCCEEDED,
                resultJson = """{"revision":"abc"}"""
            )
        )
    }

    @Test
    fun permitsUnknownOutcomeButNeverAutomaticReplay() {
        val approved = prepared.copy(status = AgentExecutionStepStatus.APPROVED)
        val executing = approved.copy(status = AgentExecutionStepStatus.EXECUTING)
        AgentExecutionStepTransition.validate(approved, executing)
        val unknown = executing.copy(status = AgentExecutionStepStatus.OUTCOME_UNKNOWN)
        AgentExecutionStepTransition.validate(executing, unknown)
        assertThrows(IllegalArgumentException::class.java) {
            AgentExecutionStepTransition.validate(
                unknown,
                unknown.copy(status = AgentExecutionStepStatus.EXECUTING)
            )
        }
    }

    @Test
    fun uncertainExternalOutcomeRequiresDistinctConfirmedReceiptState() {
        val executing = prepared.copy(
            status = AgentExecutionStepStatus.EXECUTING,
            retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            effectAdapterId = "test.external.adapter.v1"
        )
        val unknown = executing.copy(
            status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            failureReason = "Provider response was lost.",
            updatedAtEpochMillis = 101
        )
        AgentExecutionStepTransition.validate(executing, unknown)
        assertThrows(IllegalArgumentException::class.java) {
            AgentExecutionStepTransition.validate(
                unknown,
                unknown.copy(status = AgentExecutionStepStatus.SUCCEEDED, resultJson = """{"status":"ok"}""", failureReason = null)
            )
        }
        val confirmed = unknown.copy(
            status = AgentExecutionStepStatus.OUTCOME_CONFIRMED_SUCCESS,
            resultJson = """{"reconciliation":"confirmed"}""",
            failureReason = null,
            updatedAtEpochMillis = 102
        )
        AgentExecutionStepTransition.validate(unknown, confirmed)
        assertThrows(IllegalArgumentException::class.java) {
            AgentExecutionStepTransition.validate(
                confirmed,
                confirmed.copy(status = AgentExecutionStepStatus.OUTCOME_UNKNOWN, resultJson = null, failureReason = "again")
            )
        }
    }

    @Test
    fun approvalRejectionAndProcessInterruptionAreNotUserCancellation() {
        val waiting = prepared.copy(status = AgentExecutionStepStatus.AWAITING_APPROVAL)
        val rejected = waiting.copy(status = AgentExecutionStepStatus.REJECTED, updatedAtEpochMillis = 101)
        AgentExecutionStepTransition.validate(waiting, rejected)
        val interrupted = prepared.copy(status = AgentExecutionStepStatus.INTERRUPTED, updatedAtEpochMillis = 101)
        AgentExecutionStepTransition.validate(prepared, interrupted)
        assertThrows(IllegalArgumentException::class.java) {
            AgentExecutionStepTransition.validate(rejected, rejected.copy(status = AgentExecutionStepStatus.CANCELLED))
        }
    }

    @Test
    fun rejectsChangesToCallIdentityOrArguments() {
        val approved = prepared.copy(status = AgentExecutionStepStatus.APPROVED)
        assertThrows(IllegalArgumentException::class.java) {
            AgentExecutionStepTransition.validate(approved, approved.copy(argumentsJson = "{}"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            AgentExecutionStepTransition.validate(approved, approved.copy(idempotencyKey = "other-key"))
        }
        val external = prepared.copy(
            retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            effectAdapterId = "provider.adapter.v1"
        )
        assertThrows(IllegalArgumentException::class.java) {
            AgentExecutionStepTransition.validate(
                external,
                external.copy(effectAdapterId = "provider.adapter.v2", updatedAtEpochMillis = 101)
            )
        }
    }

    @Test
    fun effectAdapterVersionIsImmutableAcrossStepTransitions() {
        val external = prepared.copy(
            retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            effectAdapterId = "provider.adapter.v1",
            effectAdapterVersion = "provider-reconciler-v1"
        )
        assertThrows(IllegalArgumentException::class.java) {
            AgentExecutionStepTransition.validate(
                external,
                external.copy(effectAdapterVersion = "provider-reconciler-v2", updatedAtEpochMillis = 101)
            )
        }
    }

    @Test
    fun terminalStatesCannotBeChanged() {
        val cancelled = prepared.copy(status = AgentExecutionStepStatus.CANCELLED)
        assertThrows(IllegalArgumentException::class.java) {
            AgentExecutionStepTransition.validate(
                cancelled,
                cancelled.copy(status = AgentExecutionStepStatus.APPROVED)
            )
        }
    }
    @Test
    fun onlyLocalIdempotentStepsCanEnterRecoveryPending() {
        val safe = prepared.copy(
            status = AgentExecutionStepStatus.EXECUTING,
            retrySafety = AgentExecutionRetrySafety.LOCAL_IDEMPOTENT
        )
        val pending = safe.copy(
            status = AgentExecutionStepStatus.RECOVERY_PENDING,
            failureReason = "Fresh approval is required.",
            updatedAtEpochMillis = safe.updatedAtEpochMillis + 1
        )
        AgentExecutionStepTransition.validate(safe, pending)
        assertTrue(pending.isRecoveryEligible)

        val external = safe.copy(retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED)
        assertThrows(IllegalArgumentException::class.java) {
            AgentExecutionStepTransition.validate(
                external,
                external.copy(status = AgentExecutionStepStatus.RECOVERY_PENDING, updatedAtEpochMillis = 102)
            )
        }
        val legacy = prepared.copy(status = AgentExecutionStepStatus.EXECUTING)
        assertThrows(IllegalArgumentException::class.java) {
            AgentExecutionStepTransition.validate(
                legacy,
                legacy.copy(status = AgentExecutionStepStatus.RECOVERY_PENDING, updatedAtEpochMillis = 102)
            )
        }
    }

    @Test
    fun safePreDispatchCheckpointsCanBeRecoveredOnlyThroughFreshApproval() {
        val safePrepared = prepared.copy(retrySafety = AgentExecutionRetrySafety.LOCAL_IDEMPOTENT)
        val pendingPrepared = safePrepared.copy(
            status = AgentExecutionStepStatus.RECOVERY_PENDING,
            failureReason = "Interrupted before approval."
        )
        AgentExecutionStepTransition.validate(safePrepared, pendingPrepared)
        val awaiting = safePrepared.copy(
            status = AgentExecutionStepStatus.AWAITING_APPROVAL,
            updatedAtEpochMillis = 101
        )
        val pendingAwaiting = awaiting.copy(
            status = AgentExecutionStepStatus.RECOVERY_PENDING,
            failureReason = "Approval was interrupted.",
            updatedAtEpochMillis = 102
        )
        AgentExecutionStepTransition.validate(awaiting, pendingAwaiting)
        val unsafe = prepared.copy(retrySafety = AgentExecutionRetrySafety.NEVER)
        assertThrows(IllegalArgumentException::class.java) {
            AgentExecutionStepTransition.validate(
                unsafe,
                unsafe.copy(status = AgentExecutionStepStatus.RECOVERY_PENDING, failureReason = "unsafe")
            )
        }
    }

    @Test
    fun recoveryPendingRequiresTransitionThroughFreshApprovalAndGuaranteeIsImmutable() {
        val pending = prepared.copy(
            status = AgentExecutionStepStatus.RECOVERY_PENDING,
            retrySafety = AgentExecutionRetrySafety.LOCAL_IDEMPOTENT,
            failureReason = "Renew approval before resume."
        )
        val awaiting = pending.copy(
            status = AgentExecutionStepStatus.AWAITING_APPROVAL,
            failureReason = null,
            updatedAtEpochMillis = 101
        )
        AgentExecutionStepTransition.validate(pending, awaiting)
        val approved = awaiting.copy(status = AgentExecutionStepStatus.APPROVED, updatedAtEpochMillis = 102)
        AgentExecutionStepTransition.validate(awaiting, approved)
        val executing = approved.copy(status = AgentExecutionStepStatus.EXECUTING, updatedAtEpochMillis = 103)
        AgentExecutionStepTransition.validate(approved, executing)

        assertThrows(IllegalArgumentException::class.java) {
            AgentExecutionStepTransition.validate(
                pending,
                pending.copy(retrySafety = AgentExecutionRetrySafety.NEVER, updatedAtEpochMillis = 101)
            )
        }
    }

    @Test
    fun recordsBeforeImageOnlyDuringExecutionAndKeepsItImmutable() {
        val executing = prepared.copy(status = AgentExecutionStepStatus.EXECUTING, updatedAtEpochMillis = 101)
        val recorded = executing.copy(
            mutationBeforeImageJson = """{"status":"OPEN","updated_at_epoch_ms":100}""",
            updatedAtEpochMillis = 102
        )
        AgentExecutionStepTransition.validate(executing, recorded)
        AgentExecutionStepTransition.validate(
            recorded,
            recorded.copy(status = AgentExecutionStepStatus.SUCCEEDED, updatedAtEpochMillis = 103)
        )
        assertThrows(IllegalArgumentException::class.java) {
            AgentExecutionStepTransition.validate(
                recorded,
                recorded.copy(mutationBeforeImageJson = """{"status":"DONE"}""", updatedAtEpochMillis = 104)
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            AgentExecutionStepTransition.validate(
                prepared,
                prepared.copy(mutationBeforeImageJson = """{"status":"OPEN"}""")
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            AgentExecutionStepTransition.validate(
                executing,
                executing.copy(updatedAtEpochMillis = 102)
            )
        }
    }

    @Test
    fun resourceIdentityCannotChangeAfterCheckpointCreation() {
        val original = prepared.copy(resourceIdentitySha256 = "a".repeat(64))
        val changed = original.copy(resourceIdentitySha256 = "b".repeat(64))
        assertThrows(IllegalArgumentException::class.java) {
            AgentExecutionStepTransition.validate(original, changed)
        }
    }
}
