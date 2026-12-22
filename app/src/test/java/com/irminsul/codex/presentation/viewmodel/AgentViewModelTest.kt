package com.irminsul.codex.presentation.viewmodel

import com.irminsul.codex.domain.agent.AgentProfile
import com.irminsul.codex.domain.agent.AgentExecutionJournal
import com.irminsul.codex.domain.agent.AgentExecutionStep
import com.irminsul.codex.domain.agent.AgentExecutionStepStatus
import com.irminsul.codex.domain.agent.AgentRepository
import com.irminsul.codex.domain.agent.AgentRun
import com.irminsul.codex.domain.agent.AgentRunStatus
import com.irminsul.codex.domain.assistant.AssistantConversationMessage
import com.irminsul.codex.domain.assistant.AssistantConversationResult
import com.irminsul.codex.domain.assistant.AssistantConversationService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class AgentViewModelTest {
    @get:Rule val mainDispatcherRule = AgentMainDispatcherRule()

    @Test
    fun createsAndUpdatesAgentProfiles() = runTest {
        val repository = FakeAgentRepository()
        val viewModel = AgentViewModel(repository, successfulService())
        advanceUntilIdle()

        viewModel.createAgent("Research", "Researcher", "Use cited sources.")
        advanceUntilIdle()
        assertEquals("Research", viewModel.uiState.value.agents.single().name)

        val agent = viewModel.uiState.value.agents.single()
        viewModel.updateAgent(agent, "Research lead", "Analyst", "Separate facts from inference.", false)
        advanceUntilIdle()
        assertEquals("Research lead", viewModel.uiState.value.agents.single().name)
        assertFalse(viewModel.uiState.value.agents.single().enabled)
    }

    @Test
    fun runUsesConfiguredAssistantWithoutAttachingLocalMemoryAndPersistsResult() = runTest {
        val repository = FakeAgentRepository()
        var capturedPrompt = ""
        var memoryWasIncluded: Boolean? = null
        val service = AssistantConversationService { messages, includeMemory ->
            capturedPrompt = (messages.last() as AssistantConversationMessage.User).text
            memoryWasIncluded = includeMemory
            AssistantConversationResult.Success(
                listOf(AssistantConversationMessage.Assistant("A verified summary."))
            )
        }
        val viewModel = AgentViewModel(repository, service)
        advanceUntilIdle()
        viewModel.createAgent("Research", "Researcher", "Cite evidence.")
        advanceUntilIdle()

        viewModel.runAgent(viewModel.uiState.value.agents.single(), "Compare two approaches.")
        advanceUntilIdle()

        val run = viewModel.uiState.value.runs.single()
        assertEquals(AgentRunStatus.COMPLETED, run.status)
        assertEquals("A verified summary.", run.result)
        assertTrue(capturedPrompt.contains("Cite evidence."))
        assertTrue(capturedPrompt.contains("Compare two approaches."))
        assertEquals(false, memoryWasIncluded)
        assertFalse(viewModel.uiState.value.isSaving)
    }

    @Test
    fun agentCanExplicitlyEnableLocalMemoryForToolCalling() = runTest {
        val repository = FakeAgentRepository()
        var memoryWasIncluded: Boolean? = null
        val service = AssistantConversationService { _, includeMemory ->
            memoryWasIncluded = includeMemory
            AssistantConversationResult.Success(
                listOf(AssistantConversationMessage.Assistant("Used the approved local search tool."))
            )
        }
        val viewModel = AgentViewModel(repository, service)
        advanceUntilIdle()
        viewModel.createAgent("Research", "Researcher", "Use local evidence when allowed.")
        advanceUntilIdle()

        viewModel.runAgent(
            viewModel.uiState.value.agents.single(),
            "Find my earlier notes.",
            includeRelevantLocalMemory = true
        )
        advanceUntilIdle()

        assertEquals(true, memoryWasIncluded)
        assertEquals(AgentRunStatus.COMPLETED, viewModel.uiState.value.runs.single().status)
    }

    @Test
    fun loadsBoundedRunStepDiagnosticsWithoutExposingToolPayloads() = runTest {
        val repository = FakeAgentRepository()
        val viewModel = AgentViewModel(repository, successfulService())
        advanceUntilIdle()
        repository.createStep(
            AgentExecutionStep(
                id = "step-1",
                runId = "run-diagnostics",
                sequence = 0,
                toolCallId = "call-1",
                idempotencyKey = "key-1",
                toolName = "project.task.update_status",
                argumentsJson = """{"task_id":"private-task"}""",
                status = AgentExecutionStepStatus.SUCCEEDED,
                resultJson = """{"status":"SUCCESS"}""",
                createdAtEpochMillis = 10,
                updatedAtEpochMillis = 20,
                mutationBeforeImageJson = """{"encrypted-at-rest":"payload"}"""
            )
        )

        viewModel.loadRunSteps("run-diagnostics")
        advanceUntilIdle()

        val step = viewModel.uiState.value.stepsByRun.getValue("run-diagnostics").single()
        assertEquals("project.task.update_status", step.toolName)
        assertEquals(AgentExecutionStepStatus.SUCCEEDED, step.status)
        assertTrue(step.mutationBeforeImageJson != null)
        assertEquals(null, viewModel.uiState.value.loadingStepsForRun)
        assertTrue(viewModel.uiState.value.stepHistoryErrors.isEmpty())
    }

    @Test
    fun disabledAgentCannotStartRun() = runTest {
        val repository = FakeAgentRepository()
        val viewModel = AgentViewModel(repository, successfulService())
        advanceUntilIdle()
        viewModel.createAgent("Paused", "Analyst", "Do not run.", )
        advanceUntilIdle()
        val agent = viewModel.uiState.value.agents.single().copy(enabled = false)

        viewModel.runAgent(agent, "Do work")
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.runs.isEmpty())
    }

    @Test
    fun providerFailureIsRecordedAsFailedRun() = runTest {
        val repository = FakeAgentRepository()
        val service = AssistantConversationService { _, _ ->
            AssistantConversationResult.Failure("Provider unavailable.")
        }
        val viewModel = AgentViewModel(repository, service)
        advanceUntilIdle()
        viewModel.createAgent("Analyst", "Analyst", "Be precise.")
        advanceUntilIdle()

        viewModel.runAgent(viewModel.uiState.value.agents.single(), "Analyze this.")
        advanceUntilIdle()

        assertEquals(AgentRunStatus.FAILED, viewModel.uiState.value.runs.single().status)
        assertEquals("Provider unavailable.", viewModel.uiState.value.runs.single().result)
    }

    @Test
    fun deletingAgentAlsoDeletesItsRunHistory() = runTest {
        val repository = FakeAgentRepository()
        val viewModel = AgentViewModel(repository, successfulService())
        advanceUntilIdle()
        viewModel.createAgent("Analyst", "Analyst", "Be precise.")
        advanceUntilIdle()
        val agent = viewModel.uiState.value.agents.single()
        viewModel.runAgent(agent, "Analyze this.")
        advanceUntilIdle()

        viewModel.deleteAgent(agent)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.agents.isEmpty())
        assertTrue(viewModel.uiState.value.runs.isEmpty())
    }


    @Test
    fun interruptedRunIsMarkedFailedWhenWorkspaceReopens() = runTest {
        val repository = FakeAgentRepository()
        val agent = AgentProfile("agent-recovery", "Recovery", "Operator", "Recover work.",
            createdAtEpochMillis = 100, updatedAtEpochMillis = 100)
        repository.createAgent(agent)
        repository.createRun(AgentRun("run-recovery", agent.id, "Resume this task.",
            AgentRunStatus.RUNNING, createdAtEpochMillis = 200, startedAtEpochMillis = 201))

        val viewModel = AgentViewModel(repository, successfulService())
        advanceUntilIdle()

        val recovered = viewModel.uiState.value.runs.single()
        assertEquals(AgentRunStatus.FAILED, recovered.status)
        assertTrue(recovered.result!!.contains("interrupted"))
    }

    private fun successfulService() = AssistantConversationService { _, _ ->
        AssistantConversationResult.Success(listOf(AssistantConversationMessage.Assistant("Done.")))
    }

    private class FakeAgentRepository : AgentRepository, AgentExecutionJournal {
        private val agents = linkedMapOf<String, AgentProfile>()
        private val runs = linkedMapOf<String, AgentRun>()
        private val steps = linkedMapOf<String, AgentExecutionStep>()
        override suspend fun createAgent(agent: AgentProfile) { agents[agent.id] = agent }
        override suspend fun updateAgent(agent: AgentProfile) { agents[agent.id] = agent }
        override suspend fun getAgent(id: String) = agents[id]
        override suspend fun listAgents(limit: Int) = agents.values.take(limit)
        override suspend fun deleteAgent(id: String) {
            agents.remove(id)
            runs.values.filter { it.agentId == id }.map { it.id }.forEach(runs::remove)
        }
        override suspend fun createRun(run: AgentRun) { runs[run.id] = run }
        override suspend fun updateRun(run: AgentRun) { runs[run.id] = run }
        override suspend fun listRuns(agentId: String?, limit: Int) =
            runs.values.filter { agentId == null || it.agentId == agentId }.sortedByDescending { it.createdAtEpochMillis }.take(limit)
        override suspend fun createStep(step: AgentExecutionStep) { steps[step.id] = step }
        override suspend fun updateStep(step: AgentExecutionStep) { steps[step.id] = step }
        override suspend fun getStep(id: String) = steps[id]
        override suspend fun listSteps(runId: String, limit: Int) =
            steps.values.filter { it.runId == runId }.sortedBy { it.sequence }.take(limit)
        override suspend fun recoverInterruptedSteps(runId: String, recoveredAtEpochMillis: Long) = Unit
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class AgentMainDispatcherRule : TestWatcher() {
    private val dispatcher = StandardTestDispatcher()
    override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
    override fun finished(description: Description) { Dispatchers.resetMain() }
}
