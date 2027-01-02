package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.agent.AgentExecutionJournal
import com.irminsul.codex.domain.agent.AgentRunLease
import com.irminsul.codex.domain.agent.AgentRunOwnershipRepository
import com.irminsul.codex.domain.agent.ExpiredAgentRunOwnership
import com.irminsul.codex.domain.agent.AgentEffectReconciliationRepository
import com.irminsul.codex.domain.agent.AgentEffectReconciliationReceipt
import com.irminsul.codex.domain.agent.AgentEffectReconciliationOutcome
import com.irminsul.codex.domain.agent.AgentExternalEffectIdentity
import com.irminsul.codex.domain.agent.AgentExternalEffectReconciliationResult
import com.irminsul.codex.domain.agent.AgentExecutionRetrySafety
import com.irminsul.codex.domain.agent.AgentExecutionStep
import com.irminsul.codex.domain.agent.AgentExecutionStepTransition
import com.irminsul.codex.domain.agent.AgentExecutionStepStatus
import com.irminsul.codex.domain.agent.AgentRun
import com.irminsul.codex.domain.agent.AgentRunStatus
import com.irminsul.codex.domain.model.StructuredData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import java.time.Clock
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Test

class AssistantRecoveredExecutionCoordinatorTest {
    @Test
    fun resumeRequiresFreshApprovalAndReusesOriginalExecutionIdentity() = runTest {
        val journal = FakeJournal()
        val step = recoveryStep()
        journal.steps[step.id] = step
        journal.run = failedRun()
        var executions = 0
        val keys = mutableListOf<String>()
        var authorizations = 0
        val coordinator = AssistantRecoveredExecutionCoordinator(
            journal,
            dispatcher(durableHandler { identity ->
                executions++
                keys += identity.idempotencyKey
                AssistantToolExecutionOutcome.Success("recovered")
            }),
            AssistantExecutionAuthorizer {
                authorizations++
                AssistantExecutionAuthorization.Allowed
            }
        )

        val result = coordinator.resume(step.id, AssistantToolExecutionPolicy(true)) { call, preview ->
            assertEquals(AssistantToolDispatchStatus.CONFIRMATION_REQUIRED, preview.status)
            AssistantToolConfirmation.Approved(call.callId, call.arguments)
        }

        assertEquals(AssistantRecoveryResumeStatus.RESUMED, result.status)
        assertEquals(1, executions)
        assertEquals(listOf(step.idempotencyKey), keys)
        assertEquals(5, authorizations)
        assertEquals(AgentExecutionStepStatus.SUCCEEDED, journal.steps.getValue(step.id).status)

        val duplicate = coordinator.resume(step.id, AssistantToolExecutionPolicy(true)) { call, _ ->
            AssistantToolConfirmation.Approved(call.callId, call.arguments)
        }
        assertEquals(AssistantRecoveryResumeStatus.BLOCKED, duplicate.status)
        assertEquals(1, executions)
    }

    @Test
    fun concurrentResumeAfterCoordinatorRestartCannotClaimTheSameCheckpoint() = runTest {
        val journal = FakeJournal()
        val step = recoveryStep()
        journal.steps[step.id] = step
        journal.run = failedRun()
        var executions = 0
        val handler = durableHandler {
            executions++
            AssistantToolExecutionOutcome.Success("recovered")
        }
        val firstCoordinator = AssistantRecoveredExecutionCoordinator(
            journal,
            dispatcher(handler),
            AssistantExecutionAuthorizer { AssistantExecutionAuthorization.Allowed }
        )
        val secondCoordinator = AssistantRecoveredExecutionCoordinator(
            journal,
            dispatcher(handler),
            AssistantExecutionAuthorizer { AssistantExecutionAuthorization.Allowed }
        )
        val approvalRequested = CompletableDeferred<Unit>()
        val approvalDecision = CompletableDeferred<AssistantToolConfirmation>()

        val first = async {
            firstCoordinator.resume(step.id, AssistantToolExecutionPolicy(true)) { _, _ ->
                approvalRequested.complete(Unit)
                approvalDecision.await()
            }
        }
        approvalRequested.await()
        assertEquals(
            AgentExecutionStepStatus.AWAITING_APPROVAL,
            journal.steps.getValue(step.id).status
        )

        // A fresh coordinator instance models process recreation while the first request
        // is suspended in the user's approval UI. The durable CAS claim must still win.
        val duplicate = secondCoordinator.resume(step.id, AssistantToolExecutionPolicy(true)) { call, _ ->
            AssistantToolConfirmation.Approved(call.callId, call.arguments)
        }
        assertEquals(AssistantRecoveryResumeStatus.BLOCKED, duplicate.status)
        assertEquals(0, executions)

        approvalDecision.complete(
            AssistantToolConfirmation.Approved(step.toolCallId, StructuredData.ObjectValue(
                mapOf("title" to StructuredData.StringValue("Recovered task"))
            ))
        )
        assertEquals(AssistantRecoveryResumeStatus.RESUMED, first.await().status)
        assertEquals(1, executions)
        assertEquals(AgentExecutionStepStatus.SUCCEEDED, journal.steps.getValue(step.id).status)
    }

    @Test
    fun deniedFreshApprovalCancelsWithoutExecuting() = runTest {
        val journal = FakeJournal()
        val step = recoveryStep()
        journal.steps[step.id] = step
        journal.run = failedRun()
        var executions = 0
        val coordinator = AssistantRecoveredExecutionCoordinator(
            journal,
            dispatcher(durableHandler {
                executions++
                AssistantToolExecutionOutcome.Success("unexpected")
            }),
            AssistantExecutionAuthorizer { AssistantExecutionAuthorization.Allowed }
        )

        val result = coordinator.resume(step.id, AssistantToolExecutionPolicy(true)) { call, _ ->
            AssistantToolConfirmation.Denied(call.callId, call.arguments)
        }

        assertEquals(AssistantRecoveryResumeStatus.DENIED, result.status)
        assertEquals(0, executions)
        assertEquals(AgentExecutionStepStatus.CANCELLED, journal.steps.getValue(step.id).status)
    }

    @Test
    fun approvalForDifferentCallArgumentsCannotAuthorizeRecoveredAction() = runTest {
        val journal = FakeJournal()
        val step = recoveryStep()
        journal.steps[step.id] = step
        journal.run = failedRun()
        var executions = 0
        val coordinator = AssistantRecoveredExecutionCoordinator(
            journal,
            dispatcher(durableHandler {
                executions++
                AssistantToolExecutionOutcome.Success("unexpected")
            }),
            AssistantExecutionAuthorizer { AssistantExecutionAuthorization.Allowed }
        )

        val result = coordinator.resume(step.id, AssistantToolExecutionPolicy(true)) { call, _ ->
            AssistantToolConfirmation.Approved(
                callId = "different-provider-call",
                arguments = call.arguments
            )
        }

        assertEquals(AssistantRecoveryResumeStatus.DENIED, result.status)
        assertEquals(0, executions)
        assertEquals(AgentExecutionStepStatus.CANCELLED, journal.steps.getValue(step.id).status)
    }

    @Test
    fun capabilityRevokedWhileFreshApprovalIsPendingCancelsRecovery() = runTest {
        val journal = FakeJournal()
        val step = recoveryStep()
        journal.steps[step.id] = step
        journal.run = failedRun()
        var capabilityChecks = 0
        var executions = 0
        val coordinator = AssistantRecoveredExecutionCoordinator(
            journal,
            dispatcher(durableHandler {
                executions++
                AssistantToolExecutionOutcome.Success("unexpected")
            }),
            AssistantExecutionAuthorizer { AssistantExecutionAuthorization.Allowed },
            recoveryCapabilityVerifier = {
                capabilityChecks++
                capabilityChecks < 2
            }
        )

        val result = coordinator.resume(step.id, AssistantToolExecutionPolicy(true)) { call, _ ->
            AssistantToolConfirmation.Approved(call.callId, call.arguments)
        }

        assertEquals(AssistantRecoveryResumeStatus.BLOCKED, result.status)
        assertEquals(2, capabilityChecks)
        assertEquals(0, executions)
        assertEquals(AgentExecutionStepStatus.CANCELLED, journal.steps.getValue(step.id).status)
    }

