package com.irminsul.codex.integration.agent

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.irminsul.codex.data.memory.IrminsulDatabase
import com.irminsul.codex.domain.agent.*
import com.irminsul.codex.domain.assistant.AssistantConversationResult
import com.irminsul.codex.domain.assistant.AssistantConversationService
import com.irminsul.codex.presentation.viewmodel.AgentViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import com.irminsul.codex.integration.security.AgentCipher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Reopens a file-backed database through fresh repository instances to exercise the
 * same durable recovery boundary used after Android process recreation. The test
 * deliberately never replays the side effect represented by EXECUTING.
 */
@RunWith(AndroidJUnit4::class)
class AgentExecutionJournalProcessRecoveryTest {

    @Test fun persistedLeaseSurvivesRepositoryRecreationAndFencesTheExpiredOwner() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "agent-owner-restart-${System.nanoTime()}.db"
        val cipher = AgentCipher(context)
        val firstDatabase = Room.databaseBuilder(context, IrminsulDatabase::class.java, databaseName).build()
        val oldLease: AgentRunLease
        try {
            val first = RoomAgentRepository(firstDatabase.agentDao(), cipher)
            first.createAgent(AgentProfile(
                id = "agent-owner-restart", name = "Lease restart", role = "Test owner fencing",
                instructions = "Stale workers must never write.", createdAtEpochMillis = 1, updatedAtEpochMillis = 1
            ))
            first.createRun(AgentRun(
                id = "run-owner-restart", agentId = "agent-owner-restart", prompt = "Persist ownership.",
                status = AgentRunStatus.RUNNING, createdAtEpochMillis = 2, startedAtEpochMillis = 3
            ))
            first.createStep(AgentExecutionStep(
                id = "step-owner-restart", runId = "run-owner-restart", sequence = 0,
                toolCallId = "call-owner-restart", idempotencyKey = "run-owner-restart:0:call-owner-restart",
                toolName = "project.task.update_status", argumentsJson = """{"task_id":"task-1"}""",
                status = AgentExecutionStepStatus.PREPARED, createdAtEpochMillis = 4, updatedAtEpochMillis = 4
            ))
            oldLease = first.claimRunOwnership(
                "run-owner-restart", "worker-token-000000000000000000000010", 1_000, 1_000
            )!!
        } finally {
            firstDatabase.close()
        }

