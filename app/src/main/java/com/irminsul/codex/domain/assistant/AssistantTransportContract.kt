package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.model.StructuredData

/** Provider-neutral conversation items exchanged by the assistant orchestrator. */
sealed interface AssistantConversationMessage {
    data class User(val text: String) : AssistantConversationMessage {
        init { require(text.isNotBlank()) { "User message must not be blank." } }
    }

    data class Assistant(
        val text: String = "",
        val toolCalls: List<AssistantToolCall> = emptyList()
    ) : AssistantConversationMessage {
        init {
            require(text.isNotBlank() || toolCalls.isNotEmpty()) {
                "Assistant message must contain text or at least one tool call."
            }
            require(toolCalls.map { it.callId }.distinct().size == toolCalls.size) {
                "Tool call IDs must be unique within an assistant message."
            }
        }
    }

    data class ToolResult(
        val callId: String,
        val toolId: String,
        val outcome: AssistantToolDispatchResult
    ) : AssistantConversationMessage {
        init {
            require(callId.isNotBlank()) { "Tool result call ID must not be blank." }
            require(toolId.isNotBlank()) { "Tool result tool ID must not be blank." }
            require(outcome.trace.callId == callId && outcome.trace.toolId == toolId) {
                "Tool result must match its originating call."
            }
        }
    }

    /** Local-only, non-executable history item. It must never be forwarded to a provider. */
    data class ToolActivity(val text: String) : AssistantConversationMessage {
        init { require(text.isNotBlank()) { "Tool activity must not be blank." } }
    }
}

/** Immutable input captured for one provider round. */
data class AssistantTransportRequest(
    val messages: List<AssistantConversationMessage>,
    val context: AssistantContextEnvelope? = null,
    val tools: List<AssistantToolDefinition> = emptyList(),
    val maxToolCalls: Int = DEFAULT_MAX_TOOL_CALLS,
    val maxCompletionTokens: Int = DEFAULT_MAX_COMPLETION_TOKENS
) {
    init {
        require(messages.isNotEmpty()) { "Transport request must include conversation messages." }
        require(messages.size <= MAX_MESSAGES) { "Conversation exceeds the message limit." }
        require(maxCompletionTokens in 1..MAX_COMPLETION_TOKENS) { "Completion token limit is outside the supported range." }
        require(maxToolCalls in 0..MAX_MAX_TOOL_CALLS) { "Tool call limit is outside the supported range." }
        require(tools.map { it.id }.distinct().size == tools.size) { "Tool IDs must be unique." }
        val containsToolCalls = messages.any {
            it is AssistantConversationMessage.Assistant && it.toolCalls.isNotEmpty()
        }
        require(!containsToolCalls || tools.isNotEmpty()) {
            "Tool-call history requires the registered tool definitions."
        }
        require(messages.none { it is AssistantConversationMessage.ToolActivity }) {
            "Local-only tool activity must not be sent to a provider."
        }
        require(messages.last() is AssistantConversationMessage.User ||
            messages.last() is AssistantConversationMessage.ToolResult) {
            "A provider request must end with a user message or tool result."
        }
    }

    companion object {
        const val MAX_MESSAGES = 50
        const val DEFAULT_MAX_TOOL_CALLS = 5
        const val MAX_MAX_TOOL_CALLS = 10
        const val DEFAULT_MAX_COMPLETION_TOKENS = 2048
        const val MAX_COMPLETION_TOKENS = 2048
    }
}

/** One provider response round. Tool calls are proposals and must go through the app dispatcher. */
data class AssistantTransportResponse(
    val assistantMessage: AssistantConversationMessage.Assistant,
    val finishReason: AssistantTransportFinishReason,
    /** Exact non-secret provider configuration identity used for this response. */
    val providerConfigurationFingerprintSha256: String? = null,
    /** Opaque generation reference for the credential used by this request. */
    val credentialGenerationReference: String? = null
) {
    init {
        require(finishReason != AssistantTransportFinishReason.ERROR) {
            "Transport errors must use AssistantTransportResult.Failure."
        }
    }
}

enum class AssistantTransportFinishReason {
    COMPLETED,
    TOOL_CALLS,
    MAX_TOKENS,
    INTERRUPTED,
    ERROR
}

enum class AssistantTransportFailureKind {
    AUTHENTICATION,
    RATE_LIMIT,
    TIMEOUT,
    NETWORK,
    MALFORMED_RESPONSE,
    UNSUPPORTED_MODEL,
    CONTEXT_LIMIT,
    PROVIDER_ERROR
}

data class AssistantTransportFailure(
    val kind: AssistantTransportFailureKind,
    /** Sanitized, user-safe message. Never include raw provider payloads or secrets. */
    val message: String
) {
    init { require(message.isNotBlank()) { "Failure message must not be blank." } }
}

sealed interface AssistantTransportResult {
    data class Success(val response: AssistantTransportResponse) : AssistantTransportResult
    data class Failure(val failure: AssistantTransportFailure) : AssistantTransportResult
}

/**
 * Provider boundary. Implementations own HTTP/SDK details and must propagate cancellation.
 * Domain models never contain provider request/response DTOs or credential material.
 */
fun interface AssistantTransport {
    suspend fun send(request: AssistantTransportRequest): AssistantTransportResult

    /**
     * Emits only provider text deltas. Tool-call fragments remain inside the transport until
     * the provider has completed the response and the full proposal can be validated.
     * Existing transports remain source-compatible until their streaming implementation lands.
     */
    suspend fun sendStreaming(
        request: AssistantTransportRequest,
        onTextDelta: (String) -> Unit
    ): AssistantTransportResult = send(request)
}
