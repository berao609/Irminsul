package com.irminsul.codex.integration.agent

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.irminsul.codex.data.memory.IrminsulDatabase
import com.irminsul.codex.domain.agent.AgentProfile
import com.irminsul.codex.domain.agent.AgentRun
import com.irminsul.codex.domain.agent.AgentRunStatus
import com.irminsul.codex.domain.agent.AgentExecutionStep
import com.irminsul.codex.domain.agent.AgentExecutionStepStatus
import com.irminsul.codex.integration.security.AgentCipher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.security.GeneralSecurityException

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
    fun deletingAgentCascadesItsRunHistory() = runBlocking {
        val agent = agent()
        repository.createAgent(agent)
        repository.createRun(completedRun())
        repository.createRun(AgentRun(
            id = "run-delete", agentId = agent.id, prompt = "Delete history too.",
            status = AgentRunStatus.RUNNING, createdAtEpochMillis = 300, startedAtEpochMillis = 301
        ))
        repository.createStep(executionStep().copy(id = "step-delete", runId = "run-delete"))

        repository.deleteAgent(agent.id)

        assertNull(repository.getAgent(agent.id))
        assertEquals(emptyList<AgentRun>(), repository.listRuns())
        assertEquals(emptyList<AgentExecutionStep>(), repository.listSteps("run-delete"))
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

        repository.recoverInterruptedSteps("run-recovery", 400)

        val recovered = repository.listSteps("run-recovery")
        assertEquals(AgentExecutionStepStatus.CANCELLED, recovered[0].status)
        assertEquals(AgentExecutionStepStatus.CANCELLED, recovered[1].status)
        assertEquals(AgentExecutionStepStatus.OUTCOME_UNKNOWN, recovered[2].status)
        assertFalse(recovered[2].failureReason.isNullOrBlank())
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
            encryptedPayload = cipher.encryptExecutionStep(winning)
        )
        val staleUpdate = database.agentDao().updateExecutionStepIfStatus(
            id = executing.id,
            runId = executing.runId,
            idempotencyKey = executing.idempotencyKey,
            expectedStatus = AgentExecutionStepStatus.EXECUTING.name,
            expectedEncryptedPayload = expectedEncryptedPayload,
            newStatus = stale.status.name,
            updatedAtEpochMillis = stale.updatedAtEpochMillis,
            encryptedPayload = cipher.encryptExecutionStep(stale)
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
        updatedAtEpochMillis = 300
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
}
