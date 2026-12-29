package com.irminsul.codex.integration.agent

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Process
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.irminsul.codex.data.memory.IrminsulDatabase
import com.irminsul.codex.domain.agent.AgentEffectReconciliationOutcome
import com.irminsul.codex.domain.agent.AgentEffectReconciliationReceipt
import com.irminsul.codex.domain.agent.AgentExecutionRetrySafety
import com.irminsul.codex.domain.agent.AgentExecutionStep
import com.irminsul.codex.domain.agent.AgentExecutionStepStatus
import com.irminsul.codex.domain.agent.AgentExternalEffectIdentity
import com.irminsul.codex.domain.agent.AgentExternalEffectReconciliationResult
import com.irminsul.codex.domain.agent.AgentProfile
import com.irminsul.codex.domain.agent.AgentRun
import com.irminsul.codex.domain.agent.AgentRunLease
import com.irminsul.codex.domain.agent.AgentRunOwnershipRepository
import com.irminsul.codex.domain.agent.AgentRunStatus
import com.irminsul.codex.domain.assistant.AssistantDurableAsyncToolHandler
import com.irminsul.codex.domain.assistant.AssistantExecutionAuthorization
import com.irminsul.codex.domain.assistant.AssistantExecutionAuthorizer
import com.irminsul.codex.domain.assistant.AssistantExternalEffectReconciler
import com.irminsul.codex.domain.assistant.AssistantRecoveredExecutionCoordinator
import com.irminsul.codex.domain.assistant.AssistantToolDefinition
import com.irminsul.codex.domain.assistant.AssistantToolDispatcher
import com.irminsul.codex.domain.assistant.AssistantToolExecutionIdentity
import com.irminsul.codex.domain.assistant.AssistantToolExecutionOutcome
import com.irminsul.codex.domain.assistant.AssistantToolRegistration
import com.irminsul.codex.domain.assistant.AssistantToolRegistry
import com.irminsul.codex.domain.assistant.AssistantToolRisk
import com.irminsul.codex.domain.assistant.AssistantToolStateValidation
import com.irminsul.codex.domain.model.StructuredData
import com.irminsul.codex.integration.security.AgentCipher
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.security.MessageDigest

/**
 * Two-phase instrumentation acceptance driven by the CI script:
 * prepareBoundaries writes real Room state, the runner exits, adb force-stops
 * the app package, and verifyBoundaries runs in the newly created app process.
 *
 * This is deliberately separate from repository-recreation tests. The PID and
 * process-name assertions make a same-process test run fail rather than letting
 * it masquerade as an OS process-kill test.
 */
@RunWith(AndroidJUnit4::class)
class AgentExecutionProcessKillAcceptanceTest {

    @Test
    fun prepareBoundaries() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(context.packageName, Application.getProcessName())

        context.deleteDatabase(DATABASE_NAME)
        context.deleteFile(PRE_DISPATCH_EFFECT_MARKER)
        context.deleteFile(POST_EFFECT_MARKER)
        context.deleteFile(POST_RECEIPT_EFFECT_MARKER)
        context.deleteFile(PROCESS_ID_MARKER)

