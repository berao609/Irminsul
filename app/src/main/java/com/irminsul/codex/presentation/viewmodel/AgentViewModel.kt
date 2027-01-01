package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.irminsul.codex.domain.agent.AgentProfile
import com.irminsul.codex.domain.agent.AgentExecutionJournal
import com.irminsul.codex.domain.agent.AgentExecutionStep
import com.irminsul.codex.domain.agent.AgentExecutionStepStatus
import com.irminsul.codex.domain.agent.AgentRepository
import com.irminsul.codex.domain.agent.AgentRun
import com.irminsul.codex.domain.agent.AgentRunStatus
import com.irminsul.codex.domain.agent.AgentRunOwnershipRepository
import com.irminsul.codex.domain.assistant.AssistantConversationMessage
import com.irminsul.codex.domain.assistant.AssistantConversationResult
import com.irminsul.codex.domain.assistant.AssistantConversationService
import com.irminsul.codex.domain.assistant.AssistantToolCall
import com.irminsul.codex.domain.assistant.AssistantToolConfirmation
import com.irminsul.codex.domain.assistant.AssistantToolDispatchResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class AgentExecutionStepSummary(
    val id: String,
    val sequence: Int,
    val toolName: String,
    val status: AgentExecutionStepStatus,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val hasMutationBeforeImage: Boolean
)

data class AgentUiState(
    val agents: List<AgentProfile> = emptyList(),
    val runs: List<AgentRun> = emptyList(),
    val stepsByRun: Map<String, List<AgentExecutionStepSummary>> = emptyMap(),
    val loadingStepsForRun: String? = null,
    val stepHistoryErrors: Map<String, String> = emptyMap(),
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val runningAgentId: String? = null,
    val error: String? = null,
    val message: String? = null,
    val pendingToolConfirmation: AssistantToolConfirmationPrompt? = null
)