    @Test
    fun capabilityRevokedAtFinalPreDispatchBoundaryCancelsApprovedCheckpoint() = runTest {
        val journal = FakeJournal()
        val step = recoveryStep()
        journal.steps[step.id] = step
        journal.run = failedRun()
        var capabilityChecks = 0
        var executions = 0
        val coordinator = AssistantRecoveredExecutionCoordinator(
            journal,
            dispatcher(durableHandler {
                executions++
                AssistantToolExecutionOutcome.Success("unexpected")
            }),
            AssistantExecutionAuthorizer { AssistantExecutionAuthorization.Allowed },
            recoveryCapabilityVerifier = {
                capabilityChecks++
                capabilityChecks < 4
            }
        )

        val result = coordinator.resume(step.id, AssistantToolExecutionPolicy(true)) { call, _ ->
            AssistantToolConfirmation.Approved(call.callId, call.arguments)
        }

        assertEquals(AssistantRecoveryResumeStatus.BLOCKED, result.status)
        assertEquals(4, capabilityChecks)
        assertEquals(0, executions)
        assertEquals(AgentExecutionStepStatus.CANCELLED, journal.steps.getValue(step.id).status)
    }

    @Test
    fun cancellationDuringFinalAuthorizationLeavesCheckpointForFencedRecovery() = runTest {
        val journal = FakeJournal()
        val step = recoveryStep()
        journal.steps[step.id] = step
        journal.run = failedRun()
        var authorizationChecks = 0
        val cancelAtFinalAuthorization = true
        var executions = 0
        val coordinator = AssistantRecoveredExecutionCoordinator(
            journal,
            dispatcher(durableHandler {
                executions++
                AssistantToolExecutionOutcome.Success("recovered after retry")
            }),
            AssistantExecutionAuthorizer {
                authorizationChecks++
                if (cancelAtFinalAuthorization && authorizationChecks == 4) {
                    throw CancellationException("Simulated interruption during final authorization.")
                }
                AssistantExecutionAuthorization.Allowed
            }
        )

        val interrupted = try {
            coordinator.resume(step.id, AssistantToolExecutionPolicy(true)) { call, _ ->
                AssistantToolConfirmation.Approved(call.callId, call.arguments)
            }
            null
        } catch (cancelled: CancellationException) {
            cancelled
        }

        assertTrue("Cancellation must propagate to the caller.", interrupted != null)
        assertEquals(0, executions)
        assertEquals(
            AgentExecutionStepStatus.EXECUTING,
            journal.steps.getValue(step.id).status
        )
        assertTrue(
            "Cancellation must release the recovery lease for startup takeover.",
            !journal.hasActiveLease()
        )
    }

    @Test
    fun resumeUsesRenewedLeaseForBeforeImageAndTerminalCheckpoint() = runTest {
        val clock = MutableClock(1_000L)
        val journal = FakeJournal().apply {
            run = failedRun()
            steps[recoveryStep().id] = recoveryStep()
        }
        val step = journal.steps.getValue("recovered-step")
        val handler = object : AssistantDurableAsyncToolHandler {
            override val retrySafety = AgentExecutionRetrySafety.LOCAL_IDEMPOTENT
            override val effectAdapterId = step.effectAdapterId
            override val effectAdapterVersion = step.effectAdapterVersion
            override fun effectResourceIdentity(arguments: StructuredData.ObjectValue) = "test-resource"
            override fun validateCurrentState(arguments: StructuredData.ObjectValue) =
                AssistantToolStateValidation.Valid
            override fun confirmationSummary(arguments: StructuredData.ObjectValue) = "Create the task."
            override fun execute(arguments: StructuredData.ObjectValue) =
                AssistantToolExecutionOutcome.DurableExecutionUnsupported
            override suspend fun executeAsync(arguments: StructuredData.ObjectValue) =
                AssistantToolExecutionOutcome.DurableExecutionUnsupported
            override suspend fun executeAsync(
                arguments: StructuredData.ObjectValue,
                identity: AssistantToolExecutionIdentity
            ): AssistantToolExecutionOutcome {
                clock.nowEpochMillis = 21_000L
                delay(21_000L)
                identity.recordMutationBeforeImage("""{"before":"original"}""")
                return AssistantToolExecutionOutcome.Success("Created after lease renewal.")
            }
        }
        val coordinator = AssistantRecoveredExecutionCoordinator(
            journal, dispatcher(handler), AssistantExecutionAuthorizer { AssistantExecutionAuthorization.Allowed }, clock
        ) { true }

        val result = coordinator.resume(step.id, AssistantToolExecutionPolicy(true)) { call, _ ->
            AssistantToolConfirmation.Approved(call.callId, call.arguments)
        }

        assertEquals(AssistantRecoveryResumeStatus.RESUMED, result.status)
        assertEquals(AgentExecutionStepStatus.SUCCEEDED, journal.steps.getValue(step.id).status)
        assertEquals("""{"before":"original"}""", journal.steps.getValue(step.id).mutationBeforeImageJson)
    }

    @Test
    fun reconciliationUsesRenewedLeaseForReceiptAndTerminalCheckpoint() = runTest {
        val clock = MutableClock(1_000L)
        val step = recoveryStep().copy(
            toolName = "test.external",
            argumentsJson = """{"resource":"external-1"}""",
            status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            failureReason = "The provider response was lost.",
            retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            effectAdapterId = "test.external.adapter",
            effectAdapterVersion = "test-adapter-v1"
        )
        val journal = FakeJournal().apply {
            run = failedRun()
            steps[step.id] = step
        }
        val coordinator = AssistantRecoveredExecutionCoordinator(
            journal,
            externalReconciliationDispatcher {
                clock.nowEpochMillis = 21_000L
                delay(21_000L)
                AgentExternalEffectReconciliationResult.ConfirmedSuccess(
                    """{"provider_receipt":"confirmed-after-heartbeat"}""", 21_001L
                )
            },
            AssistantExecutionAuthorizer { AssistantExecutionAuthorization.Allowed },
            clock
        ) { true }

        val result = coordinator.reconcileUnknownEffect(step.id)

        assertEquals(AssistantRecoveryResumeStatus.RECONCILED_SUCCESS, result.status)
        assertEquals(AgentExecutionStepStatus.OUTCOME_CONFIRMED_SUCCESS, journal.steps.getValue(step.id).status)
        assertEquals(
            AgentEffectReconciliationOutcome.CONFIRMED_SUCCESS,
            journal.getReconciliationReceipt(step.idempotencyKey)?.outcome
        )
    }

    @Test
    fun cancelledRunCanReconcileAnUnknownExternalEffect() = runTest {
        val step = recoveryStep().copy(
            toolName = "test.external",
            argumentsJson = """{"resource":"cancelled-external"}""",
            status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            failureReason = "The provider response was lost during cancellation.",
            retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            effectAdapterId = "test.external.adapter",
            effectAdapterVersion = "test-adapter-v1"
        )
        val journal = FakeJournal().apply {
            run = failedRun().copy(status = AgentRunStatus.CANCELLED)
            steps[step.id] = step
        }
        val coordinator = AssistantRecoveredExecutionCoordinator(
            journal,
            externalReconciliationDispatcher {
                AgentExternalEffectReconciliationResult.ConfirmedSuccess(
                    """{"provider_receipt":"confirmed-after-cancel"}""", 1_000L
                )
            },
            AssistantExecutionAuthorizer { AssistantExecutionAuthorization.Allowed },
            MutableClock(1_000L)
        ) { true }

        val result = coordinator.reconcileUnknownEffect(step.id)

        assertEquals(AssistantRecoveryResumeStatus.RECONCILED_SUCCESS, result.status)
        assertEquals(
            AgentExecutionStepStatus.OUTCOME_CONFIRMED_SUCCESS,
            journal.steps.getValue(step.id).status
        )
        assertEquals(
            AgentEffectReconciliationOutcome.CONFIRMED_SUCCESS,
            journal.getReconciliationReceipt(step.idempotencyKey)?.outcome
        )
    }

    @Test
    fun capabilityRevokedDuringFinalAuthorizationCheckPreventsDispatch() = runTest {
        val journal = FakeJournal()
        val step = recoveryStep()
        journal.steps[step.id] = step
        journal.run = failedRun()
        var capabilityAvailable = true
        var capabilityChecks = 0
        var authorizationChecks = 0
        var executions = 0
        val coordinator = AssistantRecoveredExecutionCoordinator(
            journal,
            dispatcher(durableHandler {
                executions++
                AssistantToolExecutionOutcome.Success("must not execute")
            }),
            AssistantExecutionAuthorizer {
                authorizationChecks++
                if (authorizationChecks == 4) capabilityAvailable = false
                AssistantExecutionAuthorization.Allowed
            },
            recoveryCapabilityVerifier = {
                capabilityChecks++
                capabilityAvailable
            }
        )

        val result = coordinator.resume(step.id, AssistantToolExecutionPolicy(true)) { call, _ ->
            AssistantToolConfirmation.Approved(call.callId, call.arguments)
        }

        assertEquals(AssistantRecoveryResumeStatus.BLOCKED, result.status)
        assertEquals(4, authorizationChecks)
        assertEquals(5, capabilityChecks)
        assertEquals(0, executions)
        assertEquals(AgentExecutionStepStatus.FAILED, journal.steps.getValue(step.id).status)
        assertTrue(journal.steps.getValue(step.id).failureReason.orEmpty().contains("no effect was invoked"))
    }

