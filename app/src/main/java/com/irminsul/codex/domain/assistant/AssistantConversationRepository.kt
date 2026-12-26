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

enum class StoredAssistantMessageRole { USER, ASSISTANT, TOOL_ACTIVITY }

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

/** A bounded, decrypted search candidate. Message content remains encrypted at rest. */
data class StoredAssistantConversationMessage(
    val conversationId: String,
    val conversationTitle: String,
    val message: StoredAssistantMessage
) {
    init {
        require(conversationId.isNotBlank())
        require(conversationTitle.isNotBlank())
    }
}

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
    suspend fun finishTurn(
        conversationId: String,
        userMessageId: String,
        terminalMessages: List<StoredAssistantMessage>,
        userMessageState: StoredAssistantMessageState,
        finishedAtEpochMillis: Long
    ): StoredAssistantConversationDetail

    suspend fun completeTurn(
        conversationId: String,
        userMessageId: String,
        assistantMessage: StoredAssistantMessage
    ): StoredAssistantConversationDetail = finishTurn(
        conversationId = conversationId,
        userMessageId = userMessageId,
        terminalMessages = listOf(assistantMessage),
        userMessageState = StoredAssistantMessageState.COMPLETE,
        finishedAtEpochMillis = assistantMessage.createdAtEpochMillis
    )
    suspend fun list(): List<StoredAssistantConversation>
    /** Returns at most [limit] newest messages after decrypting only that bounded page. */
    suspend fun recentMessages(limit: Int): List<StoredAssistantConversationMessage> = emptyList()

    /** Complete completed-message snapshot for derived indexing; tool and incomplete messages are excluded. */
    suspend fun allMessagesForSemanticIndex(
        pageSize: Int = MAX_SEMANTIC_INDEX_PAGE_SIZE
    ): List<StoredAssistantConversationMessage> {
        require(pageSize in 1..MAX_SEMANTIC_INDEX_PAGE_SIZE)
        val result = recentMessages(pageSize)
        check(result.size < pageSize) {
            "Conversation repository does not support a complete semantic-index scan."
        }
        return result
    }

    /** Bounded fallback for exact ID lookup; persistent stores should override it with an indexed lookup. */
    suspend fun findMessage(messageId: String): StoredAssistantConversationMessage? =
        recentMessages(MAX_REFERENCE_LOOKUP_MESSAGES).firstOrNull { it.message.id == messageId }

    suspend fun get(conversationId: String): StoredAssistantConversationDetail?
    suspend fun delete(conversationId: String)

    companion object {
        const val MAX_REFERENCE_LOOKUP_MESSAGES = 200
        const val MAX_SEMANTIC_INDEX_PAGE_SIZE = 200
    }
}
