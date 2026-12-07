package com.irminsul.codex.domain.assistant

/** Durable, provider-neutral conversation metadata. Titles are decrypted only for display. */
data class StoredAssistantConversation(
    val id: String,
    val title: String,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val messageCount: Int
) {
    init {
        require(id.isNotBlank())
        require(title.isNotBlank())
        require(createdAtEpochMillis > 0)
        require(updatedAtEpochMillis >= createdAtEpochMillis)
        require(messageCount >= 0)
    }
}

enum class StoredAssistantMessageRole { USER, ASSISTANT }

enum class StoredAssistantMessageState { PENDING, COMPLETE, FAILED }

/** A durable text message. Tool proposals are intentionally not persisted as executable actions. */
data class StoredAssistantMessage(
    val id: String,
    val role: StoredAssistantMessageRole,
    val text: String,
    val createdAtEpochMillis: Long,
    val state: StoredAssistantMessageState
) {
    init {
        require(id.isNotBlank())
        require(text.isNotBlank())
        require(createdAtEpochMillis > 0)
    }
}

data class StoredAssistantConversationDetail(
    val conversation: StoredAssistantConversation,
    val messages: List<StoredAssistantMessage>
)

/**
 * User-owned conversation storage. Implementations must encrypt message content and
 * metadata, append messages transactionally, and delete only the selected conversation.
 */
interface AssistantConversationRepository {
    suspend fun create(title: String, createdAtEpochMillis: Long): StoredAssistantConversation
    suspend fun append(
        conversationId: String,
        message: StoredAssistantMessage
    ): StoredAssistantConversationDetail
    suspend fun updateMessageState(
        conversationId: String,
        messageId: String,
        state: StoredAssistantMessageState,
        updatedAtEpochMillis: Long
    ): StoredAssistantConversationDetail
    suspend fun completeTurn(
        conversationId: String,
        userMessageId: String,
        assistantMessage: StoredAssistantMessage
    ): StoredAssistantConversationDetail
    suspend fun list(): List<StoredAssistantConversation>
    suspend fun get(conversationId: String): StoredAssistantConversationDetail?
    suspend fun delete(conversationId: String)
}
