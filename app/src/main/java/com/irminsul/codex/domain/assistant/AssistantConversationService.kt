package com.irminsul.codex.domain.assistant

/** One provider-neutral assistant turn. Implementations may retrieve explicitly selected context. */
fun interface AssistantConversationService {
    suspend fun send(
        messages: List<AssistantConversationMessage>,
        includeRelevantLocalMemory: Boolean
    ): AssistantTransportResult
}
