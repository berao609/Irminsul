package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.irminsul.codex.domain.assistant.AssistantConversationMessage
import com.irminsul.codex.domain.assistant.AssistantConversationService
import com.irminsul.codex.domain.assistant.AssistantTransportRequest
import com.irminsul.codex.domain.assistant.AssistantTransportResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AssistantChatUiState(
    val messages: List<AssistantConversationMessage> = emptyList(),
    val draft: String = "",
    val includeRelevantLocalMemory: Boolean = false,
    val isSending: Boolean = false,
    val error: String? = null
)

/** Owns transient conversation state and prevents concurrent or unbounded provider requests. */
class AssistantChatViewModel(
    private val conversationService: AssistantConversationService
) : ViewModel() {
    private val _uiState = MutableStateFlow(AssistantChatUiState())
    val uiState: StateFlow<AssistantChatUiState> = _uiState.asStateFlow()
    private var sendJob: Job? = null

    fun updateDraft(value: String) {
        _uiState.update { it.copy(draft = value.take(MAX_MESSAGE_CHARS), error = null) }
    }

    fun setIncludeRelevantLocalMemory(enabled: Boolean) {
        _uiState.update { it.copy(includeRelevantLocalMemory = enabled) }
    }

    fun send() {
        val current = _uiState.value
        val text = current.draft.trim()
        if (current.isSending || text.isBlank() || text.length > MAX_MESSAGE_CHARS) return

        val messages = (current.messages.takeLast(AssistantTransportRequest.MAX_MESSAGES - 1) +
            AssistantConversationMessage.User(text))
        _uiState.update {
            it.copy(messages = messages, draft = "", isSending = true, error = null)
        }
        sendJob = viewModelScope.launch {
            try {
                when (val result = conversationService.send(messages, current.includeRelevantLocalMemory)) {
                    is AssistantTransportResult.Failure -> _uiState.update {
                        it.copy(error = result.failure.message)
                    }
                    is AssistantTransportResult.Success -> {
                        val response = result.response
                        if (response.assistantMessage.toolCalls.isNotEmpty()) {
                            _uiState.update {
                                it.copy(error = "The provider proposed an action, but tool execution is not enabled in this chat.")
                            }
                        } else if (response.assistantMessage.text.isBlank()) {
                            _uiState.update {
                                it.copy(error = "The provider returned no text response. You can try again.")
                            }
                        } else {
                            _uiState.update {
                                it.copy(messages = it.messages + response.assistantMessage)
                            }
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(error = "The assistant request failed unexpectedly. Your message remains in this conversation.")
                }
            } finally {
                _uiState.update { it.copy(isSending = false) }
                sendJob = null
            }
        }
    }

    class Factory(
        private val conversationService: AssistantConversationService
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(AssistantChatViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return AssistantChatViewModel(conversationService) as T
        }
    }

    companion object {
        const val MAX_MESSAGE_CHARS = 8_000
    }
}