        val reopenedDatabase = Room.databaseBuilder(context, IrminsulDatabase::class.java, databaseName).build()
        try {
            val reopened = RoomAgentRepository(reopenedDatabase.agentDao(), cipher)
            val newLease = reopened.claimRunOwnership(
                "run-owner-restart", "worker-token-000000000000000000000011", 2_000, 5_000
            )!!
            assertEquals(oldLease.fencingGeneration + 1, newLease.fencingGeneration)
            assertFalse(reopened.isCurrentRunOwner(oldLease, 2_001))
            assertTrue(reopened.isCurrentRunOwner(newLease, 2_001))
            val approved = reopened.getStep("step-owner-restart")!!.copy(
                status = AgentExecutionStepStatus.APPROVED, updatedAtEpochMillis = 5
            )
            assertThrows(IllegalStateException::class.java) {
                runBlocking { reopened.updateStepOwned(approved, oldLease, 2_001) }
            }
            reopened.updateStepOwned(approved, newLease, 2_001)
            assertEquals(AgentExecutionStepStatus.APPROVED, reopened.getStep("step-owner-restart")!!.status)
            val interruptedRun = reopened.getRun("run-owner-restart")!!.copy(
                status = AgentRunStatus.INTERRUPTED,
                result = "Recovered after lease expiry.",
                finishedAtEpochMillis = 2_002
            )
            assertFalse(reopened.updateRunOwned(interruptedRun, oldLease, 2_001))
            assertTrue(reopened.updateRunOwned(interruptedRun, newLease, 2_002))
            assertNull(reopenedDatabase.agentDao().getRunOwnership("run-owner-restart")!!.ownerTokenHash)
            assertThrows(IllegalStateException::class.java) {
                runBlocking {
                    reopened.updateRunOwned(
                        interruptedRun.copy(result = "stale owner overwrite"),
                        oldLease,
                        2_003
                    )
                }
            }
            reopened.releaseTerminalRunOwnership("run-owner-restart", 2_002)
            Unit
        } finally {
            reopenedDatabase.close()
            context.deleteDatabase(databaseName)
        }
    }


    @Test fun confirmedReceiptSurvivesProcessRecreationBeforeCheckpointFinalization() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "agent-receipt-restart-${System.nanoTime()}.db"
        val cipher = AgentCipher(context)
        val firstDatabase = Room.databaseBuilder(context, IrminsulDatabase::class.java, databaseName).build()
        val receipt: AgentEffectReconciliationReceipt
        val oldLease: AgentRunLease
        try {
            val first = RoomAgentRepository(firstDatabase.agentDao(), cipher)
            first.createAgent(AgentProfile(
                id = "agent-receipt-restart", name = "Receipt restart", role = "Test durable evidence",
                instructions = "Do not replay an uncertain external effect.", createdAtEpochMillis = 1, updatedAtEpochMillis = 1
            ))
            first.createRun(AgentRun(
                id = "run-receipt-restart", agentId = "agent-receipt-restart", prompt = "Persist provider receipt.",
                status = AgentRunStatus.RUNNING, createdAtEpochMillis = 2, startedAtEpochMillis = 3
            ))
            val prepared = AgentExecutionStep(
                id = "step-receipt-restart", runId = "run-receipt-restart", sequence = 0,
                toolCallId = "call-receipt-restart", idempotencyKey = "run-receipt-restart:0:call-receipt-restart",
                toolName = "vault.note.create", argumentsJson = """{"name":"receipt.md"}""",
                status = AgentExecutionStepStatus.PREPARED, createdAtEpochMillis = 4, updatedAtEpochMillis = 4,
                retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
                effectAdapterId = "irminsul.android-saf.vault-mutation-receipt.v1",
                effectAdapterVersion = "1",
                resourceIdentitySha256 = "b".repeat(64),
                providerConfigurationFingerprintSha256 = "c".repeat(64),
                credentialGenerationReference = "00000000-0000-4000-8000-000000000016"
            )
            first.createStep(prepared)
            val approved = prepared.copy(status = AgentExecutionStepStatus.APPROVED, updatedAtEpochMillis = 5)
            first.updateStep(approved)
            val executing = approved.copy(status = AgentExecutionStepStatus.EXECUTING, updatedAtEpochMillis = 6)
            first.updateStep(executing)
            val unknown = executing.copy(
                status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
                failureReason = "Provider response was lost.",
                updatedAtEpochMillis = 7
            )
            first.updateStep(unknown)
            oldLease = first.claimRunOwnership(
                "run-receipt-restart", "worker-token-000000000000000000000016", 1_000, 1_000
            )!!
            receipt = AgentEffectReconciliationReceipt(
                runId = unknown.runId,
                stepId = unknown.id,
                callId = unknown.toolCallId,
                idempotencyKey = unknown.idempotencyKey,
                adapterId = unknown.effectAdapterId!!,
                outcome = AgentEffectReconciliationOutcome.CONFIRMED_SUCCESS,
                observedAtEpochMillis = 1_100,
                receiptPayloadJson = """{"provider_receipt":"confirmed-before-process-death"}""",
                requestFingerprintSha256 = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(unknown.argumentsJson.toByteArray())
                    .joinToString("") { "%02x".format(it) },
                adapterVersion = unknown.effectAdapterVersion,
                resourceIdentitySha256 = unknown.resourceIdentitySha256,
                providerConfigurationFingerprintSha256 = unknown.providerConfigurationFingerprintSha256,
                credentialGenerationReference = unknown.credentialGenerationReference
            )
            first.persistReconciliationReceipt(receipt, oldLease, 1_100)
        } finally {
            firstDatabase.close()
        }

        val reopenedDatabase = Room.databaseBuilder(context, IrminsulDatabase::class.java, databaseName).build()
        try {
            val reopened = RoomAgentRepository(reopenedDatabase.agentDao(), cipher)
            val newLease = reopened.claimRunOwnership(
                "run-receipt-restart", "worker-token-000000000000000000000017", 2_000, 5_000
            )!!
            assertEquals(oldLease.fencingGeneration + 1, newLease.fencingGeneration)
            assertEquals(receipt, reopened.getReconciliationReceipt(receipt.idempotencyKey))
            val unknown = reopened.getStep(receipt.stepId)!!
            assertEquals(AgentExecutionStepStatus.OUTCOME_UNKNOWN, unknown.status)
            val confirmed = unknown.copy(
                status = AgentExecutionStepStatus.OUTCOME_CONFIRMED_SUCCESS,
                resultJson = """{"reconciliation":"confirmed"}""",
                failureReason = null,
                updatedAtEpochMillis = 2_001
            )
            reopened.updateStepOwned(confirmed, newLease, 2_001)
            assertEquals(AgentExecutionStepStatus.OUTCOME_CONFIRMED_SUCCESS, reopened.getStep(receipt.stepId)!!.status)
        } finally {
            reopenedDatabase.close()
            context.deleteDatabase(databaseName)
        }
    }

    @Test fun competingRecoveryWorkersCannotBothOwnTheSameRun() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "agent-concurrent-recovery-${System.nanoTime()}.db"
        val database = Room.databaseBuilder(context, IrminsulDatabase::class.java, databaseName).build()
        try {
            val cipher = AgentCipher(context)
            val first = RoomAgentRepository(database.agentDao(), cipher)
            val second = RoomAgentRepository(database.agentDao(), cipher)
            val now = System.currentTimeMillis()
            first.createAgent(AgentProfile(
                id = "agent-concurrent",
                name = "Concurrent recovery",
                role = "Test recovery contention",
                instructions = "Do not overwrite a newer checkpoint.",
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now
            ))
            first.createRun(AgentRun(
                id = "run-concurrent",
                agentId = "agent-concurrent",
                prompt = "Recover one interrupted local effect.",
                status = AgentRunStatus.RUNNING,
                createdAtEpochMillis = now,
                startedAtEpochMillis = now + 1
            ))
            first.createStep(AgentExecutionStep(
                id = "step-concurrent",
                runId = "run-concurrent",
                sequence = 0,
                toolCallId = "call-concurrent",
                idempotencyKey = "run-concurrent:0:call-concurrent",
                toolName = "project.task.update_status",
                argumentsJson = """{"task_id":"task-1","status":"DONE"}""",
                status = AgentExecutionStepStatus.EXECUTING,
                retrySafety = AgentExecutionRetrySafety.LOCAL_IDEMPOTENT,
                createdAtEpochMillis = now + 2,
                updatedAtEpochMillis = now + 2
            ))

            val firstLease = first.claimRunOwnership(
                "run-concurrent", "worker-token-000000000000000000000014", now + 10, 5_000
            )!!
            val secondLease = second.claimRunOwnership(
                "run-concurrent", "worker-token-000000000000000000000015", now + 11, 5_000
            )
            assertEquals(null, secondLease)
            first.recoverInterruptedStepsOwned("run-concurrent", firstLease, now + 12)

            val recovered = first.getStep("step-concurrent")
            assertEquals(AgentExecutionStepStatus.RECOVERY_PENDING, recovered?.status)
            assertEquals(AgentExecutionRetrySafety.LOCAL_IDEMPOTENT, recovered?.retrySafety)
        } finally {
            database.close()
            context.deleteDatabase(databaseName)
        }
    }

    @Test fun reopenedRepositoryRecoversEveryPreExecutionPhaseAndPreservesTerminalOutcomes() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "agent-process-recovery-${System.nanoTime()}.db"
        val cipher = AgentCipher(context)
        val firstDatabase = Room.databaseBuilder(context, IrminsulDatabase::class.java, databaseName).build()
        try {
            val firstRepository = RoomAgentRepository(firstDatabase.agentDao(), cipher)
            val now = System.currentTimeMillis()
            firstRepository.createAgent(AgentProfile(
                id = "agent-process",
                name = "Recovery test",
                role = "Test recovery",
                instructions = "Never replay an uncertain side effect.",
                enabled = true,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now
            ))
            firstRepository.createRun(AgentRun(
                id = "run-process",
                agentId = "agent-process",
                prompt = "Simulate a process interruption.",
                status = AgentRunStatus.RUNNING,
                createdAtEpochMillis = now,
                startedAtEpochMillis = now + 1
            ))
            firstRepository.createStep(AgentExecutionStep(
                id = "step-prepared",
                runId = "run-process",
                sequence = 0,
                toolCallId = "call-prepared",
                idempotencyKey = "run-process:0:call-prepared",
                toolName = "memory.create",
                argumentsJson = """{"text":"not executed"}""",
                status = AgentExecutionStepStatus.PREPARED,
                createdAtEpochMillis = now + 2,
                updatedAtEpochMillis = now + 2
            ))
            val interruptedSteps = listOf(
                AgentExecutionStepStatus.AWAITING_APPROVAL,
                AgentExecutionStepStatus.APPROVED,
                AgentExecutionStepStatus.EXECUTING,
                AgentExecutionStepStatus.SUCCEEDED
            )
            interruptedSteps.forEachIndexed { index, status ->
                firstRepository.createStep(AgentExecutionStep(
                    id = "step-${status.name.lowercase()}",
                    runId = "run-process",
                    sequence = index + 1,
                    toolCallId = "call-${status.name.lowercase()}",
                    idempotencyKey = "run-process:${index + 1}:call-${status.name.lowercase()}",
                    toolName = "project.create",
                    argumentsJson = """{"phase":"${status.name}"}""",
                    status = status,
                    retrySafety = if (status == AgentExecutionStepStatus.APPROVED) AgentExecutionRetrySafety.LOCAL_IDEMPOTENT else AgentExecutionRetrySafety.NEVER,
                    createdAtEpochMillis = now + 3 + index,
                    updatedAtEpochMillis = now + 3 + index
                ))
            }
            firstRepository.createStep(AgentExecutionStep(
                id = "step-local-interrupted", runId = "run-process", sequence = 5,
                toolCallId = "call-local-interrupted", idempotencyKey = "run-process:5:call-local-interrupted",
                toolName = "memory.capture", argumentsJson = """{"content":"local"}""",
                status = AgentExecutionStepStatus.EXECUTING,
                retrySafety = AgentExecutionRetrySafety.LOCAL_IDEMPOTENT,
                createdAtEpochMillis = now + 10, updatedAtEpochMillis = now + 10
            ))
            firstRepository.createStep(AgentExecutionStep(
                id = "step-external-interrupted", runId = "run-process", sequence = 6,
                toolCallId = "call-external-interrupted", idempotencyKey = "run-process:6:call-external-interrupted",
                toolName = "vault.note.create", argumentsJson = """{"name":"external"}""",
                status = AgentExecutionStepStatus.EXECUTING,
                retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
                createdAtEpochMillis = now + 11, updatedAtEpochMillis = now + 11
            ))
        } finally {
            firstDatabase.close()
        }

        val reopenedDatabase = Room.databaseBuilder(context, IrminsulDatabase::class.java, databaseName).build()
        try {
            val reopenedRepository = RoomAgentRepository(reopenedDatabase.agentDao(), AgentCipher(context))
            var providerCalls = 0
            val service = AssistantConversationService { _, _ ->
                providerCalls++
                AssistantConversationResult.Failure("The startup recovery test must not execute a provider request.")
            }

            // AgentViewModel performs the same recovery pass used when the app
            // reconstructs its workspace after Android has recreated the process.
            val viewModel = AgentViewModel(reopenedRepository, service)
            val state = withTimeout(10_000) { viewModel.uiState.first { !it.isLoading } }
            assertEquals(null, state.error)
            assertEquals(AgentRunStatus.INTERRUPTED, state.runs.single { it.id == "run-process" }.status)

            val recovered = reopenedRepository.listSteps("run-process")
            assertEquals(
                listOf(
                    AgentExecutionStepStatus.INTERRUPTED,
                    AgentExecutionStepStatus.INTERRUPTED,
                    AgentExecutionStepStatus.RECOVERY_PENDING,
                    AgentExecutionStepStatus.OUTCOME_UNKNOWN,
                    AgentExecutionStepStatus.SUCCEEDED,
                    AgentExecutionStepStatus.RECOVERY_PENDING,
                    AgentExecutionStepStatus.OUTCOME_UNKNOWN
                ),
                recovered.map { it.status }
            )
            assertEquals("call-executing", recovered[3].toolCallId)
            assertEquals(true, recovered[3].failureReason.orEmpty().contains("interrupted"))
            assertEquals("call-succeeded", recovered[4].toolCallId)
            assertEquals(true, recovered[2].isRecoveryEligible)
            assertEquals(true, recovered[5].isRecoveryEligible)
            assertEquals(false, recovered[6].isRecoveryEligible)
            assertEquals(AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED, recovered[6].retrySafety)
            assertEquals("Uncertain side effects must never be replayed during startup recovery.", 0, providerCalls)
        } finally {
            reopenedDatabase.close()
            context.deleteDatabase(databaseName)
        }
    }
}
