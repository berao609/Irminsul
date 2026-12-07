package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.irminsul.codex.domain.agent.AgentProfile
import com.irminsul.codex.domain.automation.AutomationConnection
import com.irminsul.codex.domain.automation.AutomationRepository
import com.irminsul.codex.domain.automation.RemoteAutomation
import com.irminsul.codex.domain.automation.RemoteAutomationRun
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AutomationUiState(
    val connection: AutomationConnection = AutomationConnection(null, false),
    val automations: List<RemoteAutomation> = emptyList(),
    val runs: List<RemoteAutomationRun> = emptyList(),
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val error: String? = null,
    val message: String? = null
)

class AutomationViewModel(private val repository: AutomationRepository) : ViewModel() {
    private val _uiState = MutableStateFlow(AutomationUiState(isLoading = true))
    val uiState: StateFlow<AutomationUiState> = _uiState.asStateFlow()

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val connection = repository.connection()
                _uiState.update { it.copy(connection = connection) }
                val automations = if (connection.paired) repository.listAutomations() else emptyList()
                val runs = if (connection.paired) repository.listRuns() else emptyList()
                _uiState.update { it.copy(connection = connection, automations = automations, runs = runs, isLoading = false) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val latestConnection = runCatching { repository.connection() }.getOrNull()
                _uiState.update {
                    it.copy(
                        connection = latestConnection ?: it.connection,
                        isLoading = false,
                        error = error.message ?: "Automation service could not be reached."
                    )
                }
            }
        }
    }

    fun pair(baseUrl: String, pairingToken: String) {
        mutate("Device paired with the automation service.") {
            repository.pair(baseUrl, pairingToken)
            reload()
        }
    }

    fun disconnect() {
        mutate("Automation service disconnected from this device.") {
            try {
                repository.disconnect()
            } catch (error: Exception) {
                runCatching {
                    val connection = repository.connection()
                    _uiState.update { it.copy(connection = connection) }
                }
                throw error
            }
            reload()
        }
    }

    fun create(agent: AgentProfile, name: String, task: String, intervalMinutes: Int): Boolean {
        val cleanName = name.trim()
        val cleanTask = task.trim()
        if (cleanName.isBlank() || cleanTask.isBlank() || intervalMinutes !in 15..10080) return false
        val completePrompt = """
            You are acting as the "${agent.name}" agent.
            Role: ${agent.role}
            Operating instructions:
            ${agent.instructions}

            Task:
            $cleanTask

            Work read-only. Do not claim to have changed external state or performed actions.
            State uncertainty and any limitations clearly.
        """.trimIndent()
        if (completePrompt.length > MAX_REMOTE_PROMPT_CHARS) {
            _uiState.update { it.copy(error = "Combined agent instructions and task exceed the 8,000-character service limit.", message = null) }
            return false
        }
        return mutate("Schedule created on the automation service.") {
            repository.createAutomation(cleanName, agent.id, completePrompt, intervalMinutes, true)
            reload()
        }
    }

    fun update(item: RemoteAutomation) = mutate("Schedule updated on the automation service.") {
        require(item.name.isNotBlank() && item.prompt.isNotBlank() && item.intervalMinutes in 15..10080)
        require(item.prompt.length <= MAX_REMOTE_PROMPT_CHARS) { "The remote prompt exceeds the 8,000-character service limit." }
        repository.updateAutomation(item)
        reload()
    }

    fun setEnabled(item: RemoteAutomation, enabled: Boolean) = mutate(
        if (enabled) "Schedule resumed." else "Schedule paused."
    ) {
        repository.updateAutomation(item.copy(enabled = enabled))
        reload()
    }

    fun delete(item: RemoteAutomation) = mutate("Schedule deleted.") {
        repository.deleteAutomation(item.id)
        reload()
    }

    fun runNow(item: RemoteAutomation) = mutate("Manual run queued on the automation service.") {
        repository.runAutomation(item.id)
        reload()
    }

    fun cancel(run: RemoteAutomationRun) = mutate("Run cancellation requested.") {
        repository.cancelRun(run.id)
        reload()
    }

    fun decideApproval(run: RemoteAutomationRun, approved: Boolean) {
        val digest = run.approvalDigest ?: return
        mutate(if (approved) "Approval sent to the automation service." else "Action rejected.") {
            repository.decideApproval(run.id, digest, approved)
            reload()
        }
    }

    private fun mutate(successMessage: String, block: suspend () -> Unit): Boolean {
        while (true) {
            val current = _uiState.value
            if (current.isSaving) return false
            if (_uiState.compareAndSet(current, current.copy(isSaving = true, error = null, message = null))) break
        }
        viewModelScope.launch {
            try {
                block()
                _uiState.update { it.copy(message = successMessage) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val latestConnection = runCatching { repository.connection() }.getOrNull()
                _uiState.update {
                    it.copy(
                        connection = latestConnection ?: it.connection,
                        error = error.message ?: "The automation request failed."
                    )
                }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
        return true
    }

    private suspend fun reload() {
        val connection = repository.connection()
        _uiState.update { it.copy(connection = connection) }
        val automations = if (connection.paired) repository.listAutomations() else emptyList()
        val runs = if (connection.paired) repository.listRuns() else emptyList()
        _uiState.update { it.copy(connection = connection, automations = automations, runs = runs) }
    }

    private companion object { const val MAX_REMOTE_PROMPT_CHARS = 8_000 }

    class Factory(private val repository: AutomationRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(AutomationViewModel::class.java))
            return AutomationViewModel(repository) as T
        }
    }
}
