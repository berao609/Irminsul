package com.irminsul.codex.presentation.viewmodel

import com.irminsul.codex.domain.agent.AgentProfile
import com.irminsul.codex.domain.agent.AgentExecutionJournal
import com.irminsul.codex.domain.agent.AgentExecutionStep
import com.irminsul.codex.domain.agent.AgentExecutionStepStatus
import com.irminsul.codex.domain.agent.AgentRepository
import com.irminsul.codex.domain.agent.AgentRun
import com.irminsul.codex.domain.agent.AgentRunStatus
import com.irminsul.codex.domain.agent.AgentRunLease
import com.irminsul.codex.domain.agent.AgentRunOwnershipRepository
import com.irminsul.codex.domain.agent.ExpiredAgentRunOwnership
import com.irminsul.codex.domain.assistant.AssistantConversationMessage
import com.irminsul.codex.domain.assistant.AssistantConversationResult
import com.irminsul.codex.domain.assistant.AssistantConversationService
import kotlinx.coroutines.CancellationException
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
    fun orphanQueuedRunIsRecoveredOnlyThroughOwnerBoundFinalization() = runTest {
        val repository = FakeAgentRepository()
        val agent = AgentProfile(
            id = "agent-queued-recovery",
            name = "Queued recovery",
            role = "Researcher",
            instructions = "Recover only under a current owner lease.",
            createdAtEpochMillis = 100L,
            updatedAtEpochMillis = 100L
        )
        repository.createAgent(agent)
        repository.createRun(
            AgentRun(
                id = "queued-run-recovery",
                agentId = agent.id,
                prompt = "A queued task from the previous process.",
                status = AgentRunStatus.QUEUED,
                createdAtEpochMillis = 200L
            )
        )

        val viewModel = AgentViewModel(repository, successfulService())
        advanceUntilIdle()

        assertEquals(AgentRunStatus.INTERRUPTED, viewModel.uiState.value.runs.single().status)
        assertEquals(1, repository.ownedRunUpdateCount)
    }

    @Test
    fun refreshFinalizesAndReleasesUsingTheLatestRecoveryLeaseHeartbeat() = runTest {
        val repository = FakeAgentRepository().apply {
            recoveryLeaseAdvanceMillis = 5_000L
        }
        val agent = AgentProfile(
            id = "agent-renewed-recovery",
            name = "Renewed recovery",
            role = "Researcher",
            instructions = "Recover under a current owner lease.",
            createdAtEpochMillis = 100L,
            updatedAtEpochMillis = 100L
        )
        repository.createAgent(agent)
        repository.createRun(
            AgentRun(
                id = "running-renewed-recovery",
                agentId = agent.id,
                prompt = "Recover the abandoned run.",
                status = AgentRunStatus.RUNNING,
                createdAtEpochMillis = 200L,
                startedAtEpochMillis = 201L
            )
        )

        val viewModel = AgentViewModel(repository, successfulService())
        advanceUntilIdle()

        assertEquals(AgentRunStatus.INTERRUPTED, viewModel.uiState.value.runs.single().status)
        assertEquals(null, viewModel.uiState.value.error)
        assertEquals(1, repository.ownedRunUpdateCount)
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
        assertEquals("The fallback lifecycle must owner-fence RUNNING and terminal transitions.", 2, repository.ownedRunUpdateCount)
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
        assertTrue(step.hasMutationBeforeImage)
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
    fun cancellationDuringFallbackRecoveryIsNotSwallowed() = runTest {
        val repository = FakeAgentRepository().apply {
            recoveryFailure = CancellationException("Recovery was cancelled.")
        }
        val service = AssistantConversationService { _, _ ->
            throw IllegalStateException("The conversation could not be finalized.")
        }
        val viewModel = AgentViewModel(repository, service)
        advanceUntilIdle()
        viewModel.createAgent("Analyst", "Analyst", "Be precise.")
        advanceUntilIdle()

        viewModel.runAgent(viewModel.uiState.value.agents.single(), "Analyze this.")
        advanceUntilIdle()

        assertEquals(1, repository.recoveryAttemptCount)
        assertEquals(AgentRunStatus.QUEUED, repository.listRuns(limit = 1).single().status)
        assertEquals(null, viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.isSaving)
    }

    @Test
    fun cancellationWhileResolvingRecoveredStepStillClearsSavingState() = runTest {
        val repository = FakeAgentRepository().apply {
            getStepFailure = CancellationException("Step lookup was cancelled.")
        }
        val viewModel = AgentViewModel(repository, successfulService())
        advanceUntilIdle()

        viewModel.resumeRecoveredStep("step-cancelled")
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isSaving)
        assertEquals(null, viewModel.uiState.value.error)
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
    fun interruptedRunIsMarkedInterruptedWhenWorkspaceReopens() = runTest {
        val repository = FakeAgentRepository()
        val agent = AgentProfile("agent-recovery", "Recovery", "Operator", "Recover work.",
            createdAtEpochMillis = 100, updatedAtEpochMillis = 100)
        repository.createAgent(agent)
        repository.createRun(AgentRun("run-recovery", agent.id, "Resume this task.",
            AgentRunStatus.RUNNING, createdAtEpochMillis = 200, startedAtEpochMillis = 201))

        val viewModel = AgentViewModel(repository, successfulService())
        advanceUntilIdle()

        val recovered = viewModel.uiState.value.runs.single()
        assertEquals(AgentRunStatus.INTERRUPTED, recovered.status)
        assertTrue(recovered.result!!.contains("interrupted"))
    }

    private fun successfulService() = AssistantConversationService { _, _ ->
        AssistantConversationResult.Success(listOf(AssistantConversationMessage.Assistant("Done.")))
    }

    private class FakeAgentRepository : AgentRepository, AgentExecutionJournal, AgentRunOwnershipRepository {
        private val agents = linkedMapOf<String, AgentProfile>()
        private val runs = linkedMapOf<String, AgentRun>()
        private val steps = linkedMapOf<String, AgentExecutionStep>()
        private val leases = linkedMapOf<String, AgentRunLease>()
        private val generations = linkedMapOf<String, Long>()
        var ownedRunUpdateCount = 0
        var recoveryAttemptCount = 0
        var recoveryLeaseAdvanceMillis = 0L
        var recoveryFailure: CancellationException? = null
        var getStepFailure: CancellationException? = null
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
        override suspend fun getRun(runId: String): AgentRun? = runs[runId]
        override suspend fun listRuns(agentId: String?, limit: Int) =
            runs.values.filter { agentId == null || it.agentId == agentId }.sortedByDescending { it.createdAtEpochMillis }.take(limit)
        override suspend fun createStep(step: AgentExecutionStep) { steps[step.id] = step }
        override suspend fun updateStep(step: AgentExecutionStep) { steps[step.id] = step }
        override suspend fun getStep(id: String): AgentExecutionStep? {
            getStepFailure?.let { failure ->
                getStepFailure = null
                throw failure
            }
            return steps[id]
        }
        override suspend fun listSteps(runId: String, limit: Int) =
            steps.values.filter { it.runId == runId }.sortedBy { it.sequence }.take(limit)
        override suspend fun recoverInterruptedSteps(runId: String, recoveredAtEpochMillis: Long) = Unit
        override suspend fun createStepOwned(step: AgentExecutionStep, lease: AgentRunLease, nowEpochMillis: Long) {
            check(isCurrentRunOwner(lease, nowEpochMillis))
            createStep(step)
        }
        override suspend fun updateStepOwned(step: AgentExecutionStep, lease: AgentRunLease, nowEpochMillis: Long) {
            check(isCurrentRunOwner(lease, nowEpochMillis))
            updateStep(step)
        }
        override suspend fun recoverInterruptedStepsOwned(runId: String, lease: AgentRunLease, recoveredAtEpochMillis: Long): AgentRunLease {
            check(isCurrentRunOwner(lease, recoveredAtEpochMillis))
            recoveryAttemptCount++
            recoveryFailure?.let { failure ->
                recoveryFailure = null
                throw failure
            }
            recoverInterruptedSteps(runId, recoveredAtEpochMillis)
            if (recoveryLeaseAdvanceMillis == 0L) return lease
            val renewedAt = Math.addExact(recoveredAtEpochMillis, recoveryLeaseAdvanceMillis)
            return lease.copy(
                heartbeatAtEpochMillis = renewedAt,
                expiresAtEpochMillis = Math.addExact(renewedAt, 60_000L)
            ).also { leases[runId] = it }
        }
        override suspend fun claimRunOwnership(
            runId: String, ownerToken: String, nowEpochMillis: Long, leaseDurationMillis: Long
        ): AgentRunLease? {
            if (runs[runId]?.status !in setOf(
                    AgentRunStatus.QUEUED,
                    AgentRunStatus.RUNNING,
                    AgentRunStatus.FAILED,
                    AgentRunStatus.INTERRUPTED,
                    AgentRunStatus.LEASE_EXPIRED
                )
            ) return null
            if (leases[runId]?.expiresAtEpochMillis?.let { it > nowEpochMillis } == true) return null
            val generation = (generations[runId] ?: 0L) + 1
            generations[runId] = generation
            return AgentRunLease(runId, ownerToken, generation, nowEpochMillis, nowEpochMillis,
                nowEpochMillis + leaseDurationMillis).also { leases[runId] = it }
        }
        override suspend fun renewRunOwnership(
            lease: AgentRunLease, nowEpochMillis: Long, leaseDurationMillis: Long
        ): AgentRunLease? {
            val current = leases[lease.runId] ?: return null
            if (current.ownerToken != lease.ownerToken || current.fencingGeneration != lease.fencingGeneration ||
                current.expiresAtEpochMillis <= nowEpochMillis) return null
            return current.copy(heartbeatAtEpochMillis = nowEpochMillis,
                expiresAtEpochMillis = nowEpochMillis + leaseDurationMillis).also { leases[lease.runId] = it }
        }
        override suspend fun releaseRunOwnership(lease: AgentRunLease, releasedAtEpochMillis: Long): Boolean {
            require(releasedAtEpochMillis >= lease.heartbeatAtEpochMillis)
            val current = leases[lease.runId] ?: return false
            if (current.ownerToken != lease.ownerToken || current.fencingGeneration != lease.fencingGeneration ||
                current.expiresAtEpochMillis <= releasedAtEpochMillis) return false
            leases.remove(lease.runId)
            return true
        }
        override suspend fun updateRunOwned(run: AgentRun, lease: AgentRunLease, nowEpochMillis: Long): Boolean {
            if (!isCurrentRunOwner(lease, nowEpochMillis)) return false
            ownedRunUpdateCount++
            updateRun(run)
            if (run.status in AgentRunStatus.TERMINAL) {
                releaseTerminalRunOwnership(run.id, nowEpochMillis)
            }
            return true
        }
        override suspend fun releaseTerminalRunOwnership(runId: String, releasedAtEpochMillis: Long): Boolean {
            leases.remove(runId)
            return true
        }
        override suspend fun isCurrentRunOwner(lease: AgentRunLease, nowEpochMillis: Long): Boolean =
            leases[lease.runId]?.let { it.ownerToken == lease.ownerToken &&
                it.fencingGeneration == lease.fencingGeneration && it.expiresAtEpochMillis > nowEpochMillis } == true
        override suspend fun listExpiredRunOwnership(nowEpochMillis: Long, limit: Int): List<ExpiredAgentRunOwnership> =
            leases.values.filter { it.expiresAtEpochMillis <= nowEpochMillis }.take(limit).map {
                ExpiredAgentRunOwnership(it.runId, it.fencingGeneration, it.heartbeatAtEpochMillis, it.expiresAtEpochMillis)
            }

    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class AgentMainDispatcherRule : TestWatcher() {
    private val dispatcher = StandardTestDispatcher()
    override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
    override fun finished(description: Description) { Dispatchers.resetMain() }
}