    @Test
    fun capabilityRevokedDuringFinalHandlerStateValidationPreventsEffect() = runTest {
        val journal = FakeJournal()
        val step = recoveryStep()
        journal.steps[step.id] = step
        journal.run = failedRun()
        var capabilityAvailable = true
        var capabilityChecks = 0
        var stateValidations = 0
        var executions = 0
        val coordinator = AssistantRecoveredExecutionCoordinator(
            journal,
            dispatcher(durableHandler(
                validate = {
                    stateValidations++
                    if (stateValidations == 2) capabilityAvailable = false
                    AssistantToolStateValidation.Valid
                }
            ) {
                executions++
                AssistantToolExecutionOutcome.Success("must not execute")
            }),
            AssistantExecutionAuthorizer { AssistantExecutionAuthorization.Allowed },
            recoveryCapabilityVerifier = {
                capabilityChecks++
                capabilityAvailable
            }
        )

        val result = coordinator.resume(step.id, AssistantToolExecutionPolicy(true)) { call, _ ->
            AssistantToolConfirmation.Approved(call.callId, call.arguments)
        }

        assertEquals(AssistantRecoveryResumeStatus.FAILED, result.status)
        assertEquals(6, capabilityChecks)
        assertEquals(3, stateValidations)
        assertEquals(0, executions)
        assertEquals(AgentExecutionStepStatus.FAILED, journal.steps.getValue(step.id).status)
    }

    @Test
    fun authorizationRevokedDuringFinalHandlerStateValidationPreventsEffect() = runTest {
        val journal = FakeJournal()
        val step = recoveryStep()
        journal.steps[step.id] = step
        journal.run = failedRun()
        var stateValidations = 0
        var authorizationChecks = 0
        var authorizationAvailable = true
        var executions = 0
        val coordinator = AssistantRecoveredExecutionCoordinator(
            journal,
            dispatcher(durableHandler(
                validate = {
                    stateValidations++
                    if (stateValidations == 2) authorizationAvailable = false
                    AssistantToolStateValidation.Valid
                }
            ) {
                executions++
                AssistantToolExecutionOutcome.Success("must not execute")
            }),
            AssistantExecutionAuthorizer {
                authorizationChecks++
                if (authorizationAvailable) AssistantExecutionAuthorization.Allowed
                else AssistantExecutionAuthorization.Blocked(AssistantExecutionBlockReason.CONSENT_REQUIRED)
            }
        )

        val result = coordinator.resume(step.id, AssistantToolExecutionPolicy(true)) { call, _ ->
            AssistantToolConfirmation.Approved(call.callId, call.arguments)
        }

        assertEquals(AssistantRecoveryResumeStatus.FAILED, result.status)
        assertEquals(AssistantToolDispatchStatus.PERMISSION_DENIED, result.dispatchResult?.status)
        assertEquals(3, stateValidations)
        assertEquals(5, authorizationChecks)
        assertEquals(0, executions)
        assertEquals(AgentExecutionStepStatus.FAILED, journal.steps.getValue(step.id).status)
    }

    @Test
    fun changedAuthorizationAfterApprovalPreventsDispatch() = runTest {
        val journal = FakeJournal()
        val step = recoveryStep()
        journal.steps[step.id] = step
        journal.run = failedRun()
        var executions = 0
        var authorizationCount = 0
        val coordinator = AssistantRecoveredExecutionCoordinator(
            journal,
            dispatcher(durableHandler {
                executions++
                AssistantToolExecutionOutcome.Success("unexpected")
            }),
            AssistantExecutionAuthorizer {
                authorizationCount++
                if (authorizationCount == 2) {
                    AssistantExecutionAuthorization.Blocked(AssistantExecutionBlockReason.CONSENT_REQUIRED)
                } else AssistantExecutionAuthorization.Allowed
            }
        )

        val result = coordinator.resume(step.id, AssistantToolExecutionPolicy(true)) { call, _ ->
            AssistantToolConfirmation.Approved(call.callId, call.arguments)
        }

        assertEquals(AssistantRecoveryResumeStatus.BLOCKED, result.status)
        assertEquals(0, executions)
        assertEquals(AgentExecutionStepStatus.CANCELLED, journal.steps.getValue(step.id).status)
    }

    @Test
    fun changedTargetStateAfterApprovalPreventsReplay() = runTest {
        val journal = FakeJournal()
        val step = recoveryStep()
        journal.steps[step.id] = step
        journal.run = failedRun()
        var validations = 0
        var executions = 0
        val coordinator = AssistantRecoveredExecutionCoordinator(
            journal,
            dispatcher(durableHandler(
                onExecute = {
                    executions++
                    AssistantToolExecutionOutcome.Success("unexpected")
                },
                validate = {
                    validations++
                    if (validations == 1) AssistantToolStateValidation.Valid
                    else AssistantToolStateValidation.Stale("The target revision changed.")
                }
            )),
            AssistantExecutionAuthorizer { AssistantExecutionAuthorization.Allowed }
        )

        val result = coordinator.resume(step.id, AssistantToolExecutionPolicy(true)) { call, _ ->
            AssistantToolConfirmation.Approved(call.callId, call.arguments)
        }

        assertEquals(AssistantRecoveryResumeStatus.FAILED, result.status)
        assertEquals(0, executions)
        assertEquals(AgentExecutionStepStatus.FAILED, journal.steps.getValue(step.id).status)
        assertTrue(result.dispatchResult?.status == AssistantToolDispatchStatus.STALE_CURRENT_STATE)
    }

    @Test
    fun authorizationRevokedAtFinalDispatchBoundaryPreventsEffect() = runTest {
        val journal = FakeJournal()
        val step = recoveryStep()
        journal.steps[step.id] = step
        journal.run = failedRun()
        var executions = 0
        var authorizations = 0
        val coordinator = AssistantRecoveredExecutionCoordinator(
            journal,
            dispatcher(durableHandler {
                executions++
                AssistantToolExecutionOutcome.Success("unexpected")
            }),
            AssistantExecutionAuthorizer {
                authorizations++
                if (authorizations == 4) {
                    AssistantExecutionAuthorization.Blocked(AssistantExecutionBlockReason.CONSENT_REQUIRED)
                } else AssistantExecutionAuthorization.Allowed
            }
        )

        val result = coordinator.resume(step.id, AssistantToolExecutionPolicy(true)) { call, _ ->
            AssistantToolConfirmation.Approved(call.callId, call.arguments)
        }

        assertEquals(AssistantRecoveryResumeStatus.BLOCKED, result.status)
        assertEquals(4, authorizations)
        assertEquals(0, executions)
        assertEquals(AgentExecutionStepStatus.FAILED, journal.steps.getValue(step.id).status)
    }

    @Test
    fun changedLocalAdapterVersionBlocksRecoveryBeforeFreshApproval() = runTest {
        val journal = FakeJournal()
        val step = recoveryStep()
        journal.steps[step.id] = step
        journal.run = failedRun()
        var confirmationRequests = 0
        var executions = 0
        val changedHandler = object : AssistantDurableAsyncToolHandler {
            override val retrySafety = AgentExecutionRetrySafety.LOCAL_IDEMPOTENT
            override val effectAdapterId = "irminsul.project.task.create"
            override val effectAdapterVersion = "3"
            override fun effectResourceIdentity(arguments: StructuredData.ObjectValue) = "test-resource"
            override fun validateCurrentState(arguments: StructuredData.ObjectValue) = AssistantToolStateValidation.Valid
            override fun confirmationSummary(arguments: StructuredData.ObjectValue) = "Create task."
            override fun execute(arguments: StructuredData.ObjectValue) = AssistantToolExecutionOutcome.DurableExecutionUnsupported
            override suspend fun executeAsync(arguments: StructuredData.ObjectValue) = AssistantToolExecutionOutcome.DurableExecutionUnsupported
            override suspend fun executeAsync(
                arguments: StructuredData.ObjectValue,
                identity: AssistantToolExecutionIdentity
            ): AssistantToolExecutionOutcome {
                executions++
                return AssistantToolExecutionOutcome.Success("unexpected")
            }
        }
        val dispatcher = AssistantToolDispatcher(AssistantToolRegistry(listOf(
            AssistantToolRegistration(
                AssistantToolDefinition(
                    "project.task.create",
                    "Create a task.",
                    listOf(AssistantToolParameter("title", AssistantToolValueType.STRING)),
                    AssistantToolRisk.REVERSIBLE
                ),
                changedHandler
            )
        )))
        val coordinator = AssistantRecoveredExecutionCoordinator(
            journal,
            dispatcher,
            AssistantExecutionAuthorizer { AssistantExecutionAuthorization.Allowed }
        )

        val result = coordinator.resume(step.id, AssistantToolExecutionPolicy(true)) { call, _ ->
            confirmationRequests++
            AssistantToolConfirmation.Approved(call.callId, call.arguments)
        }

        assertEquals(AssistantRecoveryResumeStatus.BLOCKED, result.status)
        assertEquals(0, confirmationRequests)
        assertEquals(0, executions)
        assertEquals(AgentExecutionStepStatus.RECOVERY_PENDING, journal.steps.getValue(step.id).status)
    }

