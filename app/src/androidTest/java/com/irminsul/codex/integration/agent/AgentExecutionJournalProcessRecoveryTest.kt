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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import com.irminsul.codex.integration.security.AgentCipher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Reopens a file-backed database through fresh repository instances to exercise the
 * same durable recovery boundary used after Android process recreation. The test
 * deliberately never replays the side effect represented by EXECUTING.
 */
@RunWith(AndroidJUnit4::class)
class AgentExecutionJournalProcessRecoveryTest {
    @Test fun reopenedRepositoryClassifiesPreparedAndInFlightStepsWithoutReplay() = runBlocking {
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
            firstRepository.createStep(AgentExecutionStep(
                id = "step-executing",
                runId = "run-process",
                sequence = 1,
                toolCallId = "call-executing",
                idempotencyKey = "run-process:1:call-executing",
                toolName = "project.create",
                argumentsJson = """{"name":"uncertain"}""",
                status = AgentExecutionStepStatus.EXECUTING,
                createdAtEpochMillis = now + 3,
                updatedAtEpochMillis = now + 3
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
            assertEquals(AgentRunStatus.FAILED, state.runs.single { it.id == "run-process" }.status)

            val recovered = reopenedRepository.listSteps("run-process")
            assertEquals(
                listOf(AgentExecutionStepStatus.CANCELLED, AgentExecutionStepStatus.OUTCOME_UNKNOWN),
                recovered.map { it.status }
            )
            assertEquals("call-executing", recovered[1].toolCallId)
            assertEquals(true, recovered[1].failureReason.orEmpty().contains("interrupted"))
            assertEquals("Uncertain side effects must never be replayed during startup recovery.", 0, providerCalls)
        } finally {
            reopenedDatabase.close()
            context.deleteDatabase(databaseName)
        }
    }
}
