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

    /** Imported document sharing is independent of all other per-turn source consents. */
    suspend fun sendWithConfirmation(
        messages: List<AssistantConversationMessage>,
        includeRelevantLocalMemory: Boolean,
        includeRelevantKnowledge: Boolean,
        includeRelevantProjects: Boolean,
        includeRelevantDocuments: Boolean,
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

    /** Conversation-history sharing is independent of documents and all other per-turn sources. */
    suspend fun sendWithConfirmation(
        messages: List<AssistantConversationMessage>,
        includeRelevantLocalMemory: Boolean,
        includeRelevantKnowledge: Boolean,
        includeRelevantProjects: Boolean,
        includeRelevantDocuments: Boolean,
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
        includeRelevantDocuments,
        confirmationProvider
    )

    /** Folder-backed vault sharing is independent from imported-document sharing. */
    suspend fun sendWithConfirmation(
        messages: List<AssistantConversationMessage>,
        includeRelevantLocalMemory: Boolean,
        includeRelevantKnowledge: Boolean,
        includeRelevantProjects: Boolean,
        includeRelevantDocuments: Boolean,
        includeRelevantConversations: Boolean,
        includeRelevantVault: Boolean,
        confirmationProvider: suspend (
            call: AssistantToolCall,
            preview: AssistantToolDispatchResult
        ) -> AssistantToolConfirmation
    ): AssistantConversationResult = sendWithConfirmation(
        messages,
        includeRelevantLocalMemory,
        includeRelevantKnowledge,
        includeRelevantProjects,
        includeRelevantDocuments,
        includeRelevantConversations,
        confirmationProvider
    )


    /** Explicitly resumes one eligible local checkpoint after fresh authorization and approval. */
    suspend fun resumeRecoveredStep(
        stepId: String,
        confirmationProvider: suspend (
            call: AssistantToolCall,
            preview: AssistantToolDispatchResult
        ) -> AssistantToolConfirmation
    ): AssistantRecoveryResumeResult = AssistantRecoveryResumeResult(
        AssistantRecoveryResumeStatus.BLOCKED,
        "Recovered-step execution is unavailable in this service."
    )

    /** Reconciles an uncertain external effect without replaying the original tool call. */
    suspend fun reconcileUnknownEffect(stepId: String): AssistantRecoveryResumeResult =
        AssistantRecoveryResumeResult(
            AssistantRecoveryResumeStatus.BLOCKED,
            "External effect reconciliation is unavailable in this service."
        )

    /** Agent-run entry point that binds tool checkpoints to an existing RUNNING run. */
    suspend fun sendWithExecutionJournal(
        messages: List<AssistantConversationMessage>,
        includeRelevantLocalMemory: Boolean,
        includeRelevantKnowledge: Boolean,
        executionRunId: String,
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

    /**
     * Streaming chat entry point. Implementations should emit text only; proposed tool
     * arguments remain internal until the provider has completed and validated the turn.
     */
    suspend fun sendWithConfirmationStreaming(
        messages: List<AssistantConversationMessage>,
        includeRelevantLocalMemory: Boolean,
        includeRelevantKnowledge: Boolean,
        includeRelevantProjects: Boolean,
        includeRelevantDocuments: Boolean,
        includeRelevantConversations: Boolean,
        includeRelevantVault: Boolean,
        onTextDelta: (String) -> Unit,
        confirmationProvider: suspend (
            call: AssistantToolCall,
            preview: AssistantToolDispatchResult
        ) -> AssistantToolConfirmation
    ): AssistantConversationResult = sendWithConfirmation(
        messages,
        includeRelevantLocalMemory,
        includeRelevantKnowledge,
        includeRelevantProjects,
        includeRelevantDocuments,
        includeRelevantConversations,
        includeRelevantVault,
        confirmationProvider
    )

}