    @Test
    fun uncertainExternalEffectIsNeverResumed() = runTest {
        val journal = FakeJournal()
        val step = recoveryStep().copy(
            status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            failureReason = "External result is uncertain.",
            retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            effectAdapterId = "test.external.adapter",
            effectAdapterVersion = "test-adapter-v1"
        )
        journal.steps[step.id] = step
        journal.run = failedRun()
        var executions = 0
        val coordinator = AssistantRecoveredExecutionCoordinator(
            journal,
            dispatcher(durableHandler {
                executions++
                AssistantToolExecutionOutcome.Success("unexpected")
            }),
            AssistantExecutionAuthorizer { AssistantExecutionAuthorization.Allowed }
        )

        val result = coordinator.resume(step.id, AssistantToolExecutionPolicy(true)) { call, _ ->
            AssistantToolConfirmation.Approved(call.callId, call.arguments)
        }

        assertEquals(AssistantRecoveryResumeStatus.BLOCKED, result.status)
        assertEquals(0, executions)
        assertEquals(AgentExecutionStepStatus.OUTCOME_UNKNOWN, journal.steps.getValue(step.id).status)
    }



    @Test
    fun providerIdentityIsRevalidatedImmediatelyBeforeAdapterObservation() = runTest {
        val step = recoveryStep().copy(
            toolName = "test.external",
            status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            failureReason = "External result is uncertain.",
            retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            effectAdapterId = "test.external.adapter",
            effectAdapterVersion = "test-adapter-v1"
        )
        val journal = FakeJournal().apply {
            run = failedRun()
            steps[step.id] = step
        }
        var verifierCalls = 0
        var reconciliationCalls = 0
        val dispatcher = externalReconciliationDispatcher {
            reconciliationCalls++
            AgentExternalEffectReconciliationResult.ConfirmedSuccess("{}", 500)
        }
        val coordinator = AssistantRecoveredExecutionCoordinator(
            journal,
            dispatcher,
            AssistantExecutionAuthorizer { AssistantExecutionAuthorization.Allowed },
            Clock.fixed(Instant.ofEpochMilli(500), ZoneOffset.UTC)
        ) {
            verifierCalls++
            verifierCalls == 1
        }

        val result = coordinator.reconcileUnknownEffect(step.id)

        assertEquals(AssistantRecoveryResumeStatus.BLOCKED, result.status)
        assertEquals(2, verifierCalls)
        assertEquals(0, reconciliationCalls)
        assertEquals(null, journal.getReconciliationReceipt(step.idempotencyKey))
        assertEquals(AgentExecutionStepStatus.OUTCOME_UNKNOWN, journal.steps.getValue(step.id).status)
    }

    @Test
    fun providerIdentityChangeDuringObservationPreventsReceiptAcceptance() = runTest {
        val step = recoveryStep().copy(
            toolName = "test.external",
            status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            failureReason = "External result is uncertain.",
            retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            effectAdapterId = "test.external.adapter",
            effectAdapterVersion = "test-adapter-v1"
        )
        val journal = FakeJournal().apply {
            run = failedRun()
            steps[step.id] = step
        }
        var verifierCalls = 0
        var reconciliationCalls = 0
        val dispatcher = externalReconciliationDispatcher {
            reconciliationCalls++
            AgentExternalEffectReconciliationResult.ConfirmedSuccess("{}", 500)
        }
        val coordinator = AssistantRecoveredExecutionCoordinator(
            journal,
            dispatcher,
            AssistantExecutionAuthorizer { AssistantExecutionAuthorization.Allowed },
            Clock.fixed(Instant.ofEpochMilli(500), ZoneOffset.UTC)
        ) {
            verifierCalls++
            verifierCalls < 3
        }

        val result = coordinator.reconcileUnknownEffect(step.id)

        assertEquals(AssistantRecoveryResumeStatus.BLOCKED, result.status)
        assertEquals(3, verifierCalls)
        assertEquals(1, reconciliationCalls)
        assertEquals(null, journal.getReconciliationReceipt(step.idempotencyKey))
        assertEquals(AgentExecutionStepStatus.OUTCOME_UNKNOWN, journal.steps.getValue(step.id).status)
    }

    @Test
    fun providerIdentityLookupFailureFailsClosedWithoutThrowingOrObserving() = runTest {
        val step = recoveryStep().copy(
            toolName = "test.external",
            status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            failureReason = "External result is uncertain.",
            retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            effectAdapterId = "test.external.adapter",
            effectAdapterVersion = "test-adapter-v1"
        )
        val journal = FakeJournal().apply {
            run = failedRun()
            steps[step.id] = step
        }
        var reconciliationCalls = 0
        val dispatcher = externalReconciliationDispatcher {
            reconciliationCalls++
            AgentExternalEffectReconciliationResult.ConfirmedSuccess("{}", 500)
        }
        val coordinator = AssistantRecoveredExecutionCoordinator(
            journal,
            dispatcher,
            AssistantExecutionAuthorizer { AssistantExecutionAuthorization.Allowed },
            Clock.fixed(Instant.ofEpochMilli(500), ZoneOffset.UTC)
        ) {
            throw IllegalStateException("Credential store is unavailable.")
        }

        val result = coordinator.reconcileUnknownEffect(step.id)

        assertEquals(AssistantRecoveryResumeStatus.BLOCKED, result.status)
        assertEquals(0, reconciliationCalls)
        assertEquals(null, journal.getReconciliationReceipt(step.idempotencyKey))
        assertEquals(AgentExecutionStepStatus.OUTCOME_UNKNOWN, journal.steps.getValue(step.id).status)
    }

    @Test
    fun changedAdapterVersionCannotReconcileAnOlderExternalCall() = runTest {
        val step = recoveryStep().copy(
            toolName = "test.external",
            status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            failureReason = "Original adapter outcome is uncertain.",
            retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            effectAdapterId = "test.external.adapter",
            effectAdapterVersion = "test-adapter-v1"
        )
        val journal = FakeJournal().apply {
            run = failedRun()
            steps[step.id] = step
        }
        var reconciliationCalls = 0
        val handler = object : AssistantDurableAsyncToolHandler, AssistantExternalEffectReconciler {
            override val retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED
            override val effectAdapterId = "test.external.adapter"
            override val effectAdapterVersion = "test-adapter-v2"
            override fun effectResourceIdentity(arguments: StructuredData.ObjectValue) = "test-resource"
            override val reconciliationAdapterId = "test.external.adapter"
            override fun validateCurrentState(arguments: StructuredData.ObjectValue) = AssistantToolStateValidation.Valid
            override fun execute(arguments: StructuredData.ObjectValue) = AssistantToolExecutionOutcome.OutcomeUnknown("unknown")
            override suspend fun executeAsync(arguments: StructuredData.ObjectValue) = AssistantToolExecutionOutcome.OutcomeUnknown("unknown")
            override suspend fun executeAsync(arguments: StructuredData.ObjectValue, identity: AssistantToolExecutionIdentity) =
                AssistantToolExecutionOutcome.OutcomeUnknown("unknown")
            override suspend fun reconcileExternalEffect(identity: AgentExternalEffectIdentity): AgentExternalEffectReconciliationResult {
                reconciliationCalls++
                return AgentExternalEffectReconciliationResult.ConfirmedSuccess("{}", 500)
            }
        }
        val dispatcher = AssistantToolDispatcher(AssistantToolRegistry(listOf(
            AssistantToolRegistration(
                AssistantToolDefinition("test.external", "External action.", emptyList(), AssistantToolRisk.CONSEQUENTIAL),
                handler
            )
        )))
        val result = AssistantRecoveredExecutionCoordinator(
            journal, dispatcher, AssistantExecutionAuthorizer { AssistantExecutionAuthorization.Allowed },
            Clock.fixed(Instant.ofEpochMilli(500), ZoneOffset.UTC)
        ) { true }.reconcileUnknownEffect(step.id)

        assertEquals(AssistantRecoveryResumeStatus.UNSUPPORTED, result.status)
        assertEquals(0, reconciliationCalls)
        assertEquals(null, journal.getReconciliationReceipt(step.idempotencyKey))
        assertEquals(AgentExecutionStepStatus.OUTCOME_UNKNOWN, journal.steps.getValue(step.id).status)
    }