        val database = Room.databaseBuilder(
            context,
            IrminsulDatabase::class.java,
            DATABASE_NAME
        ).build()
        try {
            val repository = RoomAgentRepository(database.agentDao(), AgentCipher(context))
            repository.createAgent(
                AgentProfile(
                    id = AGENT_ID,
                    name = "Process-kill acceptance",
                    role = "Exercise durable process interruption",
                    instructions = "Never replay an uncertain external side effect.",
                    createdAtEpochMillis = SEED_TIME,
                    updatedAtEpochMillis = SEED_TIME
                )
            )

            seedRunWithStep(
                repository = repository,
                runId = PRE_DISPATCH_RUN_ID,
                prompt = "Kill the app after approval but before dispatch.",
                ownerToken = "process-kill-pre-dispatch-owner-token-000001",
                now = SEED_TIME,
                step = AgentExecutionStep(
                    id = PRE_DISPATCH_STEP_ID,
                    runId = PRE_DISPATCH_RUN_ID,
                    sequence = 0,
                    toolCallId = "call-process-kill-pre-dispatch",
                    idempotencyKey = "process-kill-pre-dispatch-idempotency",
                    toolName = "project.create",
                    argumentsJson = """{"name":"must-not-be-created"}""",
                    status = AgentExecutionStepStatus.APPROVED,
                    retrySafety = AgentExecutionRetrySafety.LOCAL_IDEMPOTENT,
                    effectAdapterId = "irminsul.project.create",
                    effectAdapterVersion = "2",
                    createdAtEpochMillis = SEED_TIME + 3,
                    updatedAtEpochMillis = SEED_TIME + 3
                )
            )

            seedRunWithStep(
                repository = repository,
                runId = POST_EFFECT_RUN_ID,
                prompt = "Kill the app after the external effect but before its receipt.",
                ownerToken = "process-kill-post-effect-owner-token-0002",
                now = SEED_TIME + 1_000,
                step = externalUnknownStep(
                    id = POST_EFFECT_STEP_ID,
                    runId = POST_EFFECT_RUN_ID,
                    callId = "call-process-kill-post-effect",
                    idempotencyKey = "process-kill-post-effect-idempotency",
                    updatedAt = SEED_TIME + 1_003
                ).copy(
                    status = AgentExecutionStepStatus.EXECUTING,
                    failureReason = null
                )
            )
            context.openFileOutput(POST_EFFECT_MARKER, Context.MODE_PRIVATE).use {
                it.write("1".toByteArray(Charsets.UTF_8))
            }

            val receiptLease = seedRunWithStep(
                repository = repository,
                runId = POST_RECEIPT_RUN_ID,
                prompt = "Kill the app after receipt persistence but before checkpoint finalization.",
                ownerToken = "process-kill-post-receipt-owner-0000003",
                now = SEED_TIME + 2_000,
                step = externalUnknownStep(
                    id = POST_RECEIPT_STEP_ID,
                    runId = POST_RECEIPT_RUN_ID,
                    callId = "call-process-kill-post-receipt",
                    idempotencyKey = "process-kill-post-receipt-idempotency",
                    updatedAt = SEED_TIME + 2_003
                )
            )
            val receiptStep = repository.getStep(POST_RECEIPT_STEP_ID)
                ?: error("The post-receipt checkpoint was not persisted.")
            val receipt = AgentEffectReconciliationReceipt(
                runId = receiptStep.runId,
                stepId = receiptStep.id,
                callId = receiptStep.toolCallId,
                idempotencyKey = receiptStep.idempotencyKey,
                adapterId = receiptStep.effectAdapterId
                    ?: error("The test checkpoint has no adapter identity."),
                outcome = AgentEffectReconciliationOutcome.CONFIRMED_SUCCESS,
                observedAtEpochMillis = SEED_TIME + 2_004,
                receiptPayloadJson = """{"receipt":"committed-before-process-kill"}""",
                requestFingerprintSha256 = sha256(receiptStep.argumentsJson),
                adapterVersion = receiptStep.effectAdapterVersion,
                resourceIdentitySha256 = receiptStep.resourceIdentitySha256,
                providerConfigurationFingerprintSha256 =
                    receiptStep.providerConfigurationFingerprintSha256,
                credentialGenerationReference = receiptStep.credentialGenerationReference
            )
            context.openFileOutput(POST_RECEIPT_EFFECT_MARKER, Context.MODE_PRIVATE).use {
                it.write("1".toByteArray(Charsets.UTF_8))
            }
            repository.persistReconciliationReceipt(receipt, receiptLease, SEED_TIME + 2_004)
            val interruptedRun = repository.getRun(POST_RECEIPT_RUN_ID)
                ?: error("The post-receipt run disappeared.")
            assertTrue(
                repository.updateRunOwned(
                    interruptedRun.copy(
                        status = AgentRunStatus.INTERRUPTED,
                        result = "Process stopped after the receipt became durable.",
                        finishedAtEpochMillis = SEED_TIME + 2_005
                    ),
                    receiptLease,
                    SEED_TIME + 2_005
                )
            )
            // Keep this exact checkpoint-writing process alive after the
            // instrumentation runner exits. The foreground service runs in the
            // target app process and records its PID from that process itself.
            context.startForegroundService(
                Intent(context, ProcessKillAcceptanceHoldService::class.java)
            )
            withTimeout(10_000) {
                while (context.getFileStreamPath(PROCESS_ID_MARKER)
                        .takeIf { it.isFile }?.readText()?.trim() != Process.myPid().toString()
                ) {
                    delay(50)
                }
            }
        } finally {
            database.close()
        }
    }

    @Test
    fun verifyBoundaries() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(context.packageName, Application.getProcessName())

        val previousProcessId = InstrumentationRegistry.getArguments()
            .getString("previousProcessId")
            ?.toIntOrNull()
        assertNotNull("The CI process-kill script must supply the pre-kill PID.", previousProcessId)
        val preparedProcessId = context.getFileStreamPath(PROCESS_ID_MARKER)
            .takeIf { it.isFile }
            ?.readText()
            ?.toIntOrNull()
        assertEquals(
            "The CI driver must force-stop the same process that wrote the checkpoints.",
            preparedProcessId,
            previousProcessId
        )
        assertNotEquals(
            "Recovery must execute in a newly created app process.",
            preparedProcessId,
            Process.myPid()
        )

        val database = Room.databaseBuilder(
            context,
            IrminsulDatabase::class.java,
            DATABASE_NAME
        ).build()
        try {
            val repository = RoomAgentRepository(database.agentDao(), AgentCipher(context))
            val now = System.currentTimeMillis().coerceAtLeast(1L)

            val preDispatch = recoverAndInterrupt(
                repository,
                PRE_DISPATCH_RUN_ID,
                "process-kill-pre-dispatch-recovery-owner-0001",
                now
            )
            assertEquals(AgentExecutionStepStatus.RECOVERY_PENDING, preDispatch.status)
            assertTrue(
                "A pre-dispatch interruption must not have produced an external effect.",
                !context.getFileStreamPath(PRE_DISPATCH_EFFECT_MARKER).exists()
            )

            val postEffect = recoverAndInterrupt(
                repository,
                POST_EFFECT_RUN_ID,
                "process-kill-post-effect-recovery-owner-0002",
                System.currentTimeMillis().coerceAtLeast(1L)
            )
            assertEquals(AgentExecutionStepStatus.OUTCOME_UNKNOWN, postEffect.status)
            assertEquals(
                "The committed external effect must remain exactly once after process death.",
                "1",
                context.getFileStreamPath(POST_EFFECT_MARKER).readText()
            )
            assertNull(repository.getReconciliationReceipt(postEffect.idempotencyKey))

            val persistedReceipt = repository.getReconciliationReceipt(
                "process-kill-post-receipt-idempotency"
            )
            assertNotNull("The pre-kill reconciliation receipt must survive process death.", persistedReceipt)
            assertEquals(
                AgentEffectReconciliationOutcome.CONFIRMED_SUCCESS,
                persistedReceipt?.outcome
            )
            assertEquals(
                AgentExecutionStepStatus.OUTCOME_UNKNOWN,
                repository.getStep(POST_RECEIPT_STEP_ID)?.status
            )
            assertEquals(
                "1",
                context.getFileStreamPath(POST_RECEIPT_EFFECT_MARKER).readText()
            )

            val reconciler = CountingReceiptReconciler()
            val dispatcher = AssistantToolDispatcher(
                AssistantToolRegistry(
                    listOf(
                        AssistantToolRegistration(
                            AssistantToolDefinition(
                                id = EXTERNAL_TOOL_NAME,
                                description = "Test-only read-only reconciliation boundary.",
                                parameters = emptyList(),
                                risk = AssistantToolRisk.PERSISTENT
                            ),
                            reconciler
                        )
                    )
                )
            )
            val coordinator = AssistantRecoveredExecutionCoordinator(
                journal = repository,
                dispatcher = dispatcher,
                authorizer = AssistantExecutionAuthorizer {
                    AssistantExecutionAuthorization.Allowed
                },
                providerIdentityVerifier = { true }
            )
            val result = coordinator.reconcileUnknownEffect(POST_RECEIPT_STEP_ID)
            assertEquals(
                com.irminsul.codex.domain.assistant.AssistantRecoveryResumeStatus.RECONCILED_SUCCESS,
                result.status
            )
            assertEquals(
                AgentExecutionStepStatus.OUTCOME_CONFIRMED_SUCCESS,
                repository.getStep(POST_RECEIPT_STEP_ID)?.status
            )
            assertEquals(
                "A matching durable receipt must be reused without another adapter observation.",
                0,
                reconciler.observationCount
            )
        } finally {
            database.close()
            context.deleteDatabase(DATABASE_NAME)
            context.deleteFile(PRE_DISPATCH_EFFECT_MARKER)
            context.deleteFile(POST_EFFECT_MARKER)
            context.deleteFile(POST_RECEIPT_EFFECT_MARKER)
            context.deleteFile(PROCESS_ID_MARKER)
        }
    }

    private suspend fun seedRunWithStep(
        repository: RoomAgentRepository,
        runId: String,
        prompt: String,
        ownerToken: String,
        now: Long,
        step: AgentExecutionStep
    ): AgentRunLease {
        repository.createRun(
            AgentRun(
                id = runId,
                agentId = AGENT_ID,
                prompt = prompt,
                status = AgentRunStatus.RUNNING,
                createdAtEpochMillis = now,
                startedAtEpochMillis = now + 1
            )
        )
        val lease = repository.claimRunOwnership(
            runId,
            ownerToken,
            now + 2,
            AgentRunOwnershipRepository.MIN_LEASE_DURATION_MILLIS
        ) ?: error("Could not claim the setup lease for " + runId)
        repository.createStepOwned(step, lease, now + 3)
        return lease
    }

    private suspend fun recoverAndInterrupt(
        repository: RoomAgentRepository,
        runId: String,
        ownerToken: String,
        now: Long
    ): AgentExecutionStep {
        val lease = repository.claimRunOwnership(
            runId,
            ownerToken,
            now,
            60_000L
        ) ?: error("Could not claim the post-kill recovery lease for " + runId)
        val recoveredLease = repository.recoverInterruptedStepsOwned(runId, lease, now + 1)
        val run = repository.getRun(runId) ?: error("The interrupted run disappeared.")
        val finishedAt = System.currentTimeMillis().coerceAtLeast(now + 2)
        assertTrue(
            repository.updateRunOwned(
                run.copy(
                    status = AgentRunStatus.INTERRUPTED,
                    result = "The app process was killed and recovery classified its checkpoint.",
                    finishedAtEpochMillis = finishedAt
                ),
                recoveredLease,
                finishedAt
            )
        )
        return repository.listSteps(runId, 10).single()
    }

    private fun externalUnknownStep(
        id: String,
        runId: String,
        callId: String,
        idempotencyKey: String,
        updatedAt: Long
    ) = AgentExecutionStep(
        id = id,
        runId = runId,
        sequence = 0,
        toolCallId = callId,
        idempotencyKey = idempotencyKey,
        toolName = EXTERNAL_TOOL_NAME,
        argumentsJson = """{"resource":"process-kill-resource"}""",
        status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
        failureReason = "The provider may have committed before process death.",
        retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
        effectAdapterId = EXTERNAL_ADAPTER_ID,
        effectAdapterVersion = EXTERNAL_ADAPTER_VERSION,
        resourceIdentitySha256 = sha256(EXTERNAL_RESOURCE_IDENTITY),
        providerConfigurationFingerprintSha256 = PROVIDER_FINGERPRINT,
        credentialGenerationReference = CREDENTIAL_GENERATION,
        createdAtEpochMillis = updatedAt - 1,
        updatedAtEpochMillis = updatedAt
    )

    private class CountingReceiptReconciler :
        AssistantDurableAsyncToolHandler,
        AssistantExternalEffectReconciler {
        var observationCount = 0

        override val retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED
        override val effectAdapterId = EXTERNAL_ADAPTER_ID
        override val effectAdapterVersion = EXTERNAL_ADAPTER_VERSION
        override val reconciliationAdapterId = EXTERNAL_ADAPTER_ID

        override fun effectResourceIdentity(arguments: StructuredData.ObjectValue) =
            EXTERNAL_RESOURCE_IDENTITY

        override fun validateCurrentState(arguments: StructuredData.ObjectValue) =
            AssistantToolStateValidation.Valid

        override suspend fun executeAsync(arguments: StructuredData.ObjectValue) =
            AssistantToolExecutionOutcome.DurableExecutionUnsupported

        override suspend fun executeAsync(
            arguments: StructuredData.ObjectValue,
            identity: AssistantToolExecutionIdentity
        ) = AssistantToolExecutionOutcome.DurableExecutionUnsupported

        override suspend fun reconcileExternalEffect(identity: AgentExternalEffectIdentity):
            AgentExternalEffectReconciliationResult {
            observationCount += 1
            return AgentExternalEffectReconciliationResult.StillUnknown(
                System.currentTimeMillis(),
                "A pre-existing durable receipt should have bypassed adapter observation."
            )
        }
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    companion object {
        private const val DATABASE_NAME = "irminsul-process-kill-acceptance.db"
        private const val PRE_DISPATCH_EFFECT_MARKER = "process-kill-pre-dispatch.marker"
        private const val POST_EFFECT_MARKER = "process-kill-post-effect.marker"
        private const val POST_RECEIPT_EFFECT_MARKER = "process-kill-post-receipt.marker"
        private const val PROCESS_ID_MARKER = "process-kill-setup.pid"
        private const val AGENT_ID = "agent-process-kill-acceptance"
        private const val PRE_DISPATCH_RUN_ID = "run-process-kill-pre-dispatch"
        private const val POST_EFFECT_RUN_ID = "run-process-kill-post-effect"
        private const val POST_RECEIPT_RUN_ID = "run-process-kill-post-receipt"
        private const val PRE_DISPATCH_STEP_ID = "step-process-kill-pre-dispatch"
        private const val POST_EFFECT_STEP_ID = "step-process-kill-post-effect"
        private const val POST_RECEIPT_STEP_ID = "step-process-kill-post-receipt"
        private const val EXTERNAL_TOOL_NAME = "test.external.effect"
        private const val EXTERNAL_ADAPTER_ID = "test.process-kill.external"
        private const val EXTERNAL_ADAPTER_VERSION = "1"
        private const val EXTERNAL_RESOURCE_IDENTITY = "process-kill-resource"
        private const val PROVIDER_FINGERPRINT = "cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc"
        private const val CREDENTIAL_GENERATION = "00000000-0000-4000-8000-000000000016"
        private const val SEED_TIME = 1_000L
    }
}
