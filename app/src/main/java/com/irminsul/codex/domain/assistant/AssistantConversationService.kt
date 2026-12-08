package com.irminsul.codex.domain.assistant

/** Result of one assistant turn, including visible tool activity produced during the turn. */
sealed interface AssistantConversationResult {
    data class Success(
        val messages: List<AssistantConversationMessage>
    ) : AssistantConversationResult

    data class Failure(
        val message: String,
        val messages: List<AssistantConversationMessage> = emptyList()
    ) : AssistantConversationResult {
        init { require(message.isNotBlank()) }
    }
}

/** One provider-neutral assistant turn. Implementations may retrieve explicitly selected context. */
fun interface AssistantConversationService {
    suspend fun send(
        messages: List<AssistantConversationMessage>,
        includeRelevantLocalMemory: Boolean
    ): AssistantConversationResult

    /** Optional per-call approval channel. Services without action tools remain read-only. */
    suspend fun sendWithConfirmation(
        messages: List<AssistantConversationMessage>,
        includeRelevantLocalMemory: Boolean,
        confirmationProvider: suspend (
            call: AssistantToolCall,
            preview: AssistantToolDispatchResult
        ) -> AssistantToolConfirmation
    ): AssistantConversationResult = send(messages, includeRelevantLocalMemory)

    /** Knowledge-graph access is a separate, explicit per-turn consent from memory access. */
    suspend fun sendWithConfirmation(
        messages: List<AssistantConversationMessage>,
        includeRelevantLocalMemory: Boolean,
        includeRelevantKnowledge: Boolean,
        confirmationProvider: suspend (
            call: AssistantToolCall,
            preview: AssistantToolDispatchResult
        ) -> AssistantToolConfirmation
    ): AssistantConversationResult = sendWithConfirmation(
        messages,
        includeRelevantLocalMemory,
        confirmationProvider
    )

    /** Project/task sharing is independent of memory and knowledge consent. */
    suspend fun sendWithConfirmation(
        messages: List<AssistantConversationMessage>,
        includeRelevantLocalMemory: Boolean,
        includeRelevantKnowledge: Boolean,
        includeRelevantProjects: Boolean,
        confirmationProvider: suspend (
            call: AssistantToolCall,
            preview: AssistantToolDispatchResult
        ) -> AssistantToolConfirmation
    ): AssistantConversationResult = sendWithConfirmation(
        messages,
        includeRelevantLocalMemory,
        includeRelevantKnowledge,
        confirmationProvider
    )

    /** Conversation-history sharing is independent and limited to the current turn. */
    suspend fun sendWithConfirmation(
        messages: List<AssistantConversationMessage>,
        includeRelevantLocalMemory: Boolean,
        includeRelevantKnowledge: Boolean,
        includeRelevantProjects: Boolean,
        includeRelevantConversations: Boolean,
        confirmationProvider: suspend (
            call: AssistantToolCall,
            preview: AssistantToolDispatchResult
        ) -> AssistantToolConfirmation
    ): AssistantConversationResult = sendWithConfirmation(
        messages,
        includeRelevantLocalMemory,
        includeRelevantKnowledge,
        includeRelevantProjects,
        confirmationProvider
    )

}