    @Test
    fun persistedReceiptFromDifferentProviderConfigurationIsRejected() = runTest {
        val step = recoveryStep().copy(
            toolName = "test.external",
            status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            failureReason = "The provider response was lost.",
            retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            effectAdapterId = "test.external.adapter",
            effectAdapterVersion = "test-adapter-v1"
        )
        val staleReceipt = AgentEffectReconciliationReceipt(
            runId = step.runId,
            stepId = step.id,
            callId = step.toolCallId,
            idempotencyKey = step.idempotencyKey,
            adapterId = "test.external.adapter",
            outcome = AgentEffectReconciliationOutcome.CONFIRMED_SUCCESS,
            observedAtEpochMillis = 400,
            receiptPayloadJson = """{"provider_receipt":"old-credential"}""",
            requestFingerprintSha256 = sha256(step.argumentsJson),
            adapterVersion = "test-adapter-v1",
            resourceIdentitySha256 = step.resourceIdentitySha256,
            providerConfigurationFingerprintSha256 = "d".repeat(64),
            credentialGenerationReference = step.credentialGenerationReference
        )
        val journal = FakeJournal().apply {
            run = failedRun()
            steps[step.id] = step
            seedReceipt(staleReceipt)
        }
        var observations = 0
        val coordinator = AssistantRecoveredExecutionCoordinator(
            journal,
            externalReconciliationDispatcher {
                observations++
                AgentExternalEffectReconciliationResult.ConfirmedSuccess("{}", 500)
            },
            AssistantExecutionAuthorizer { AssistantExecutionAuthorization.Allowed },
            Clock.fixed(Instant.ofEpochMilli(500), ZoneOffset.UTC)
        ) { true }

        val result = coordinator.reconcileUnknownEffect(step.id)

        assertEquals(AssistantRecoveryResumeStatus.BLOCKED, result.status)
        assertEquals(0, observations)
        assertEquals(staleReceipt, journal.getReconciliationReceipt(step.idempotencyKey))
        assertEquals(AgentExecutionStepStatus.OUTCOME_UNKNOWN, journal.steps.getValue(step.id).status)
    }

    @Test
    fun persistedReceiptFromDifferentCredentialGenerationIsRejected() = runTest {
        val step = recoveryStep().copy(
            toolName = "test.external",
            status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            failureReason = "The provider response was lost.",
            retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            effectAdapterId = "test.external.adapter",
            effectAdapterVersion = "test-adapter-v1"
        )
        val staleReceipt = AgentEffectReconciliationReceipt(
            runId = step.runId,
            stepId = step.id,
            callId = step.toolCallId,
            idempotencyKey = step.idempotencyKey,
            adapterId = "test.external.adapter",
            outcome = AgentEffectReconciliationOutcome.CONFIRMED_SUCCESS,
            observedAtEpochMillis = 400,
            receiptPayloadJson = """{"provider_receipt":"old-credential-generation"}""",
            requestFingerprintSha256 = sha256(step.argumentsJson),
            adapterVersion = "test-adapter-v1",
            resourceIdentitySha256 = step.resourceIdentitySha256,
            providerConfigurationFingerprintSha256 = step.providerConfigurationFingerprintSha256,
            credentialGenerationReference = "22222222-2222-4222-8222-222222222222"
        )
        val journal = FakeJournal().apply {
            run = failedRun()
            steps[step.id] = step
            seedReceipt(staleReceipt)
        }
        var observations = 0
        val result = AssistantRecoveredExecutionCoordinator(
            journal,
            externalReconciliationDispatcher {
                observations++
                AgentExternalEffectReconciliationResult.ConfirmedSuccess("{}", 500)
            },
            AssistantExecutionAuthorizer { AssistantExecutionAuthorization.Allowed },
            Clock.fixed(Instant.ofEpochMilli(500), ZoneOffset.UTC)
        ) { true }.reconcileUnknownEffect(step.id)

        assertEquals(AssistantRecoveryResumeStatus.BLOCKED, result.status)
        assertEquals(0, observations)
        assertEquals(staleReceipt, journal.getReconciliationReceipt(step.idempotencyKey))
        assertEquals(AgentExecutionStepStatus.OUTCOME_UNKNOWN, journal.steps.getValue(step.id).status)
    }

    @Test
    fun providerIdentityIsRevalidatedBeforeAcceptingPreviouslyPersistedReceipt() = runTest {
        val step = recoveryStep().copy(
            toolName = "test.external",
            status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            failureReason = "The provider response was lost.",
            retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            effectAdapterId = "test.external.adapter",
            effectAdapterVersion = "test-adapter-v1"
        )
        val receipt = AgentEffectReconciliationReceipt(
            runId = step.runId,
            stepId = step.id,
            callId = step.toolCallId,
            idempotencyKey = step.idempotencyKey,
            adapterId = "test.external.adapter",
            outcome = AgentEffectReconciliationOutcome.CONFIRMED_SUCCESS,
            observedAtEpochMillis = 400,
            receiptPayloadJson = """{"provider_receipt":"current-credential"}""",
            requestFingerprintSha256 = sha256(step.argumentsJson),
            adapterVersion = "test-adapter-v1",
            resourceIdentitySha256 = step.resourceIdentitySha256,
            providerConfigurationFingerprintSha256 = step.providerConfigurationFingerprintSha256,
            credentialGenerationReference = step.credentialGenerationReference
        )
        val journal = FakeJournal().apply {
            run = failedRun()
            steps[step.id] = step
            seedReceipt(receipt)
        }
        var identityChecks = 0
        val coordinator = AssistantRecoveredExecutionCoordinator(
            journal,
            externalReconciliationDispatcher {
                error("A persisted receipt must not trigger a new adapter observation.")
            },
            AssistantExecutionAuthorizer { AssistantExecutionAuthorization.Allowed },
            Clock.fixed(Instant.ofEpochMilli(500), ZoneOffset.UTC)
        ) {
            identityChecks++
            identityChecks == 1
        }

        val result = coordinator.reconcileUnknownEffect(step.id)

        assertEquals(AssistantRecoveryResumeStatus.BLOCKED, result.status)
        assertEquals(2, identityChecks)
        assertEquals(AgentExecutionStepStatus.OUTCOME_UNKNOWN, journal.steps.getValue(step.id).status)
        assertEquals(receipt, journal.getReconciliationReceipt(step.idempotencyKey))
    }

    @Test
    fun authorizationRevokedDuringAdapterObservationPreventsReceiptAcceptance() = runTest {
        val step = recoveryStep().copy(
            toolName = "test.external",
            status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            failureReason = "The provider response was lost.",
            retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            effectAdapterId = "test.external.adapter",
            effectAdapterVersion = "test-adapter-v1"
        )
        val journal = FakeJournal().apply {
            run = failedRun()
            steps[step.id] = step
        }
        var authorizations = 0
        var observations = 0
        val coordinator = AssistantRecoveredExecutionCoordinator(
            journal,
            externalReconciliationDispatcher {
                observations++
                AgentExternalEffectReconciliationResult.ConfirmedSuccess(
                    """{"provider_receipt":"observed-after-revocation"}""",
                    observedAtEpochMillis = 500
                )
            },
            AssistantExecutionAuthorizer {
                authorizations++
                if (authorizations == 3) {
                    AssistantExecutionAuthorization.Blocked(AssistantExecutionBlockReason.CONSENT_REQUIRED)
                } else {
                    AssistantExecutionAuthorization.Allowed
                }
            },
            Clock.fixed(Instant.ofEpochMilli(500), ZoneOffset.UTC)
        ) { true }

        val result = coordinator.reconcileUnknownEffect(step.id)

        assertEquals(AssistantRecoveryResumeStatus.BLOCKED, result.status)
        assertEquals(3, authorizations)
        assertEquals(1, observations)
        assertEquals(null, journal.getReconciliationReceipt(step.idempotencyKey))
        assertEquals(AgentExecutionStepStatus.OUTCOME_UNKNOWN, journal.steps.getValue(step.id).status)
    }