class AgentViewModel(
    private val repository: AgentRepository,
    private val conversationService: AssistantConversationService
) : ViewModel() {
    private data class PendingToolConfirmation(
        val call: AssistantToolCall,
        val result: CompletableDeferred<AssistantToolConfirmation>
    )

    private var pendingToolConfirmation: PendingToolConfirmation? = null
    private val _uiState = MutableStateFlow(AgentUiState(isLoading = true))
    val uiState: StateFlow<AgentUiState> = _uiState.asStateFlow()

    init { refresh() }

    fun refresh() {
        if (_uiState.value.isSaving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val agents = repository.listAgents()
                var runs = repository.listRuns()
                val now = System.currentTimeMillis()
                val journal = repository as? AgentExecutionJournal
                val ownership = repository as? AgentRunOwnershipRepository
                val expiredLeaseIds = ownership?.listExpiredRunOwnership(
                    now, AgentRunOwnershipRepository.MAX_PAGE_SIZE
                )?.map { it.runId }?.toSet().orEmpty()
                runs.filter { it.status in setOf(
                    AgentRunStatus.QUEUED, AgentRunStatus.RUNNING, AgentRunStatus.FAILED,
                    AgentRunStatus.INTERRUPTED, AgentRunStatus.LEASE_EXPIRED
                ) }.forEach { candidate ->
                    if (candidate.status == AgentRunStatus.QUEUED) {
                        // A queued run may belong to another process. Never terminalize it
                        // through the unowned repository API during startup recovery.
                        val runOwnership = ownership ?: return@forEach
                        val queuedLease = runOwnership.claimRunOwnership(
                            candidate.id,
                            UUID.randomUUID().toString().replace("-", ""),
                            now,
                            60_000L
                        ) ?: return@forEach
                        try {
                            val interrupted = candidate.copy(
                                status = AgentRunStatus.INTERRUPTED,
                                result = "This run was interrupted before execution began.",
                                finishedAtEpochMillis = maxOf(now, candidate.createdAtEpochMillis)
                            )
                            check(runOwnership.updateRunOwned(interrupted, queuedLease, now)) {
                                "The queued run lost ownership before interruption could be persisted."
                            }
                        } finally {
                            runOwnership.releaseRunOwnership(
                                queuedLease,
                                System.currentTimeMillis().coerceAtLeast(queuedLease.heartbeatAtEpochMillis)
                            )
                        }
                        return@forEach
                    }
                    if (ownership == null || journal == null) return@forEach
                    val steps = journal.listSteps(candidate.id, AgentExecutionJournal.MAX_PAGE_SIZE)
                    val needsRecovery = candidate.status == AgentRunStatus.RUNNING || steps.any {
                        it.status in setOf(
                            AgentExecutionStepStatus.PREPARED,
                            AgentExecutionStepStatus.AWAITING_APPROVAL,
                            AgentExecutionStepStatus.APPROVED,
                            AgentExecutionStepStatus.EXECUTING
                        )
                    }
                    if (!needsRecovery) return@forEach
                    val lease = ownership.claimRunOwnership(
                        candidate.id, UUID.randomUUID().toString().replace("-", ""), now, 60_000L
                    ) ?: return@forEach
                    var leaseToRelease = lease
                    try {
                        leaseToRelease = journal.recoverInterruptedStepsOwned(candidate.id, lease, now)
                        val finalizationNow = maxOf(System.currentTimeMillis(), now, leaseToRelease.heartbeatAtEpochMillis)
                        if (candidate.status == AgentRunStatus.RUNNING) {
                            val terminalRun = candidate.copy(
                                status = if (candidate.id in expiredLeaseIds) AgentRunStatus.LEASE_EXPIRED
                                    else AgentRunStatus.INTERRUPTED,
                                result = if (candidate.id in expiredLeaseIds) {
                                    "The execution owner lease expired. Unverified effects remain blocked."
                                } else {
                                    "This run was interrupted before completion. Unverified effects remain blocked."
                                },
                                startedAtEpochMillis = candidate.startedAtEpochMillis ?: candidate.createdAtEpochMillis,
                                finishedAtEpochMillis = maxOf(finalizationNow, candidate.startedAtEpochMillis ?: candidate.createdAtEpochMillis)
                            )
                            check(ownership.updateRunOwned(terminalRun, leaseToRelease, finalizationNow)) {
                                "The interrupted run lost ownership before finalization."
                            }
                        }
                        if (candidate.status != AgentRunStatus.RUNNING) {
                            ownership.releaseTerminalRunOwnership(candidate.id, finalizationNow)
                        }
                    } finally {
                        ownership.releaseRunOwnership(leaseToRelease, System.currentTimeMillis().coerceAtLeast(leaseToRelease.heartbeatAtEpochMillis))
                    }
                }
                runs = repository.listRuns()
                _uiState.update { it.copy(agents = agents, runs = runs, isLoading = false) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { it.copy(isLoading = false, error = "Agent workspace could not be loaded.") }
            }
        }
    }

    /** Loads bounded step metadata without exposing raw tool arguments or results. */
    fun loadRunSteps(runId: String) {
        if (runId.isBlank()) return
        val current = _uiState.value
        if (runId in current.stepsByRun || current.loadingStepsForRun == runId) return
        val journal = repository as? AgentExecutionJournal
        if (journal == null) {
            _uiState.update { it.copy(stepHistoryErrors = it.stepHistoryErrors + (runId to "Detailed execution history is unavailable.")) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(loadingStepsForRun = runId, stepHistoryErrors = it.stepHistoryErrors - runId) }
            try {
                val steps = journal.listSteps(runId, AgentExecutionJournal.MAX_PAGE_SIZE)
                check(steps.all { it.runId == runId }) { "Execution journal returned a step from another run." }
                check(steps.size <= AgentExecutionJournal.MAX_PAGE_SIZE) { "Execution journal exceeded the bounded history page." }
                _uiState.update { it.copy(stepsByRun = it.stepsByRun + (runId to steps.sortedBy(AgentExecutionStep::sequence).map { step -> AgentExecutionStepSummary(step.id, step.sequence, step.toolName, step.status, step.createdAtEpochMillis, step.updatedAtEpochMillis, step.mutationBeforeImageJson != null) })) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { it.copy(stepHistoryErrors = it.stepHistoryErrors + (runId to "Execution details could not be loaded.")) }
            } finally {
                _uiState.update { if (it.loadingStepsForRun == runId) it.copy(loadingStepsForRun = null) else it }
            }
        }
    }

    fun createAgent(name: String, role: String, instructions: String) {
        val cleanName = name.trim()
        val cleanRole = role.trim()
        val cleanInstructions = instructions.trim()
        if (cleanName.isBlank() || cleanRole.isBlank() || cleanInstructions.isBlank() || !beginSaving()) return
        mutate {
            val now = System.currentTimeMillis()
            repository.createAgent(AgentProfile(UUID.randomUUID().toString(), cleanName, cleanRole,
                cleanInstructions, createdAtEpochMillis = now, updatedAtEpochMillis = now))
            reload()
            _uiState.update { it.copy(message = "Agent created and stored on this device.") }
        }
    }

    fun updateAgent(agent: AgentProfile, name: String, role: String, instructions: String, enabled: Boolean) {
        val cleanName = name.trim()
        val cleanRole = role.trim()
        val cleanInstructions = instructions.trim()
        if (cleanName.isBlank() || cleanRole.isBlank() || cleanInstructions.isBlank() || !beginSaving()) return
        mutate {
            repository.updateAgent(agent.copy(name = cleanName, role = cleanRole,
                instructions = cleanInstructions, enabled = enabled,
                updatedAtEpochMillis = System.currentTimeMillis()))
            reload()
            _uiState.update { it.copy(message = "Agent updated.") }
        }
    }

    fun deleteAgent(agent: AgentProfile) {
        if (!beginSaving()) return
        mutate {
            repository.deleteAgent(agent.id)
            reload()
            _uiState.update { it.copy(message = "Agent and its local run history deleted.") }
        }
    }

    fun runAgent(
        agent: AgentProfile,
        prompt: String,
        includeRelevantLocalMemory: Boolean = false,
        includeRelevantKnowledge: Boolean = false
    ) {
        val cleanPrompt = prompt.trim()
        if (!agent.enabled || cleanPrompt.isBlank() || cleanPrompt.length > AgentRun.MAX_PROMPT_CHARS ||
            _uiState.value.runningAgentId != null || !beginSaving()) return
        val now = System.currentTimeMillis()
        val run = AgentRun(UUID.randomUUID().toString(), agent.id, cleanPrompt,
            AgentRunStatus.QUEUED, createdAtEpochMillis = now)
        _uiState.update { it.copy(runningAgentId = agent.id, message = null) }
        viewModelScope.launch {
            var cancellationObserved = false
            try {
                // Keep the new run QUEUED until AssistantAgentOrchestrator claims its
                // fencing lease and performs the owner-bound QUEUED -> RUNNING transition.
                repository.createRun(run)
                reload()
                val request = """
                    You are acting as the "${agent.name}" agent.
                    Role: ${agent.role}
                    Operating instructions:
                    ${agent.instructions}

                    Complete this user task. Be explicit about uncertainty and do not claim actions you cannot perform.
                    User task:
                    $cleanPrompt
                """.trimIndent()
                val result = conversationService.sendWithExecutionJournal(
                    messages = listOf(AssistantConversationMessage.User(request)),
                    includeRelevantLocalMemory = includeRelevantLocalMemory,
                    includeRelevantKnowledge = includeRelevantKnowledge,
                    executionRunId = run.id,
                    confirmationProvider = ::awaitToolConfirmation
                )
                val finishedAt = System.currentTimeMillis()
                val journal = repository as? AgentExecutionJournal
                    ?: error("The durable agent execution journal is unavailable.")
                val persistedRun = journal.getRun(run.id)
                    ?: error("The durable agent run disappeared before finalization.")
                val requestedTerminal = when (result) {
                    is AssistantConversationResult.Success -> {
                        val answer = result.messages.filterIsInstance<AssistantConversationMessage.Assistant>()
                            .lastOrNull()?.text?.take(AgentRun.MAX_RESULT_CHARS)
                        if (answer.isNullOrBlank()) {
                            AgentRunStatus.FAILED to "The provider returned no complete text response."
                        } else {
                            AgentRunStatus.COMPLETED to answer
                        }
                    }
                    is AssistantConversationResult.Failure ->
                        AgentRunStatus.FAILED to result.message.take(AgentRun.MAX_RESULT_CHARS)
                }
                var finalStatus = persistedRun.status
                if (persistedRun.status !in AgentRunStatus.TERMINAL) {
                    val ownership = repository as? AgentRunOwnershipRepository
                        ?: error("Owner-fenced run finalization is unavailable; the terminal update was not written.")
                    val lease = ownership.claimRunOwnership(
                        run.id, UUID.randomUUID().toString().replace("-", ""), finishedAt, 60_000L
                    ) ?: error("The run is still owned by another worker.")
                    try {
                        var ownedRun = persistedRun
                        if (ownedRun.status == AgentRunStatus.QUEUED) {
                            ownedRun = ownedRun.copy(
                                status = AgentRunStatus.RUNNING,
                                startedAtEpochMillis = maxOf(finishedAt, ownedRun.createdAtEpochMillis)
                            )
                            check(ownership.updateRunOwned(ownedRun, lease, finishedAt)) {
                                "The run lost ownership before entering RUNNING."
                            }
                        }
                        val terminal = ownedRun.copy(
                            status = requestedTerminal.first,
                            result = requestedTerminal.second,
                            startedAtEpochMillis = ownedRun.startedAtEpochMillis ?: finishedAt,
                            finishedAtEpochMillis = finishedAt
                        )
                        check(ownership.updateRunOwned(terminal, lease, finishedAt)) {
                            "The run lost ownership before terminal state could be committed."
                        }
                        finalStatus = terminal.status
                    } finally {
                        ownership.releaseRunOwnership(lease, System.currentTimeMillis().coerceAtLeast(lease.heartbeatAtEpochMillis))
                    }
                }
                _uiState.update {
                    it.copy(message = if (finalStatus == AgentRunStatus.COMPLETED) "Agent run completed." else "Agent run failed.")
                }
            } catch (cancelled: CancellationException) {
                cancellationObserved = true
                throw cancelled
            } catch (_: Exception) {
                try {
                    val latest = repository.listRuns(agent.id, 1).firstOrNull { it.id == run.id }
                    if (latest != null && latest.status !in AgentRunStatus.TERMINAL) {
                        val finishedAt = System.currentTimeMillis()
                        val journal = repository as? AgentExecutionJournal
                        val ownership = repository as? AgentRunOwnershipRepository
                        if (ownership == null || journal == null) return@launch
                        val lease = ownership.claimRunOwnership(
                            latest.id, UUID.randomUUID().toString().replace("-", ""), finishedAt, 60_000L
                        )
                        if (lease != null) {
                            var leaseToRelease = lease
                            try {
                                leaseToRelease = journal.recoverInterruptedStepsOwned(latest.id, lease, finishedAt)
                                val finalizationNow = maxOf(System.currentTimeMillis(), finishedAt, leaseToRelease.heartbeatAtEpochMillis)
                                val interruptedRun = latest.copy(status = AgentRunStatus.INTERRUPTED,
                                    result = "The run was interrupted before completion. Unverified effects remain blocked.",
                                    startedAtEpochMillis = latest.startedAtEpochMillis ?: finishedAt,
                                    finishedAtEpochMillis = finalizationNow)
                                check(ownership.updateRunOwned(interruptedRun, leaseToRelease, finalizationNow)) {
                                    "The run lost ownership before interruption could be saved."
                                }
                            } finally {
                                ownership.releaseRunOwnership(leaseToRelease, System.currentTimeMillis().coerceAtLeast(leaseToRelease.heartbeatAtEpochMillis))
                            }
                        }
                    }
                } catch (cancelled: CancellationException) {
                    cancellationObserved = true
                    throw cancelled
                } catch (_: Exception) { }
                _uiState.update { it.copy(error = "Agent run could not be completed or saved.") }
            } finally {
                pendingToolConfirmation?.result?.cancel()
                pendingToolConfirmation = null
                _uiState.update { it.copy(runningAgentId = null, isSaving = false, pendingToolConfirmation = null) }
                // A cancellation can leave a QUEUED run for the next explicit recovery pass.
                // Do not immediately classify that just-cancelled in-process run as an orphan.
                if (!cancellationObserved) refresh()
            }
        }
    }

    /** Explicitly resumes one interrupted local step; the normal confirmation UI is reused. */
    fun resumeRecoveredStep(stepId: String) {
        val journal = repository as? AgentExecutionJournal ?: run {
            _uiState.update { it.copy(error = "Durable execution recovery is unavailable.") }
            return
        }
        if (stepId.isBlank() || _uiState.value.runningAgentId != null || !beginSaving()) return
        viewModelScope.launch {
            var runId: String? = null
            try {
                runId = journal.getStep(stepId)?.runId
                val result = conversationService.resumeRecoveredStep(stepId, ::awaitToolConfirmation)
                val refreshedSteps = runId?.let { id ->
                    try {
                        journal.listSteps(id, AgentExecutionJournal.MAX_PAGE_SIZE)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                }
                _uiState.update {
                    it.copy(
                        message = result.message,
                        error = if (result.status == com.irminsul.codex.domain.assistant.AssistantRecoveryResumeStatus.BLOCKED ||
                            result.status == com.irminsul.codex.domain.assistant.AssistantRecoveryResumeStatus.FAILED ||
                            result.status == com.irminsul.codex.domain.assistant.AssistantRecoveryResumeStatus.OUTCOME_UNKNOWN
                        ) result.message else null,
                        stepsByRun = if (runId == null || refreshedSteps == null) it.stepsByRun else
                            it.stepsByRun + (runId to refreshedSteps.sortedBy(AgentExecutionStep::sequence).map { step ->
                                AgentExecutionStepSummary(step.id, step.sequence, step.toolName, step.status,
                                    step.createdAtEpochMillis, step.updatedAtEpochMillis, step.mutationBeforeImageJson != null)
                            })
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { it.copy(error = "The recovered operation could not be resumed safely.") }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
                refresh()
            }
        }
    }

    /** Checks an uncertain external effect through its adapter; it never redispatches the tool. */
    fun reconcileUnknownEffect(stepId: String) {
        if (stepId.isBlank() || _uiState.value.runningAgentId != null || !beginSaving()) return
        viewModelScope.launch {
            try {
                val result = conversationService.reconcileUnknownEffect(stepId)
                val runId = (repository as? AgentExecutionJournal)?.getStep(stepId)?.runId
                val refreshed = runId?.let { id ->
                    try {
                        (repository as? AgentExecutionJournal)?.listSteps(id, AgentExecutionJournal.MAX_PAGE_SIZE).orEmpty()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                }
                _uiState.update { state ->
                    state.copy(
                        message = result.message,
                        error = if (result.status in setOf(
                            com.irminsul.codex.domain.assistant.AssistantRecoveryResumeStatus.BLOCKED,
                            com.irminsul.codex.domain.assistant.AssistantRecoveryResumeStatus.FAILED,
                            com.irminsul.codex.domain.assistant.AssistantRecoveryResumeStatus.OUTCOME_UNKNOWN,
                            com.irminsul.codex.domain.assistant.AssistantRecoveryResumeStatus.UNSUPPORTED,
                            com.irminsul.codex.domain.assistant.AssistantRecoveryResumeStatus.RECONCILED_FAILURE
                        )) result.message else null,
                        stepsByRun = if (runId == null || refreshed == null) state.stepsByRun else
                            state.stepsByRun + (runId to refreshed.sortedBy(AgentExecutionStep::sequence).map { step ->
                                AgentExecutionStepSummary(step.id, step.sequence, step.toolName, step.status,
                                    step.createdAtEpochMillis, step.updatedAtEpochMillis, step.mutationBeforeImageJson != null)
                            })
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { it.copy(error = "External effect reconciliation could not be completed safely.") }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
                refresh()
            }
        }
    }

    private suspend fun awaitToolConfirmation(
        call: AssistantToolCall,
        preview: AssistantToolDispatchResult
    ): AssistantToolConfirmation {
        val summary = preview.confirmationSummary?.takeIf(String::isNotBlank)
            ?: return AssistantToolConfirmation.NotProvided
        val deferred = CompletableDeferred<AssistantToolConfirmation>()
        val pending = PendingToolConfirmation(call, deferred)
        pendingToolConfirmation = pending
        _uiState.update {
            it.copy(pendingToolConfirmation = AssistantToolConfirmationPrompt(
                toolId = call.toolId,
                summary = summary
            ))
        }
        return try {
            deferred.await()
        } finally {
            if (pendingToolConfirmation === pending) {
                pendingToolConfirmation = null
                _uiState.update { it.copy(pendingToolConfirmation = null) }
            }
        }
    }

    /** Approval is bound to the exact call and arguments shown in the confirmation dialog. */
    fun respondToToolConfirmation(approved: Boolean) {
        val pending = pendingToolConfirmation ?: return
        val confirmation = if (approved) {
            AssistantToolConfirmation.Approved(pending.call.callId, pending.call.arguments)
        } else {
            AssistantToolConfirmation.Denied(pending.call.callId, pending.call.arguments)
        }
        pending.result.complete(confirmation)
    }

    private suspend fun reload() {
        _uiState.update { it.copy(agents = repository.listAgents(), runs = repository.listRuns()) }
    }

    private fun beginSaving(): Boolean {
        while (true) {
            val current = _uiState.value
            if (current.isSaving) return false
            if (_uiState.compareAndSet(current, current.copy(isSaving = true, error = null, message = null))) return true
        }
    }

    private fun mutate(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { it.copy(error = "The agent change could not be saved. Existing data was preserved.") }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    class Factory(
        private val repository: AgentRepository,
        private val conversationService: AssistantConversationService
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(AgentViewModel::class.java))
            return AgentViewModel(repository, conversationService) as T
        }
    }
}
