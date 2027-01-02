package com.irminsul.codex.integration.agent

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.irminsul.codex.data.memory.IrminsulDatabase
import com.irminsul.codex.domain.agent.AgentProfile
import com.irminsul.codex.domain.agent.AgentRun
import com.irminsul.codex.domain.agent.AgentRunStatus
import com.irminsul.codex.domain.agent.AgentExecutionStep
import com.irminsul.codex.domain.agent.AgentExecutionJournal
import com.irminsul.codex.domain.agent.AgentExecutionStepStatus
import com.irminsul.codex.domain.agent.AgentExecutionRetrySafety
import com.irminsul.codex.domain.agent.AgentEffectReconciliationReceipt
import com.irminsul.codex.domain.agent.AgentEffectReconciliationOutcome
import com.irminsul.codex.integration.security.AgentCipher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class RoomAgentRepositoryTest {
    private lateinit var database: IrminsulDatabase
    private lateinit var repository: RoomAgentRepository
    private lateinit var cipher: AgentCipher

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, IrminsulDatabase::class.java).build()
        cipher = AgentCipher(context)
        repository = RoomAgentRepository(database.agentDao(), cipher)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun profileAndRunRoundTripWithoutPlaintextAtRest() = runBlocking {
        val agent = agent()
        repository.createAgent(agent)
        val run = completedRun()
        repository.createRun(run)

        val profileRow = database.agentDao().getAgent(agent.id)!!
        val runRow = database.agentDao().getRun(run.id)!!
        assertFalse(profileRow.encryptedPayload.contains(agent.name))
        assertFalse(profileRow.encryptedPayload.contains(agent.instructions))
        assertFalse(runRow.encryptedPayload.contains(run.prompt))
        assertFalse(runRow.encryptedPayload.contains(run.result!!))
        assertEquals(agent, repository.getAgent(agent.id))
        assertEquals(run, repository.listRuns(agent.id).single())
    }

    @Test
    fun deletingAgentCascadesTerminalRunHistory() = runBlocking {
        val agent = agent()
        repository.createAgent(agent)
        repository.createRun(completedRun())
        repository.createRun(AgentRun(
            id = "run-delete", agentId = agent.id, prompt = "Delete terminal history too.",
            status = AgentRunStatus.INTERRUPTED, result = "Execution stopped without unresolved effects.",
            createdAtEpochMillis = 300, startedAtEpochMillis = 301, finishedAtEpochMillis = 302
        ))

        repository.deleteAgent(agent.id)

        assertNull(repository.getAgent(agent.id))
        assertEquals(emptyList<AgentRun>(), repository.listRuns())
        assertEquals(emptyList<AgentExecutionStep>(), repository.listSteps("run-delete"))
    }

    @Test
    fun orphanQueuedRunCanOnlyBeInterruptedThroughFencedOwnership() = runBlocking {
        val profile = agent()
        repository.createAgent(profile)
        val queued = AgentRun(
            id = "queued-orphan",
            agentId = profile.id,
            prompt = "Recover a queued run after process interruption.",
            status = AgentRunStatus.QUEUED,
            createdAtEpochMillis = 200L
        )
        repository.createRun(queued)

        val lease = requireNotNull(
            repository.claimRunOwnership(
                runId = queued.id,
                ownerToken = "queued-recovery-owner-token-with-valid-length",
                nowEpochMillis = 300L,
                leaseDurationMillis = 60_000L
            )
        )
        val interrupted = queued.copy(
            status = AgentRunStatus.INTERRUPTED,
            result = "Assistant chat was interrupted before execution began.",
            finishedAtEpochMillis = 301L
        )

        assertTrue(repository.updateRunOwned(interrupted, lease, 301L))
        assertEquals(interrupted, repository.getRun(queued.id))
        assertTrue("Terminal finalization must release the owner lease.",
            !repository.isCurrentRunOwner(lease, 302L))
        assertNull(
            repository.claimRunOwnership(
                runId = queued.id,
                ownerToken = "second-recovery-owner-token-with-valid-length",
                nowEpochMillis = 302L,
                leaseDurationMillis = 60_000L
            )
        )
    }

    @Test
    fun staleTerminalCleanupCannotReleaseASuccessorRecoveryOwner() = runBlocking {
        val profile = agent()
        repository.createAgent(profile)
        val running = AgentRun(
            id = "terminal-owner-takeover",
            agentId = profile.id,
            prompt = "A stale cleanup must not release the next recovery worker.",
            status = AgentRunStatus.RUNNING,
            createdAtEpochMillis = 200L,
            startedAtEpochMillis = 201L
        )
        repository.createRun(running)
        repository.createStep(executionStep().copy(
            id = "terminal-owner-unknown-step",
            runId = running.id,
            status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            failureReason = "The provider response was lost.",
            retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            updatedAtEpochMillis = 301L
        ))
        val originalOwner = requireNotNull(repository.claimRunOwnership(
            running.id,
            "original-terminal-owner-token-valid-length",
            300L,
            1_000L
        ))
        val interrupted = running.copy(
            status = AgentRunStatus.INTERRUPTED,
            result = "The original worker stopped with an unknown provider outcome.",
            finishedAtEpochMillis = 400L
        )
        assertTrue(repository.updateRunOwned(interrupted, originalOwner, 400L))

        val successor = requireNotNull(repository.claimRunOwnership(
            running.id,
            "successor-terminal-owner-token-valid-length",
            500L,
            5_000L
        ))
        assertFalse(repository.releaseTerminalRunOwnership(running.id, 600L))
        assertTrue("A stale terminal cleanup must not clear a successor's live lease.",
            repository.isCurrentRunOwner(successor, 600L))
    }

    @Test
    fun interruptedRunCanBeReclaimedOnlyWhenARecoverableCheckpointExists() = runBlocking {
        val profile = agent()
        repository.createAgent(profile)
        val running = AgentRun(
            id = "interrupted-with-recovery-step",
            agentId = profile.id,
            prompt = "Recover a durable local operation.",
            status = AgentRunStatus.RUNNING,
            createdAtEpochMillis = 200L,
            startedAtEpochMillis = 201L
        )
        repository.createRun(running)
        val checkpoint = executionStep().copy(
            id = "recoverable-checkpoint",
            runId = running.id,
            status = AgentExecutionStepStatus.RECOVERY_PENDING,
            failureReason = "The process stopped before the local result was checkpointed.",
            retrySafety = AgentExecutionRetrySafety.LOCAL_IDEMPOTENT,
            updatedAtEpochMillis = 301L
        )
        repository.createStep(checkpoint)
        val interrupted = running.copy(
            status = AgentRunStatus.INTERRUPTED,
            result = "The original process stopped.",
            finishedAtEpochMillis = 302L
        )
        repository.updateRun(interrupted)

        val recoveryLease = repository.claimRunOwnership(
            runId = interrupted.id,
            ownerToken = "valid-recovery-owner-token-for-checkpoint",
            nowEpochMillis = 303L,
            leaseDurationMillis = 60_000L
        )

        assertNotNull("A durable recoverable checkpoint must remain reclaimable.", recoveryLease)
        assertEquals(interrupted.id, recoveryLease?.runId)
    }

    @Test
    fun interruptedRunWithUnknownExternalOutcomeRemainsClaimableForReconciliation() = runBlocking {
        val profile = agent()
        repository.createAgent(profile)
        val running = AgentRun(
            id = "interrupted-with-unknown-effect",
            agentId = profile.id,
            prompt = "Reconcile an external operation whose response was lost.",
            status = AgentRunStatus.RUNNING,
            createdAtEpochMillis = 400L,
            startedAtEpochMillis = 401L
        )
        repository.createRun(running)
        val checkpoint = executionStep().copy(
            id = "unknown-external-checkpoint",
            runId = running.id,
            status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            failureReason = "The provider response was lost after dispatch.",
            retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            updatedAtEpochMillis = 402L
        )
        repository.createStep(checkpoint)
        val interrupted = running.copy(
            status = AgentRunStatus.INTERRUPTED,
            result = "The original process stopped with an unknown provider outcome.",
            finishedAtEpochMillis = 403L
        )
        repository.updateRun(interrupted)

        val reconciliationLease = repository.claimRunOwnership(
            runId = interrupted.id,
            ownerToken = "valid-external-reconciliation-owner",
            nowEpochMillis = 404L,
            leaseDurationMillis = 60_000L
        )

        assertNotNull("Unknown external effects must remain claimable for reconciliation, never replay.", reconciliationLease)
        assertEquals(interrupted.id, reconciliationLease?.runId)
    }

    @Test
    fun cancelledRunWithUnknownExternalOutcomeRemainsClaimableForReconciliation() = runBlocking {
        val profile = agent()
        repository.createAgent(profile)
        val running = AgentRun(
            id = "cancelled-with-unknown-effect",
            agentId = profile.id,
            prompt = "Reconcile an external operation after user cancellation.",
            status = AgentRunStatus.RUNNING,
            createdAtEpochMillis = 450L,
            startedAtEpochMillis = 451L
        )
        repository.createRun(running)
        repository.createStep(
            executionStep().copy(
                id = "cancelled-unknown-checkpoint",
                runId = running.id,
                status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
                failureReason = "The provider response was lost during cancellation.",
                retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
                updatedAtEpochMillis = 452L
            )
        )
        val cancelled = running.copy(
            status = AgentRunStatus.CANCELLED,
            result = "The user cancelled while an external outcome remained unknown.",
            finishedAtEpochMillis = 453L
        )
        repository.updateRun(cancelled)

        val lease = repository.claimRunOwnership(
            runId = cancelled.id,
            ownerToken = "valid-cancelled-reconciliation-owner",
            nowEpochMillis = 454L,
            leaseDurationMillis = 60_000L
        )

        assertNotNull(
            "Cancellation must not make an unknown external effect permanently unreconcilable.",
            lease
        )
        assertEquals(cancelled.id, lease?.runId)
    }

    @Test
    fun queuedRunCanEnterRunningOnlyUnderLeaseAndRetainsLeaseUntilTerminalCommit() = runBlocking {
        val profile = agent()
        repository.createAgent(profile)
        val queued = AgentRun(
            id = "queued-to-running",
            agentId = profile.id,
            prompt = "Start under fenced ownership.",
            status = AgentRunStatus.QUEUED,
            createdAtEpochMillis = 200L
        )
        repository.createRun(queued)
        val lease = requireNotNull(
            repository.claimRunOwnership(
                queued.id,
                "assistant-start-owner-token-with-valid-length",
                300L,
                60_000L
            )
        )
        val running = queued.copy(
            status = AgentRunStatus.RUNNING,
            startedAtEpochMillis = 301L
        )

        assertTrue(repository.updateRunOwned(running, lease, 302L))
        assertEquals(running, repository.getRun(queued.id))
        assertTrue("The lease must remain active for the orchestrator.", repository.isCurrentRunOwner(lease, 303L))
        assertThrows(IllegalStateException::class.java) {
            runBlocking { repository.updateRun(running.copy(result = "Unowned write attempt.")) }
        }

        val terminal = running.copy(
            status = AgentRunStatus.COMPLETED,
            result = "Finished under the same owner.",
            finishedAtEpochMillis = 400L
        )
        assertTrue(repository.updateRunOwned(terminal, lease, 401L))
        assertEquals(terminal, repository.getRun(queued.id))
        assertFalse("Terminal commit must atomically release the lease.", repository.isCurrentRunOwner(lease, 402L))
    }

    @Test
    fun indexedRunStatusTamperingIsRejectedByAuthenticatedPayload() = runBlocking {
        val agent = agent()
        repository.createAgent(agent)
        val run = completedRun()
        repository.createRun(run)
        val row = database.agentDao().getRun(run.id)!!
        database.openHelper.writableDatabase.execSQL(
            "UPDATE agent_runs SET status = ? WHERE id = ?",
            arrayOf(AgentRunStatus.FAILED.name, run.id)
        )

        assertThrows(GeneralSecurityException::class.java) {
            runBlocking { repository.listRuns(agent.id) }
        }
        Unit
    }


    @Test
    fun executionStepsAreEncryptedAndPersistedInSequence() = runBlocking {
        val agent = agent()
        repository.createAgent(agent)
        repository.createRun(AgentRun(
            id = "run-steps", agentId = agent.id, prompt = "Run approved tools.",
            status = AgentRunStatus.RUNNING, createdAtEpochMillis = 200, startedAtEpochMillis = 201
        ))
        val prepared = executionStep()
        repository.createStep(prepared)

        val stored = database.agentDao().getExecutionStep(prepared.id)!!
        assertFalse(stored.encryptedPayload.contains(prepared.argumentsJson))
        assertFalse(stored.encryptedPayload.contains(prepared.toolName))
        assertEquals(prepared, repository.getStep(prepared.id))

        val waiting = prepared.copy(
            status = AgentExecutionStepStatus.AWAITING_APPROVAL,
            updatedAtEpochMillis = 301
        )
        repository.updateStep(waiting)
        val approved = waiting.copy(
            status = AgentExecutionStepStatus.APPROVED,
            updatedAtEpochMillis = 302
        )
        repository.updateStep(approved)
        val executing = approved.copy(
            status = AgentExecutionStepStatus.EXECUTING,
            updatedAtEpochMillis = 303
        )
        repository.updateStep(executing)
        val unknown = executing.copy(
            status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            updatedAtEpochMillis = 304
        )
        repository.updateStep(unknown)

        assertEquals(listOf(unknown), repository.listSteps("run-steps"))
    }

    @Test
    fun executionStepCannotBeReplayedAfterUncertainOutcome() = runBlocking {
        val agent = agent()
        repository.createAgent(agent)
        repository.createRun(AgentRun(
            id = "run-uncertain", agentId = agent.id, prompt = "Write once.",
            status = AgentRunStatus.RUNNING, createdAtEpochMillis = 200, startedAtEpochMillis = 201
        ))
        val prepared = executionStep().copy(id = "step-uncertain", runId = "run-uncertain")
        repository.createStep(prepared)
        val approved = prepared.copy(
            status = AgentExecutionStepStatus.APPROVED,
            updatedAtEpochMillis = 301
        )
        repository.updateStep(approved)
        val executing = approved.copy(
            status = AgentExecutionStepStatus.EXECUTING,
            updatedAtEpochMillis = 302
        )
        repository.updateStep(executing)
        val uncertain = executing.copy(
            status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            updatedAtEpochMillis = 303
        )
        repository.updateStep(uncertain)

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                repository.updateStep(uncertain.copy(
                    status = AgentExecutionStepStatus.EXECUTING,
                    updatedAtEpochMillis = 304
                ))
            }
        }
        Unit
    }


    @Test
    fun interruptedExecutionIsClassifiedWithoutReplayingSideEffects() = runBlocking {
        val agent = agent()
        repository.createAgent(agent)
        repository.createRun(AgentRun(
            id = "run-recovery", agentId = agent.id, prompt = "Recover interrupted tools.",
            status = AgentRunStatus.RUNNING, createdAtEpochMillis = 200, startedAtEpochMillis = 201
        ))
        val prepared = executionStep().copy(id = "step-prepared", runId = "run-recovery")
        repository.createStep(prepared)
        val approved = prepared.copy(
            id = "step-approved",
            sequence = 1,
            toolCallId = "call-approved",
            idempotencyKey = "run-recovery:1:call-approved"
        )
        repository.createStep(approved)
        val executing = approved.copy(
            id = "step-executing",
            sequence = 2,
            toolCallId = "call-executing",
            idempotencyKey = "run-recovery:2:call-executing",
            status = AgentExecutionStepStatus.APPROVED,
            updatedAtEpochMillis = 301
        )
        repository.createStep(executing.copy(status = AgentExecutionStepStatus.PREPARED, updatedAtEpochMillis = 300))
        repository.updateStep(executing)
        val inFlight = executing.copy(
            status = AgentExecutionStepStatus.EXECUTING,
            updatedAtEpochMillis = 302
        )
        repository.updateStep(inFlight)

        repository = RoomAgentRepository(
            database.agentDao(),
            cipher,
            clock = Clock.fixed(Instant.ofEpochMilli(400), ZoneOffset.UTC)
        )
        val recoveryLease = repository.claimRunOwnership(
            "run-recovery", "worker-token-000000000000000000000013", 400, 5_000
        )!!
        repository.recoverInterruptedStepsOwned("run-recovery", recoveryLease, 400)

        val recovered = repository.listSteps("run-recovery")
        assertEquals(AgentExecutionStepStatus.INTERRUPTED, recovered[0].status)
        assertEquals(AgentExecutionStepStatus.INTERRUPTED, recovered[1].status)
        assertEquals(AgentExecutionStepStatus.OUTCOME_UNKNOWN, recovered[2].status)
        assertFalse(recovered[2].failureReason.isNullOrBlank())
    }

    @Test
    fun staleLeaseHeartbeatCannotCreateCheckpointAfterRenewal() = runBlocking {
        val agent = agent()
        repository.createAgent(agent)
        repository.createRun(AgentRun(
            id = "run-stale-heartbeat", agentId = agent.id, prompt = "Reject stale lease timestamps.",
            status = AgentRunStatus.RUNNING, createdAtEpochMillis = 200, startedAtEpochMillis = 201
        ))
        val originalLease = repository.claimRunOwnership(
            "run-stale-heartbeat", "worker-token-000000000000000000000013", 1_000, 1_000
        )!!
        val renewedLease = repository.renewRunOwnership(originalLease, 1_500, 1_000)!!
        val staleStep = executionStep().copy(id = "step-stale-heartbeat", runId = "run-stale-heartbeat")

        assertThrows(IllegalStateException::class.java) {
            runBlocking { repository.createStepOwned(staleStep, originalLease, 1_200) }
        }
        assertNull(repository.getStep(staleStep.id))
        assertTrue(repository.isCurrentRunOwner(renewedLease, 1_500))
    }

    @Test
    fun staleCheckpointCompareAndSetCannotOverwriteConcurrentSameStatusMutation() = runBlocking {
        val agent = agent()
        repository.createAgent(agent)
        repository.createRun(AgentRun(
            id = "run-cas", agentId = agent.id, prompt = "Concurrent checkpoint updates.",
            status = AgentRunStatus.RUNNING, createdAtEpochMillis = 200, startedAtEpochMillis = 201
        ))
        val prepared = executionStep().copy(id = "step-cas", runId = "run-cas")
        repository.createStep(prepared)
        val approved = prepared.copy(
            status = AgentExecutionStepStatus.APPROVED,
            updatedAtEpochMillis = 301
        )
        repository.updateStep(approved)
        val executing = approved.copy(
            status = AgentExecutionStepStatus.EXECUTING,
            updatedAtEpochMillis = 302
        )
        repository.updateStep(executing)

        val expectedEncryptedPayload = database.agentDao().getExecutionStep(executing.id)!!.encryptedPayload
        val winning = executing.copy(
            mutationBeforeImageJson = """{"resource":"task-1","status":"OPEN"}""",
            updatedAtEpochMillis = 303
        )
        val stale = executing.copy(
            mutationBeforeImageJson = """{"resource":"task-1","status":"DONE"}""",
            updatedAtEpochMillis = 304
        )

        val firstUpdate = database.agentDao().updateExecutionStepIfStatus(
            id = executing.id,
            runId = executing.runId,
            idempotencyKey = executing.idempotencyKey,
            expectedStatus = AgentExecutionStepStatus.EXECUTING.name,
            expectedEncryptedPayload = expectedEncryptedPayload,
            newStatus = winning.status.name,
            updatedAtEpochMillis = winning.updatedAtEpochMillis,
            encryptedPayload = cipher.encryptExecutionStep(winning),
            resourceIdentitySha256 = executing.resourceIdentitySha256,
            providerConfigurationFingerprintSha256 = executing.providerConfigurationFingerprintSha256,
            credentialGenerationReference = executing.credentialGenerationReference
        )
        val staleUpdate = database.agentDao().updateExecutionStepIfStatus(
            id = executing.id,
            runId = executing.runId,
            idempotencyKey = executing.idempotencyKey,
            expectedStatus = AgentExecutionStepStatus.EXECUTING.name,
            expectedEncryptedPayload = expectedEncryptedPayload,
            newStatus = stale.status.name,
            updatedAtEpochMillis = stale.updatedAtEpochMillis,
            encryptedPayload = cipher.encryptExecutionStep(stale),
            resourceIdentitySha256 = executing.resourceIdentitySha256,
            providerConfigurationFingerprintSha256 = executing.providerConfigurationFingerprintSha256,
            credentialGenerationReference = executing.credentialGenerationReference
        )

        assertEquals(1, firstUpdate)
        assertEquals(0, staleUpdate)
        assertEquals(winning, repository.getStep(executing.id))
    }

    @Test
    fun idempotencyKeyIsUniqueAcrossExecutionSteps() = runBlocking {
        val agent = agent()
        repository.createAgent(agent)
        repository.createRun(AgentRun(
            id = "run-idempotency", agentId = agent.id, prompt = "Two tool calls.",
            status = AgentRunStatus.RUNNING, createdAtEpochMillis = 200, startedAtEpochMillis = 201
        ))
        repository.createStep(executionStep().copy(runId = "run-idempotency"))
        assertThrows(android.database.sqlite.SQLiteConstraintException::class.java) {
            runBlocking {
                repository.createStep(executionStep().copy(
                    id = "step-duplicate", runId = "run-idempotency", sequence = 1, toolCallId = "call-2"
                ))
            }
        }
        Unit
    }

    @Test
    fun unownedCheckpointCannotAdvanceAfterRunBecomesTerminal() = runBlocking {
        val profile = agent()
        repository.createAgent(profile)
        val runId = "run-terminal-unowned-checkpoint"
        val running = AgentRun(
            id = runId,
            agentId = profile.id,
            prompt = "Reject stale unowned checkpoint updates.",
            status = AgentRunStatus.RUNNING,
            createdAtEpochMillis = 200,
            startedAtEpochMillis = 201
        )
        repository.createRun(running)
        val prepared = executionStep().copy(id = "terminal-unowned-step", runId = runId)
        repository.createStep(prepared)
        repository.updateRun(running.copy(
            status = AgentRunStatus.INTERRUPTED,
            result = "The run was terminalized before the stale checkpoint writer resumed.",
            finishedAtEpochMillis = 400
        ))

        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                repository.updateStep(prepared.copy(
                    status = AgentExecutionStepStatus.APPROVED,
                    updatedAtEpochMillis = 401
                ))
            }
        }
        assertEquals(AgentExecutionStepStatus.PREPARED, repository.getStep(prepared.id)!!.status)
    }

    @Test
    fun checkpointIdentityBeyondFirstPageIsVerifiedWithoutTruncation() = runBlocking {
        val profile = agent()
        repository.createAgent(profile)
        val runId = "run-identity-over-page-limit"
        repository.createRun(AgentRun(
            id = runId,
            agentId = profile.id,
            prompt = "Validate a checkpoint beyond the first page.",
            status = AgentRunStatus.RUNNING,
            createdAtEpochMillis = 200,
            startedAtEpochMillis = 201
        ))
        var target: AgentExecutionStep? = null
        repeat(AgentExecutionJournal.MAX_PAGE_SIZE + 1) { sequence ->
            val step = executionStep().copy(
                id = "identity-step-$sequence",
                runId = runId,
                sequence = sequence,
                toolCallId = "identity-call-$sequence",
                idempotencyKey = "$runId:$sequence:identity-call-$sequence"
            )
            repository.createStep(step)
            if (sequence == AgentExecutionJournal.MAX_PAGE_SIZE) target = step
        }

        assertTrue(
            "A valid checkpoint after the first page must retain its exact unique identity.",
            repository.hasUniqueStepIdentity(requireNotNull(target))
        )
        assertFalse(
            "A mismatched call identity must never pass checkpoint identity validation.",
            repository.hasUniqueStepIdentity(requireNotNull(target).copy(
                toolCallId = "different-call-identity"
            ))
        )
    }

    @Test
    fun checkpointStatusScanRejectsTamperedSqlStatus() = runBlocking {
        val profile = agent()
        repository.createAgent(profile)
        val runId = "run-tampered-checkpoint-status"
        repository.createRun(AgentRun(
            id = runId,
            agentId = profile.id,
            prompt = "Do not trust unauthenticated checkpoint status columns.",
            status = AgentRunStatus.RUNNING,
            createdAtEpochMillis = 200,
            startedAtEpochMillis = 201
        ))
        val step = executionStep().copy(
            id = "tampered-status-step",
            runId = runId,
            sequence = 0,
            toolCallId = "tampered-status-call",
            idempotencyKey = "$runId:0:tampered-status-call"
        )
        repository.createStep(step)
        database.openHelper.writableDatabase.execSQL(
            "UPDATE agent_execution_steps SET status = ? WHERE id = ?",
            arrayOf(AgentExecutionStepStatus.SUCCEEDED.name, step.id)
        )

        assertThrows(GeneralSecurityException::class.java) {
            runBlocking { repository.hasUnresolvedCheckpoint(runId) }
        }
        Unit
    }

    @Test
    fun toolCallLookupRejectsTamperedSqlIdentity() = runBlocking {
        val profile = agent()
        repository.createAgent(profile)
        val runId = "run-tampered-tool-call"
        repository.createRun(AgentRun(
            id = runId,
            agentId = profile.id,
            prompt = "Reject a SQL identity that diverges from encrypted checkpoint data.",
            status = AgentRunStatus.RUNNING,
            createdAtEpochMillis = 200,
            startedAtEpochMillis = 201
        ))
        val step = executionStep().copy(
            id = "tampered-tool-call-step",
            runId = runId,
            sequence = 0,
            toolCallId = "original-tool-call",
            idempotencyKey = "$runId:0:original-tool-call"
        )
        repository.createStep(step)
        database.openHelper.writableDatabase.execSQL(
            "UPDATE agent_execution_steps SET toolCallId = ? WHERE id = ?",
            arrayOf("tampered-tool-call", step.id)
        )

        assertThrows(GeneralSecurityException::class.java) {
            runBlocking { repository.getStepByToolCallId(runId, "tampered-tool-call") }
        }
        Unit
    }

    @Test
    fun runCheckpointQueriesIncludeTerminalRowsBeyondTheFirstPage() = runBlocking {
        val profile = agent()
        repository.createAgent(profile)
        val runId = "run-query-over-page-limit"
        repository.createRun(AgentRun(
            id = runId,
            agentId = profile.id,
            prompt = "Inspect every checkpoint without loading an unbounded list.",
            status = AgentRunStatus.RUNNING,
            createdAtEpochMillis = 200,
            startedAtEpochMillis = 201
        ))
        var target: AgentExecutionStep? = null
        repeat(AgentExecutionJournal.MAX_PAGE_SIZE + 1) { sequence ->
            val step = executionStep().copy(
                id = "query-step-$sequence",
                runId = runId,
                sequence = sequence,
                toolCallId = "query-call-$sequence",
                idempotencyKey = "$runId:$sequence:query-call-$sequence",
                status = if (sequence == AgentExecutionJournal.MAX_PAGE_SIZE)
                    AgentExecutionStepStatus.OUTCOME_CONFIRMED_FAILURE
                else AgentExecutionStepStatus.SUCCEEDED,
                retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
                effectAdapterId = if (sequence == AgentExecutionJournal.MAX_PAGE_SIZE)
                    "test.confirmed-failure.adapter"
                else null,
                effectAdapterVersion = if (sequence == AgentExecutionJournal.MAX_PAGE_SIZE) "1" else null
            )
            repository.createStep(step)
            if (sequence == AgentExecutionJournal.MAX_PAGE_SIZE) target = step
        }

        assertEquals(AgentExecutionJournal.MAX_PAGE_SIZE + 1, repository.nextStepSequence(runId))
        assertEquals(
            requireNotNull(target),
            repository.getStepByToolCallId(runId, "query-call-${AgentExecutionJournal.MAX_PAGE_SIZE}")
        )
        assertFalse(repository.hasRecoverableCheckpoint(runId))
        assertFalse(repository.hasUnresolvedCheckpoint(runId))
        assertTrue(repository.hasConfirmedExternalFailure(runId))
    }

    @Test
    fun interruptedRecoveryClassifiesCheckpointsBeyondTheFirstPage() = runBlocking {
        val profile = agent()
        repository.createAgent(profile)
        val runId = "run-recovery-over-page-limit"
        val running = AgentRun(
            id = runId,
            agentId = profile.id,
            prompt = "Recover every checkpoint in a large run.",
            status = AgentRunStatus.RUNNING,
            createdAtEpochMillis = 200,
            startedAtEpochMillis = 201
        )
        repository.createRun(running)
        repeat(AgentExecutionJournal.MAX_PAGE_SIZE + 1) { sequence ->
            repository.createStep(executionStep().copy(
                id = "large-step-$sequence",
                runId = runId,
                sequence = sequence,
                toolCallId = "large-call-$sequence",
                idempotencyKey = "$runId:$sequence:large-call-$sequence",
                status = if (sequence == AgentExecutionJournal.MAX_PAGE_SIZE)
                    AgentExecutionStepStatus.PREPARED
                else AgentExecutionStepStatus.SUCCEEDED,
                retrySafety = AgentExecutionRetrySafety.LOCAL_IDEMPOTENT
            ))
        }
        repository.updateRun(running.copy(
            status = AgentRunStatus.INTERRUPTED,
            result = "Interrupted with more checkpoints than one page.",
            finishedAtEpochMillis = 400
        ))
        repository = RoomAgentRepository(
            database.agentDao(),
            cipher,
            clock = Clock.fixed(Instant.ofEpochMilli(500), ZoneOffset.UTC)
        )
        assertTrue("A recoverable checkpoint after the first page must be discovered.", repository.hasRecoverableCheckpoint(runId))
        val lease = requireNotNull(repository.claimRunOwnership(
            runId,
            "large-recovery-owner-token-valid-length",
            500,
            60_000
        ))

        repository.recoverInterruptedStepsOwned(runId, lease, 500)

        assertEquals(
            AgentExecutionStepStatus.RECOVERY_PENDING,
            repository.getStep("large-step-${AgentExecutionJournal.MAX_PAGE_SIZE}")!!.status
        )
    }

    @Test
    fun terminalRunWithRecoverableCheckpointBeyondFirstPageCanBeReclaimed() = runBlocking {
        val profile = agent()
        repository.createAgent(profile)
        val runId = "run-reclaim-over-page-limit"
        val running = AgentRun(
            id = runId,
            agentId = profile.id,
            prompt = "Find a recoverable checkpoint beyond the first page.",
            status = AgentRunStatus.RUNNING,
            createdAtEpochMillis = 200,
            startedAtEpochMillis = 201
        )
        repository.createRun(running)
        repeat(AgentExecutionJournal.MAX_PAGE_SIZE + 1) { sequence ->
            repository.createStep(executionStep().copy(
                id = "reclaim-step-$sequence",
                runId = runId,
                sequence = sequence,
                toolCallId = "reclaim-call-$sequence",
                idempotencyKey = "$runId:$sequence:reclaim-call-$sequence",
                status = if (sequence == AgentExecutionJournal.MAX_PAGE_SIZE)
                    AgentExecutionStepStatus.EXECUTING
                else AgentExecutionStepStatus.SUCCEEDED,
                retrySafety = if (sequence == AgentExecutionJournal.MAX_PAGE_SIZE)
                    AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED
                else AgentExecutionRetrySafety.NEVER
            ))
        }
        repository.updateRun(running.copy(
            status = AgentRunStatus.INTERRUPTED,
            result = "An unresolved effect is beyond the first checkpoint page.",
            finishedAtEpochMillis = 400
        ))

        val lease = repository.claimRunOwnership(
            runId,
            "late-checkpoint-recovery-owner-valid",
            500,
            60_000
        )

        assertNotNull("Recovery must scan beyond the first page before refusing a lease.", lease)
        val recoveryRepository = RoomAgentRepository(
            database.agentDao(),
            cipher,
            clock = Clock.fixed(Instant.ofEpochMilli(500), ZoneOffset.UTC)
        )
        recoveryRepository.recoverInterruptedStepsOwned(runId, requireNotNull(lease), 500)
        assertEquals(
            AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            repository.getStep("reclaim-step-${AgentExecutionJournal.MAX_PAGE_SIZE}")!!.status
        )
    }

    private fun executionStep() = AgentExecutionStep(
        id = "step-1",
        runId = "run-steps",
        sequence = 0,
        toolCallId = "call-1",
        idempotencyKey = "run-steps:0:call-1",
        toolName = "vault.note.update",
        argumentsJson = """{"relative_path":"private.md","content":"secret body"}""",
        status = AgentExecutionStepStatus.PREPARED,
        createdAtEpochMillis = 300,
        updatedAtEpochMillis = 300,
        resourceIdentitySha256 = "a".repeat(64),
        providerConfigurationFingerprintSha256 = "c".repeat(64),
        credentialGenerationReference = "11111111-1111-4111-8111-111111111111"
    )

    private fun agent() = AgentProfile(
        id = "agent-1",
        name = "Private research agent",
        role = "Research analyst",
        instructions = "Use private operating instructions.",
        createdAtEpochMillis = 100,
        updatedAtEpochMillis = 100
    )

    private fun completedRun() = AgentRun(
        id = "run-1",
        agentId = "agent-1",
        prompt = "A private task prompt.",
        status = AgentRunStatus.COMPLETED,
        result = "A private result.",
        createdAtEpochMillis = 200,
        startedAtEpochMillis = 201,
        finishedAtEpochMillis = 202
    )
    @Test
    fun mutationBeforeImageIsEncryptedAndSurvivesCheckpointTransitions() = runBlocking {
        val agent = agent()
        repository.createAgent(agent)
        repository.createRun(AgentRun(
            id = "run-before-image", agentId = agent.id, prompt = "Update task status.",
            status = AgentRunStatus.RUNNING, createdAtEpochMillis = 200, startedAtEpochMillis = 201
        ))
        val prepared = executionStep().copy(id = "step-before-image", runId = "run-before-image")
        repository.createStep(prepared)
        val approved = prepared.copy(status = AgentExecutionStepStatus.APPROVED, updatedAtEpochMillis = 301)
        repository.updateStep(approved)
        val executing = approved.copy(status = AgentExecutionStepStatus.EXECUTING, updatedAtEpochMillis = 302)
        repository.updateStep(executing)
        val beforeImage = """{"resource_type":"project_task","resource_id":"task-1","status":"OPEN"}"""
        repository.recordMutationBeforeImage(prepared.id, beforeImage, 303)

        val stored = database.agentDao().getExecutionStep(prepared.id)!!
        assertFalse(stored.encryptedPayload.contains(beforeImage))
        val recorded = repository.getStep(prepared.id)!!
        assertEquals(beforeImage, recorded.mutationBeforeImageJson)

        val succeeded = recorded.copy(
            status = AgentExecutionStepStatus.SUCCEEDED,
            resultJson = """{"status":"SUCCESS"}""",
            updatedAtEpochMillis = 304
        )
        repository.updateStep(succeeded)
        assertEquals(succeeded, repository.getStep(prepared.id))
    }

    @Test
    fun competingWorkersCannotClaimTheSameRun() = runBlocking {
        val agent = agent()
        repository.createAgent(agent)
        repository.createRun(AgentRun(
            id = "run-claim-race", agentId = agent.id, prompt = "Competing workers.",
            status = AgentRunStatus.RUNNING, createdAtEpochMillis = 200, startedAtEpochMillis = 201
        ))
        val first = async(Dispatchers.IO) {
            repository.claimRunOwnership("run-claim-race", "worker-token-000000000000000000000001", 1_000, 10_000)
        }
        val second = async(Dispatchers.IO) {
            repository.claimRunOwnership("run-claim-race", "worker-token-000000000000000000000002", 1_000, 10_000)
        }
        val results = listOf(first.await(), second.await())
        assertEquals(1, results.count { it != null })
        assertEquals(1L, database.agentDao().getRunOwnership("run-claim-race")!!.fencingGeneration)
    }

    @Test
    fun expiredLeaseCanBeTakenOverAndOldFencingGenerationCannotWrite() = runBlocking {
        val agent = agent()
        repository.createAgent(agent)
        repository.createRun(AgentRun(
            id = "run-takeover", agentId = agent.id, prompt = "Take over after expiry.",
            status = AgentRunStatus.RUNNING, createdAtEpochMillis = 200, startedAtEpochMillis = 201
        ))
        val oldOwner = repository.claimRunOwnership(
            "run-takeover", "worker-token-000000000000000000000003", 1_000, 1_000
        )!!
        val step = executionStep().copy(id = "step-fenced", runId = "run-takeover")
        repository.createStepOwned(step, oldOwner, 1_100)

        val newOwner = repository.claimRunOwnership(
            "run-takeover", "worker-token-000000000000000000000004", 2_000, 5_000
        )!!
        assertEquals(oldOwner.fencingGeneration + 1, newOwner.fencingGeneration)
        assertFalse(repository.isCurrentRunOwner(oldOwner, 2_000))
        assertEquals(true, repository.isCurrentRunOwner(newOwner, 2_000))

        val approved = step.copy(status = AgentExecutionStepStatus.APPROVED, updatedAtEpochMillis = 1_101)
        assertThrows(IllegalStateException::class.java) {
            runBlocking { repository.updateStepOwned(approved, oldOwner, 2_001) }
        }
        repository.updateStepOwned(approved, newOwner, 2_001)
        assertEquals(approved, repository.getStep(step.id))
    }

    @Test
    fun expiredLeaseCannotBeRenewedAndReleasedGenerationIsNeverReused() = runBlocking {
        val agent = agent()
        repository.createAgent(agent)
        repository.createRun(AgentRun(
            id = "run-renew", agentId = agent.id, prompt = "Lease lifecycle.",
            status = AgentRunStatus.RUNNING, createdAtEpochMillis = 200, startedAtEpochMillis = 201
        ))
        val first = repository.claimRunOwnership(
            "run-renew", "worker-token-000000000000000000000005", 1_000, 2_000
        )!!
        val renewed = repository.renewRunOwnership(first, 2_000, 2_000)!!
        assertEquals(4_000L, renewed.expiresAtEpochMillis)
        assertEquals(false, repository.renewRunOwnership(first, 2_001, 2_000) != null)
        assertEquals(true, repository.releaseRunOwnership(renewed, 2_100))
        val next = repository.claimRunOwnership(
            "run-renew", "worker-token-000000000000000000000006", 2_101, 2_000
        )!!
        assertEquals(first.fencingGeneration + 1, next.fencingGeneration)
    }

    @Test
    fun expiredOwnershipListingIsBoundedAndDoesNotExposeBearerTokens() = runBlocking {
        val agent = agent()
        repository.createAgent(agent)
        repository.createRun(AgentRun(
            id = "run-expired-list", agentId = agent.id, prompt = "Find abandoned ownership.",
            status = AgentRunStatus.RUNNING, createdAtEpochMillis = 200, startedAtEpochMillis = 201
        ))
        val token = "worker-token-000000000000000000000007"
        repository.claimRunOwnership("run-expired-list", token, 1_000, 1_000)
        val expired = repository.listExpiredRunOwnership(2_000, 10)
        assertEquals("run-expired-list", expired.single().runId)
        assertFalse(database.agentDao().getRunOwnership("run-expired-list")!!.ownerTokenHash == token)
        assertEquals(64, database.agentDao().getRunOwnership("run-expired-list")!!.ownerTokenHash!!.length)
    }


    @Test
    fun confirmedExternalOutcomeRequiresEncryptedIdentityBoundReceipt() = runBlocking {
        val agent = agent()
        repository.createAgent(agent)
        repository.createRun(AgentRun(
            id = "run-reconcile", agentId = agent.id, prompt = "Verify external effect.",
            status = AgentRunStatus.RUNNING, createdAtEpochMillis = 200, startedAtEpochMillis = 201
        ))
        val prepared = executionStep().copy(
            id = "step-reconcile",
            runId = "run-reconcile",
            retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            effectAdapterId = "test.provider.adapter",
            effectAdapterVersion = "test-adapter-v1"
        )
        repository.createStep(prepared)
        val approved = prepared.copy(status = AgentExecutionStepStatus.APPROVED, updatedAtEpochMillis = 301)
        repository.updateStep(approved)
        val executing = approved.copy(status = AgentExecutionStepStatus.EXECUTING, updatedAtEpochMillis = 302)
        repository.updateStep(executing)
        val unknown = executing.copy(
            status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            failureReason = "Provider response was lost.",
            updatedAtEpochMillis = 303
        )
        repository.updateStep(unknown)
        val cancelledRun = repository.getRun("run-reconcile")!!.copy(
            status = AgentRunStatus.CANCELLED,
            result = "Cancelled while the external outcome remained unknown.",
            finishedAtEpochMillis = 304
        )
        repository.updateRun(cancelledRun)
        val lease = repository.claimRunOwnership(
            "run-reconcile", "worker-token-000000000000000000000008", 400, 5_000
        )!!
        val renewedLease = repository.renewRunOwnership(lease, 401, 5_000)!!

        val confirmed = unknown.copy(
            status = AgentExecutionStepStatus.OUTCOME_CONFIRMED_SUCCESS,
            resultJson = """{"reconciliation":"confirmed"}""",
            failureReason = null,
            updatedAtEpochMillis = 404
        )
        assertThrows(IllegalStateException::class.java) {
            runBlocking { repository.updateStepOwned(confirmed, lease, 401) }
        }

        val receiptJson = """{"provider_receipt":"opaque-transaction-123"}"""
        val receipt = AgentEffectReconciliationReceipt(
            runId = "run-reconcile",
            stepId = "step-reconcile",
            callId = prepared.toolCallId,
            idempotencyKey = prepared.idempotencyKey,
            adapterId = "test.provider.adapter",
            adapterVersion = "test-adapter-v1",
            outcome = AgentEffectReconciliationOutcome.CONFIRMED_SUCCESS,
            observedAtEpochMillis = 402,
            receiptPayloadJson = receiptJson,
            requestFingerprintSha256 = MessageDigest.getInstance("SHA-256")
                .digest(prepared.argumentsJson.toByteArray())
                .joinToString("") { "%02x".format(it) },
            resourceIdentitySha256 = prepared.resourceIdentitySha256,
            providerConfigurationFingerprintSha256 = prepared.providerConfigurationFingerprintSha256,
            credentialGenerationReference = prepared.credentialGenerationReference
        )
        repository.persistReconciliationReceipt(receipt, renewedLease, 402)
        repository.persistReconciliationReceipt(receipt, renewedLease, 403)

        val stored = database.agentDao().getEffectReconciliationReceipt(prepared.idempotencyKey)!!
        assertFalse(stored.encryptedPayload.contains(receiptJson))
        assertEquals(receipt, repository.getReconciliationReceipt(prepared.idempotencyKey))
        database.openHelper.writableDatabase.execSQL(
            "UPDATE agent_effect_reconciliation_receipts SET adapterVersion = 'tampered' WHERE observationId = ?",
            arrayOf(receipt.observationId)
        )
        assertThrows(IllegalStateException::class.java) {
            runBlocking { repository.updateStepOwned(confirmed, renewedLease, 404) }
        }
        database.openHelper.writableDatabase.execSQL(
            "UPDATE agent_effect_reconciliation_receipts SET adapterVersion = ? WHERE observationId = ?",
            arrayOf(receipt.adapterVersion, receipt.observationId)
        )
        database.openHelper.writableDatabase.execSQL(
            "UPDATE agent_effect_reconciliation_receipts SET resourceIdentitySha256 = ? WHERE observationId = ?",
            arrayOf("f".repeat(64), receipt.observationId)
        )
        assertThrows(IllegalStateException::class.java) {
            runBlocking { repository.updateStepOwned(confirmed, lease, 404) }
        }
        database.openHelper.writableDatabase.execSQL(
            "UPDATE agent_effect_reconciliation_receipts SET resourceIdentitySha256 = ? WHERE observationId = ?",
            arrayOf(receipt.resourceIdentitySha256, receipt.observationId)
        )
        database.openHelper.writableDatabase.execSQL(
            "UPDATE agent_effect_reconciliation_receipts SET providerConfigurationFingerprintSha256 = ? WHERE observationId = ?",
            arrayOf("d".repeat(64), receipt.observationId)
        )
        assertThrows(IllegalStateException::class.java) {
            runBlocking { repository.updateStepOwned(confirmed, lease, 404) }
        }
        database.openHelper.writableDatabase.execSQL(
            "UPDATE agent_effect_reconciliation_receipts SET providerConfigurationFingerprintSha256 = ? WHERE observationId = ?",
            arrayOf(receipt.providerConfigurationFingerprintSha256, receipt.observationId)
        )
        database.openHelper.writableDatabase.execSQL(
            "UPDATE agent_effect_reconciliation_receipts SET credentialGenerationReference = ? WHERE observationId = ?",
            arrayOf("22222222-2222-4222-8222-222222222222", receipt.observationId)
        )
        assertThrows(IllegalStateException::class.java) {
            runBlocking { repository.updateStepOwned(confirmed, lease, 404) }
        }
        database.openHelper.writableDatabase.execSQL(
            "UPDATE agent_effect_reconciliation_receipts SET credentialGenerationReference = ? WHERE observationId = ?",
            arrayOf(receipt.credentialGenerationReference, receipt.observationId)
        )
        repository.updateStepOwned(confirmed, renewedLease, 404)
        assertEquals(AgentExecutionStepStatus.OUTCOME_CONFIRMED_SUCCESS, repository.getStep(prepared.id)!!.status)
        assertEquals("test.provider.adapter", repository.getStep(prepared.id)!!.effectAdapterId)
    }

    @Test
    fun reconciliationReceiptRejectsCallIdentityMismatchAndMetadataTampering() = runBlocking {
        val agent = agent()
        repository.createAgent(agent)
        repository.createRun(AgentRun(
            id = "run-reconcile-tamper", agentId = agent.id, prompt = "Verify receipt identity.",
            status = AgentRunStatus.RUNNING, createdAtEpochMillis = 200, startedAtEpochMillis = 201
        ))
        val prepared = executionStep().copy(
            id = "step-reconcile-tamper",
            runId = "run-reconcile-tamper",
            retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            effectAdapterId = "test.provider.adapter",
            effectAdapterVersion = "test-adapter-v1"
        )
        repository.createStep(prepared)
        val approved = prepared.copy(status = AgentExecutionStepStatus.APPROVED, updatedAtEpochMillis = 301)
        repository.updateStep(approved)
        val executing = approved.copy(status = AgentExecutionStepStatus.EXECUTING, updatedAtEpochMillis = 302)
        repository.updateStep(executing)
        val unknown = executing.copy(status = AgentExecutionStepStatus.OUTCOME_UNKNOWN, failureReason = "Unknown.", updatedAtEpochMillis = 303)
        repository.updateStep(unknown)
        val lease = repository.claimRunOwnership(
            "run-reconcile-tamper", "worker-token-000000000000000000000009", 400, 5_000
        )!!
        val wrongIdentity = AgentEffectReconciliationReceipt(
            runId = "run-reconcile-tamper",
            stepId = "step-reconcile-tamper",
            callId = "different-call",
            idempotencyKey = prepared.idempotencyKey,
            adapterId = "test.provider.adapter",
            adapterVersion = "test-adapter-v1",
            outcome = AgentEffectReconciliationOutcome.CONFIRMED_SUCCESS,
            observedAtEpochMillis = 402,
            receiptPayloadJson = """{"receipt":"private"}""",
            requestFingerprintSha256 = MessageDigest.getInstance("SHA-256")
                .digest(prepared.argumentsJson.toByteArray())
                .joinToString("") { "%02x".format(it) },
            resourceIdentitySha256 = prepared.resourceIdentitySha256,
            providerConfigurationFingerprintSha256 = prepared.providerConfigurationFingerprintSha256,
            credentialGenerationReference = prepared.credentialGenerationReference
        )
        assertThrows(IllegalStateException::class.java) {
            runBlocking { repository.persistReconciliationReceipt(wrongIdentity, lease, 402) }
        }
        val receipt = wrongIdentity.copy(callId = prepared.toolCallId)
        repository.persistReconciliationReceipt(receipt, lease, 402)
        database.openHelper.writableDatabase.execSQL(
            "UPDATE agent_effect_reconciliation_receipts SET outcome = ? WHERE idempotencyKey = ?",
            arrayOf(AgentEffectReconciliationOutcome.CONFIRMED_FAILURE.name, prepared.idempotencyKey)
        )
        assertThrows(GeneralSecurityException::class.java) {
            runBlocking { repository.getReconciliationReceipt(prepared.idempotencyKey) }
        }

        // A later observation is independently encrypted and may coexist with the
        // first observation for the same idempotency key.
        val laterObservation = receipt.copy(
            observationId = java.util.UUID.randomUUID().toString(),
            outcome = AgentEffectReconciliationOutcome.OUTCOME_UNKNOWN,
            observedAtEpochMillis = 403,
            receiptPayloadJson = null,
            reason = "Provider has not converged."
        )
        repository.persistReconciliationReceipt(laterObservation, lease, 403)
        database.openHelper.writableDatabase.execSQL(
            "UPDATE agent_effect_reconciliation_receipts SET observationId = 'tampered-observation' WHERE idempotencyKey = ? AND observedAtEpochMillis = 403",
            arrayOf(prepared.idempotencyKey)
        )
        assertThrows(GeneralSecurityException::class.java) {
            runBlocking { repository.getReconciliationReceipt(prepared.idempotencyKey) }
        }
        Unit
    }


    @Test
    fun leaseHeartbeatRejectsClockRollbackAndDoesNotExtendFromEarlierTime() = runBlocking {
        val agent = agent()
        repository.createAgent(agent)
        repository.createRun(AgentRun(
            id = "run-clock", agentId = agent.id, prompt = "Clock monotonicity.",
            status = AgentRunStatus.RUNNING, createdAtEpochMillis = 200, startedAtEpochMillis = 201
        ))
        val lease = repository.claimRunOwnership(
            "run-clock", "worker-token-000000000000000000000012", 5_000, 2_000
        )!!
        assertEquals(null, repository.renewRunOwnership(lease, 4_999, 2_000))
        assertFalse(repository.isCurrentRunOwner(lease, 4_999))
        assertTrue(repository.isCurrentRunOwner(lease, 5_000))
        val renewed = repository.renewRunOwnership(lease, 5_001, 2_000)
        assertEquals(7_001L, renewed!!.expiresAtEpochMillis)
    }

}