    @Test
    fun capabilityRevokedDuringAdapterObservationPreventsReceiptPersistence() = runTest {
        val step = recoveryStep().copy(
            toolName = "test.external",
            status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            failureReason = "The provider response was lost.",
            retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            effectAdapterId = "test.external.adapter",
            effectAdapterVersion = "test-adapter-v1"
        )
        val journal = FakeJournal().apply {
            run = failedRun()
            steps[step.id] = step
        }
        var capabilityChecks = 0
        var observations = 0
        val coordinator = AssistantRecoveredExecutionCoordinator(
            journal = journal,
            dispatcher = externalReconciliationDispatcher {
                observations++
                AgentExternalEffectReconciliationResult.ConfirmedSuccess(
                    """{"provider_receipt":"observed-before-capability-revocation"}""",
                    observedAtEpochMillis = 500
                )
            },
            authorizer = AssistantExecutionAuthorizer { AssistantExecutionAuthorization.Allowed },
            clock = Clock.fixed(Instant.ofEpochMilli(500), ZoneOffset.UTC),
            recoveryCapabilityVerifier = {
                capabilityChecks++
                capabilityChecks < 3
            },
            providerIdentityVerifier = { true }
        )

        val result = coordinator.reconcileUnknownEffect(step.id)

        assertEquals(AssistantRecoveryResumeStatus.BLOCKED, result.status)
        assertEquals(3, capabilityChecks)
        assertEquals(1, observations)
        assertEquals(null, journal.getReconciliationReceipt(step.idempotencyKey))
        assertEquals(AgentExecutionStepStatus.OUTCOME_UNKNOWN, journal.steps.getValue(step.id).status)
    }

    @Test
    fun capabilityRevokedAfterReceiptPersistencePreventsCheckpointConfirmation() = runTest {
        val step = recoveryStep().copy(
            toolName = "test.external",
            status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            failureReason = "The provider response was lost.",
            retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            effectAdapterId = "test.external.adapter",
            effectAdapterVersion = "test-adapter-v1"
        )
        val journal = FakeJournal().apply {
            run = failedRun()
            steps[step.id] = step
        }
        var capabilityChecks = 0
        var observations = 0
        val coordinator = AssistantRecoveredExecutionCoordinator(
            journal = journal,
            dispatcher = externalReconciliationDispatcher {
                observations++
                AgentExternalEffectReconciliationResult.ConfirmedSuccess(
                    """{"provider_receipt":"durable-before-capability-revocation"}""",
                    observedAtEpochMillis = 500
                )
            },
            authorizer = AssistantExecutionAuthorizer { AssistantExecutionAuthorization.Allowed },
            clock = Clock.fixed(Instant.ofEpochMilli(500), ZoneOffset.UTC),
            recoveryCapabilityVerifier = {
                capabilityChecks++
                capabilityChecks < 4
            },
            providerIdentityVerifier = { true }
        )

        val result = coordinator.reconcileUnknownEffect(step.id)

        assertEquals(AssistantRecoveryResumeStatus.BLOCKED, result.status)
        assertEquals(4, capabilityChecks)
        assertEquals(1, observations)
        assertEquals(
            AgentEffectReconciliationOutcome.CONFIRMED_SUCCESS,
            journal.getReconciliationReceipt(step.idempotencyKey)?.outcome
        )
        assertEquals(AgentExecutionStepStatus.OUTCOME_UNKNOWN, journal.steps.getValue(step.id).status)
    }

    @Test
    fun authorizationRevokedAfterReceiptPersistencePreventsCheckpointConfirmation() = runTest {
        val step = recoveryStep().copy(
            toolName = "test.external",
            status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            failureReason = "The provider response was lost.",
            retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            effectAdapterId = "test.external.adapter",
            effectAdapterVersion = "test-adapter-v1"
        )
        val journal = FakeJournal().apply {
            run = failedRun()
            steps[step.id] = step
        }
        var authorizations = 0
        var observations = 0
        val coordinator = AssistantRecoveredExecutionCoordinator(
            journal,
            externalReconciliationDispatcher {
                observations++
                AgentExternalEffectReconciliationResult.ConfirmedSuccess(
                    """{"provider_receipt":"durable-but-not-accepted"}""",
                    observedAtEpochMillis = 500
                )
            },
            AssistantExecutionAuthorizer {
                authorizations++
                if (authorizations == 4) {
                    AssistantExecutionAuthorization.Blocked(AssistantExecutionBlockReason.CONSENT_REQUIRED)
                } else {
                    AssistantExecutionAuthorization.Allowed
                }
            },
            Clock.fixed(Instant.ofEpochMilli(500), ZoneOffset.UTC)
        ) { true }

        val result = coordinator.reconcileUnknownEffect(step.id)

        assertEquals(AssistantRecoveryResumeStatus.BLOCKED, result.status)
        assertEquals(4, authorizations)
        assertEquals(1, observations)
        assertEquals(
            AgentEffectReconciliationOutcome.CONFIRMED_SUCCESS,
            journal.getReconciliationReceipt(step.idempotencyKey)?.outcome
        )
        assertEquals(AgentExecutionStepStatus.OUTCOME_UNKNOWN, journal.steps.getValue(step.id).status)

        // The durable observation is reusable once authorization is restored; the adapter
        // must not be called a second time merely because the first acceptance was blocked.
        val retry = coordinator.reconcileUnknownEffect(step.id)
        assertEquals(AssistantRecoveryResumeStatus.RECONCILED_SUCCESS, retry.status)
        assertEquals(6, authorizations)
        assertEquals(1, observations)
        assertEquals(
            AgentExecutionStepStatus.OUTCOME_CONFIRMED_SUCCESS,
            journal.steps.getValue(step.id).status
        )
    }

    @Test
    fun externalOutcomeIsConfirmedOnlyAfterAdapterReceiptIsPersisted() = runTest {
        val step = recoveryStep().copy(
            toolName = "test.external",
            argumentsJson = """{"resource":"external-1"}""",
            status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            failureReason = "The provider response was lost.",
            retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            effectAdapterId = "test.external.adapter",
            effectAdapterVersion = "test-adapter-v1"
        )
        val journal = FakeJournal().apply {
            run = failedRun()
            steps[step.id] = step
        }
        val handler = object : AssistantDurableAsyncToolHandler, AssistantExternalEffectReconciler {
            override val retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED
            override val reconciliationAdapterId = "test.external.adapter"
            override val effectAdapterId = "test.external.adapter"
            override val effectAdapterVersion = "test-adapter-v1"
            override fun effectResourceIdentity(arguments: StructuredData.ObjectValue) = "test-resource"
            override fun validateCurrentState(arguments: StructuredData.ObjectValue) = AssistantToolStateValidation.Valid
            override fun execute(arguments: StructuredData.ObjectValue) = AssistantToolExecutionOutcome.OutcomeUnknown("unknown")
            override suspend fun executeAsync(arguments: StructuredData.ObjectValue) =
                AssistantToolExecutionOutcome.OutcomeUnknown("unknown")
            override suspend fun executeAsync(
                arguments: StructuredData.ObjectValue,
                identity: AssistantToolExecutionIdentity
            ) = AssistantToolExecutionOutcome.OutcomeUnknown("unknown")
            override suspend fun reconcileExternalEffect(identity: AgentExternalEffectIdentity) =
                AgentExternalEffectReconciliationResult.ConfirmedSuccess(
                    """{"provider_receipt":"confirmed-123"}""",
                    observedAtEpochMillis = 500,
                    resourceRevision = "rev-7"
                )
        }
        val dispatcher = AssistantToolDispatcher(AssistantToolRegistry(listOf(
            AssistantToolRegistration(
                AssistantToolDefinition("test.external", "External action.", emptyList(), AssistantToolRisk.CONSEQUENTIAL),
                handler
            )
        )))
        val result = AssistantRecoveredExecutionCoordinator(
            journal, dispatcher, AssistantExecutionAuthorizer { AssistantExecutionAuthorization.Allowed },
            Clock.fixed(Instant.ofEpochMilli(500), ZoneOffset.UTC)
        ) { true }.reconcileUnknownEffect(step.id)

        assertEquals(AssistantRecoveryResumeStatus.RECONCILED_SUCCESS, result.status)
        assertEquals(AgentExecutionStepStatus.OUTCOME_CONFIRMED_SUCCESS, journal.steps.getValue(step.id).status)
        assertEquals(
            AgentEffectReconciliationOutcome.CONFIRMED_SUCCESS,
            journal.getReconciliationReceipt(step.idempotencyKey)!!.outcome
        )
    }


    @Test
    fun conflictObservationIsPersistedWithoutConfirmingOrReplayingTheMutation() = runTest {
        val step = recoveryStep().copy(
            toolName = "test.external",
            argumentsJson = """{"resource":"external-1"}""",
            status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            failureReason = "The provider response was lost.",
            retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            effectAdapterId = "test.external.adapter",
            effectAdapterVersion = "test-adapter-v1"
        )
        val journal = FakeJournal().apply {
            run = failedRun()
            steps[step.id] = step
        }
        var calls = 0
        val handler = object : AssistantDurableAsyncToolHandler, AssistantExternalEffectReconciler {
            override val retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED
            override val reconciliationAdapterId = "test.external.adapter"
            override val effectAdapterId = "test.external.adapter"
            override val effectAdapterVersion = "test-adapter-v1"
            override fun effectResourceIdentity(arguments: StructuredData.ObjectValue) = "test-resource"
            override fun validateCurrentState(arguments: StructuredData.ObjectValue) = AssistantToolStateValidation.Valid
            override fun execute(arguments: StructuredData.ObjectValue) = AssistantToolExecutionOutcome.OutcomeUnknown("unknown")
            override suspend fun executeAsync(arguments: StructuredData.ObjectValue) = AssistantToolExecutionOutcome.OutcomeUnknown("unknown")
            override suspend fun executeAsync(arguments: StructuredData.ObjectValue, identity: AssistantToolExecutionIdentity) =
                AssistantToolExecutionOutcome.OutcomeUnknown("unknown")
            override suspend fun reconcileExternalEffect(identity: AgentExternalEffectIdentity): AgentExternalEffectReconciliationResult {
                calls++
                return AgentExternalEffectReconciliationResult.Conflict(500, "Resource revision changed.", "rev-9")
            }
        }
        val result = AssistantRecoveredExecutionCoordinator(
            journal,
            AssistantToolDispatcher(AssistantToolRegistry(listOf(
                AssistantToolRegistration(
                    AssistantToolDefinition("test.external", "External action.", emptyList(), AssistantToolRisk.CONSEQUENTIAL),
                    handler
                )
            ))),
            AssistantExecutionAuthorizer { AssistantExecutionAuthorization.Allowed },
            Clock.fixed(Instant.ofEpochMilli(500), ZoneOffset.UTC)
        ) { true }.reconcileUnknownEffect(step.id)

        assertEquals(AssistantRecoveryResumeStatus.CONFLICT, result.status)
        assertEquals(1, calls)
        val receipt = journal.getReconciliationReceipt(step.idempotencyKey)!!
        assertEquals(AgentEffectReconciliationOutcome.CONFLICT, receipt.outcome)
        assertEquals("rev-9", receipt.resourceRevision)
        assertEquals(AgentExecutionStepStatus.OUTCOME_UNKNOWN, journal.steps.getValue(step.id).status)
    }

    @Test
    fun stillUnknownObservationDoesNotBecomeStickyAndCanBeRechecked() = runTest {
        val step = recoveryStep().copy(
            toolName = "test.external",
            argumentsJson = """{"resource":"external-1"}""",
            status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            failureReason = "The provider response was lost.",
            retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            effectAdapterId = "test.external.adapter",
            effectAdapterVersion = "test-adapter-v1"
        )
        val journal = FakeJournal().apply {
            run = failedRun()
            steps[step.id] = step
        }
        var calls = 0
        var adapterResult: AgentExternalEffectReconciliationResult =
            AgentExternalEffectReconciliationResult.StillUnknown(500, "Provider has not converged.")
        val handler = object : AssistantDurableAsyncToolHandler, AssistantExternalEffectReconciler {
            override val retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED
            override val reconciliationAdapterId = "test.external.adapter"
            override val effectAdapterId = "test.external.adapter"
            override val effectAdapterVersion = "test-adapter-v1"
            override fun effectResourceIdentity(arguments: StructuredData.ObjectValue) = "test-resource"
            override fun validateCurrentState(arguments: StructuredData.ObjectValue) = AssistantToolStateValidation.Valid
            override fun execute(arguments: StructuredData.ObjectValue) = AssistantToolExecutionOutcome.OutcomeUnknown("unknown")
            override suspend fun executeAsync(arguments: StructuredData.ObjectValue) = AssistantToolExecutionOutcome.OutcomeUnknown("unknown")
            override suspend fun executeAsync(arguments: StructuredData.ObjectValue, identity: AssistantToolExecutionIdentity) =
                AssistantToolExecutionOutcome.OutcomeUnknown("unknown")
            override suspend fun reconcileExternalEffect(identity: AgentExternalEffectIdentity): AgentExternalEffectReconciliationResult {
                calls++
                return adapterResult
            }
        }
        val coordinator = AssistantRecoveredExecutionCoordinator(
            journal,
            AssistantToolDispatcher(AssistantToolRegistry(listOf(
                AssistantToolRegistration(
                    AssistantToolDefinition("test.external", "External action.", emptyList(), AssistantToolRisk.CONSEQUENTIAL),
                    handler
                )
            ))),
            AssistantExecutionAuthorizer { AssistantExecutionAuthorization.Allowed },
            Clock.fixed(Instant.ofEpochMilli(500), ZoneOffset.UTC)
        ) { true }
        val first = coordinator.reconcileUnknownEffect(step.id)
        assertEquals(AssistantRecoveryResumeStatus.OUTCOME_UNKNOWN, first.status)
        assertEquals(AgentEffectReconciliationOutcome.OUTCOME_UNKNOWN,
            journal.getReconciliationReceipt(step.idempotencyKey)!!.outcome)
        assertEquals(AgentExecutionStepStatus.OUTCOME_UNKNOWN, journal.steps.getValue(step.id).status)

        adapterResult = AgentExternalEffectReconciliationResult.ConfirmedSuccess(
            """{"provider_receipt":"confirmed-after-convergence"}""", 600
        )
        val second = coordinator.reconcileUnknownEffect(step.id)
        assertEquals(AssistantRecoveryResumeStatus.RECONCILED_SUCCESS, second.status)
        assertEquals(2, calls)
        val observations = journal.listReconciliationObservations(step.idempotencyKey)
        assertEquals(2, observations.size)
        assertEquals(AgentEffectReconciliationOutcome.OUTCOME_UNKNOWN, observations.first().outcome)
        assertEquals(AgentEffectReconciliationOutcome.CONFIRMED_SUCCESS, observations.last().outcome)
    }

    private fun externalReconciliationDispatcher(
        reconcile: suspend (AgentExternalEffectIdentity) -> AgentExternalEffectReconciliationResult
    ) = AssistantToolDispatcher(
        AssistantToolRegistry(
            listOf(
                AssistantToolRegistration(
                    AssistantToolDefinition(
                        id = "test.external",
                        description = "Read-only external effect reconciliation test tool.",
                        parameters = emptyList(),
                        risk = AssistantToolRisk.CONSEQUENTIAL
                    ),
                    object : AssistantDurableAsyncToolHandler, AssistantExternalEffectReconciler {
                        override val retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED
                        override val effectAdapterId = "test.external.adapter"
                        override val effectAdapterVersion = "test-adapter-v1"
                        override fun effectResourceIdentity(arguments: StructuredData.ObjectValue) = "test-resource"
                        override val reconciliationAdapterId = "test.external.adapter"
                        override fun validateCurrentState(arguments: StructuredData.ObjectValue) =
                            AssistantToolStateValidation.Valid
                        override fun confirmationSummary(arguments: StructuredData.ObjectValue) =
                            "Verify the original external operation."
                        override fun execute(arguments: StructuredData.ObjectValue) =
                            AssistantToolExecutionOutcome.OutcomeUnknown("External effect remains uncertain.")
                        override suspend fun executeAsync(arguments: StructuredData.ObjectValue) =
                            AssistantToolExecutionOutcome.OutcomeUnknown("External effect remains uncertain.")
                        override suspend fun executeAsync(
                            arguments: StructuredData.ObjectValue,
                            identity: AssistantToolExecutionIdentity
                        ) = AssistantToolExecutionOutcome.OutcomeUnknown("External effect remains uncertain.")
                        override suspend fun reconcileExternalEffect(identity: AgentExternalEffectIdentity) =
                            reconcile(identity)
                    }
                )
            )
        )
    )

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun recoveryStep() = AgentExecutionStep(
        id = "recovered-step",
        runId = "failed-run",
        sequence = 0,
        toolCallId = "provider-call-1",
        idempotencyKey = "failed-run:0:provider-call-1",
        toolName = "project.task.create",
        argumentsJson = """{"title":"Recovered task"}""",
        status = AgentExecutionStepStatus.RECOVERY_PENDING,
        failureReason = "Interrupted before completion.",
        retrySafety = AgentExecutionRetrySafety.LOCAL_IDEMPOTENT,
        effectAdapterId = "irminsul.project.task.create",
        effectAdapterVersion = "2",
        resourceIdentitySha256 = sha256("test-resource"),
        providerConfigurationFingerprintSha256 = "c".repeat(64),
        credentialGenerationReference = "11111111-1111-4111-8111-111111111111",
        createdAtEpochMillis = 1,
        updatedAtEpochMillis = 2
    )

    private fun failedRun() = AgentRun(
        id = "failed-run",
        agentId = "agent-1",
        prompt = "Create a task.",
        status = AgentRunStatus.FAILED,
        result = "Interrupted.",
        createdAtEpochMillis = 1,
        startedAtEpochMillis = 2,
        finishedAtEpochMillis = 3
    )

    private fun dispatcher(handler: AssistantDurableAsyncToolHandler) = AssistantToolDispatcher(
        AssistantToolRegistry(
            listOf(
                AssistantToolRegistration(
                    AssistantToolDefinition(
                        id = "project.task.create",
                        description = "Create a task.",
                        parameters = listOf(AssistantToolParameter("title", AssistantToolValueType.STRING)),
                        risk = AssistantToolRisk.REVERSIBLE
                    ),
                    handler
                )
            )
        )
    )

    private fun durableHandler(
        validate: () -> AssistantToolStateValidation = { AssistantToolStateValidation.Valid },
        onExecute: suspend (AssistantToolExecutionIdentity) -> AssistantToolExecutionOutcome
    ) = object : AssistantDurableAsyncToolHandler {
        override val retrySafety = AgentExecutionRetrySafety.LOCAL_IDEMPOTENT
        override val effectAdapterId = "irminsul.project.task.create"
        override val effectAdapterVersion = "2"
        override fun effectResourceIdentity(arguments: StructuredData.ObjectValue) = "test-resource"
        override fun validateCurrentState(arguments: StructuredData.ObjectValue) = validate()
        override fun confirmationSummary(arguments: StructuredData.ObjectValue) =
            "Create task: ${(arguments.fields["title"] as StructuredData.StringValue).value}"
        override fun execute(arguments: StructuredData.ObjectValue) =
            AssistantToolExecutionOutcome.DurableExecutionUnsupported
        override suspend fun executeAsync(arguments: StructuredData.ObjectValue) =
            AssistantToolExecutionOutcome.DurableExecutionUnsupported
        override suspend fun executeAsync(
            arguments: StructuredData.ObjectValue,
            identity: AssistantToolExecutionIdentity
        ) = onExecute(identity)
    }

    private class MutableClock(var nowEpochMillis: Long) : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId): Clock = this
        override fun instant() = Instant.ofEpochMilli(nowEpochMillis)
        override fun millis() = nowEpochMillis
    }

    private class FakeJournal : AgentExecutionJournal, AgentRunOwnershipRepository, AgentEffectReconciliationRepository {
        val steps = linkedMapOf<String, AgentExecutionStep>()
        var run: AgentRun? = null
        private var lease: AgentRunLease? = null
        private var generation = 0L
        private val receipts = linkedMapOf<String, MutableList<AgentEffectReconciliationReceipt>>()
        fun hasActiveLease(): Boolean = lease != null
        override suspend fun createStep(step: AgentExecutionStep) {
            check(steps.putIfAbsent(step.id, step) == null)
        }
        override suspend fun updateStep(step: AgentExecutionStep) {
            val previous = steps[step.id] ?: error("Missing step.")
            AgentExecutionStepTransition.validate(previous, step)
            steps[step.id] = step
        }
        override suspend fun createStepOwned(step: AgentExecutionStep, lease: AgentRunLease, nowEpochMillis: Long) {
            check(isCurrentRunOwner(lease, nowEpochMillis))
            createStep(step)
        }
        override suspend fun updateStepOwned(step: AgentExecutionStep, lease: AgentRunLease, nowEpochMillis: Long) {
            check(isCurrentRunOwner(lease, nowEpochMillis))
            updateStep(step)
        }
        override suspend fun getStep(id: String) = steps[id]
        override suspend fun listSteps(runId: String, limit: Int) =
            steps.values.filter { it.runId == runId }.sortedBy { it.sequence }.take(limit)
        override suspend fun getRun(runId: String) = run?.takeIf { it.id == runId }
        override suspend fun recoverInterruptedSteps(runId: String, recoveredAtEpochMillis: Long) = Unit
        override suspend fun claimRunOwnership(runId: String, ownerToken: String, nowEpochMillis: Long, leaseDurationMillis: Long): AgentRunLease? {
            if (run?.id != runId || run?.status !in setOf(
                    AgentRunStatus.FAILED, AgentRunStatus.CANCELLED
                )
            ) return null
            if (lease?.expiresAtEpochMillis?.let { it > nowEpochMillis } == true) return null
            generation++
            return AgentRunLease(runId, ownerToken, generation, nowEpochMillis, nowEpochMillis,
                nowEpochMillis + leaseDurationMillis).also { lease = it }
        }
        override suspend fun renewRunOwnership(lease: AgentRunLease, nowEpochMillis: Long, leaseDurationMillis: Long): AgentRunLease? {
            val current = this.lease ?: return null
            if (current.ownerToken != lease.ownerToken || current.fencingGeneration != lease.fencingGeneration ||
                current.heartbeatAtEpochMillis != lease.heartbeatAtEpochMillis ||
                current.expiresAtEpochMillis <= nowEpochMillis) return null
            return current.copy(heartbeatAtEpochMillis = nowEpochMillis,
                expiresAtEpochMillis = nowEpochMillis + leaseDurationMillis).also { this.lease = it }
        }
        override suspend fun releaseRunOwnership(lease: AgentRunLease, releasedAtEpochMillis: Long): Boolean {
            val current = this.lease ?: return false
            if (current.ownerToken != lease.ownerToken || current.fencingGeneration != lease.fencingGeneration ||
                current.heartbeatAtEpochMillis != lease.heartbeatAtEpochMillis ||
                current.expiresAtEpochMillis <= releasedAtEpochMillis) return false
            this.lease = null
            return true
        }
        override suspend fun releaseTerminalRunOwnership(runId: String, releasedAtEpochMillis: Long): Boolean {
            lease = null
            return true
        }
        override suspend fun isCurrentRunOwner(lease: AgentRunLease, nowEpochMillis: Long): Boolean =
            this.lease?.let { it.ownerToken == lease.ownerToken &&
                it.fencingGeneration == lease.fencingGeneration &&
                it.heartbeatAtEpochMillis == lease.heartbeatAtEpochMillis &&
                it.expiresAtEpochMillis > nowEpochMillis } == true
        override suspend fun listExpiredRunOwnership(nowEpochMillis: Long, limit: Int): List<ExpiredAgentRunOwnership> =
            listOfNotNull(lease?.takeIf { it.expiresAtEpochMillis <= nowEpochMillis }?.let {
                ExpiredAgentRunOwnership(it.runId, it.fencingGeneration, it.heartbeatAtEpochMillis, it.expiresAtEpochMillis)
            }).take(limit)
        override suspend fun persistReconciliationReceipt(
            receipt: AgentEffectReconciliationReceipt,
            lease: AgentRunLease,
            nowEpochMillis: Long
        ) {
            check(isCurrentRunOwner(lease, nowEpochMillis))
            val step = steps[receipt.stepId] ?: error("Missing step.")
            check(step.runId == receipt.runId && step.toolCallId == receipt.callId &&
                step.idempotencyKey == receipt.idempotencyKey &&
                step.status == AgentExecutionStepStatus.OUTCOME_UNKNOWN)
            val observations = receipts.getOrPut(receipt.idempotencyKey) { mutableListOf() }
            check(observations.none { it.observationId == receipt.observationId } || observations.any { it == receipt })
            if (observations.none { it.observationId == receipt.observationId }) observations += receipt
        }
        override suspend fun getReconciliationReceipt(idempotencyKey: String) =
            receipts[idempotencyKey]?.sortedBy { it.observedAtEpochMillis }?.lastOrNull()
        fun seedReceipt(receipt: AgentEffectReconciliationReceipt) {
            receipts.getOrPut(receipt.idempotencyKey) { mutableListOf() }.add(receipt)
        }
        fun listReconciliationObservations(idempotencyKey: String) = receipts[idempotencyKey].orEmpty().sortedBy { it.observedAtEpochMillis }

    }
}
