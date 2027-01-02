package com.irminsul.codex.integration.assistant

import com.irminsul.codex.data.memory.AssistantConversationDao
import com.irminsul.codex.data.memory.AssistantConversationEntity
import com.irminsul.codex.data.memory.AssistantMessageEntity
import com.irminsul.codex.domain.assistant.AssistantConversationRepository
import com.irminsul.codex.domain.assistant.StoredAssistantConversation
import com.irminsul.codex.domain.assistant.StoredAssistantConversationDetail
import com.irminsul.codex.domain.assistant.StoredAssistantConversationMessage
import com.irminsul.codex.domain.assistant.StoredAssistantMessageRole
import com.irminsul.codex.domain.assistant.StoredAssistantMessage
import com.irminsul.codex.domain.assistant.StoredAssistantMessageState
import com.irminsul.codex.integration.security.AssistantConversationCipher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

class RoomAssistantConversationRepository(
    private val dao: AssistantConversationDao,
    private val cipher: AssistantConversationCipher,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : AssistantConversationRepository {

    override suspend fun create(
        title: String,
        createdAtEpochMillis: Long
    ): StoredAssistantConversation = withContext(ioDispatcher) {
        val normalizedTitle = title.trim().take(MAX_TITLE_CHARS)
        require(normalizedTitle.isNotBlank()) { "Conversation title must not be blank." }
        require(createdAtEpochMillis > 0) { "Conversation creation time must be positive." }
        val id = UUID.randomUUID().toString()
        dao.insertConversation(
            AssistantConversationEntity(
                id = id,
                createdAtEpochMillis = createdAtEpochMillis,
                updatedAtEpochMillis = createdAtEpochMillis,
                encryptedMetadata = cipher.encryptConversation(id, normalizedTitle, createdAtEpochMillis)
            )
        )
        StoredAssistantConversation(id, normalizedTitle, createdAtEpochMillis, createdAtEpochMillis, 0)
    }

    override suspend fun append(
        conversationId: String,
        message: StoredAssistantMessage
    ): StoredAssistantConversationDetail = withContext(ioDispatcher) {
        val current = dao.getConversation(conversationId)
            ?: throw IllegalArgumentException("Conversation does not exist.")
        val sequence = (dao.latestSequence(conversationId) ?: 0) + 1
        val updatedAt = maxOf(current.updatedAtEpochMillis, message.createdAtEpochMillis)
        dao.append(
            conversation = current.copy(updatedAtEpochMillis = updatedAt),
            message = AssistantMessageEntity(
                id = message.id,
                conversationId = conversationId,
                sequence = sequence,
                createdAtEpochMillis = message.createdAtEpochMillis,
                encryptedPayload = cipher.encryptMessage(conversationId, sequence, message)
            )
        )
        requireNotNull(getDetail(conversationId))
    }

    override suspend fun updateMessageState(
        conversationId: String,
        messageId: String,
        state: StoredAssistantMessageState,
        updatedAtEpochMillis: Long
    ): StoredAssistantConversationDetail = withContext(ioDispatcher) {
        val conversation = dao.getConversation(conversationId)
            ?: throw IllegalArgumentException("Conversation does not exist.")
        val entity = dao.getMessages(conversationId).firstOrNull { it.id == messageId }
            ?: throw IllegalArgumentException("Conversation message does not exist.")
        val message = cipher.decryptMessage(conversationId, messageId, entity.sequence, entity.encryptedPayload)
            .copy(state = state)
        dao.updateMessageAndConversation(
            conversation = conversation.copy(
                updatedAtEpochMillis = maxOf(conversation.updatedAtEpochMillis, updatedAtEpochMillis)
            ),
            message = entity.copy(
                encryptedPayload = cipher.encryptMessage(conversationId, entity.sequence, message)
            )
        )
        requireNotNull(getDetail(conversationId))
    }


    override suspend fun finishTurn(
        conversationId: String,
        userMessageId: String,
        terminalMessages: List<StoredAssistantMessage>,
        userMessageState: StoredAssistantMessageState,
        finishedAtEpochMillis: Long
    ): StoredAssistantConversationDetail = withContext(ioDispatcher) {
        require(userMessageState == StoredAssistantMessageState.COMPLETE ||
            userMessageState == StoredAssistantMessageState.FAILED)
        require(finishedAtEpochMillis > 0)
        require(terminalMessages.all {
            it.role != com.irminsul.codex.domain.assistant.StoredAssistantMessageRole.USER &&
                it.state == StoredAssistantMessageState.COMPLETE
        })
        require(terminalMessages.map { it.id }.distinct().size == terminalMessages.size)
        require(terminalMessages.none { it.id == userMessageId })

        val conversation = dao.getConversation(conversationId)
            ?: throw IllegalArgumentException("Conversation does not exist.")
        val userEntity = dao.getMessages(conversationId).firstOrNull { it.id == userMessageId }
            ?: throw IllegalArgumentException("Pending user message does not exist.")
        val userMessage = cipher.decryptMessage(
            conversationId,
            userMessageId,
            userEntity.sequence,
            userEntity.encryptedPayload
        )
        require(userMessage.role == com.irminsul.codex.domain.assistant.StoredAssistantMessageRole.USER)
        require(userMessage.state == StoredAssistantMessageState.PENDING) {
            "Only a pending user message can be finished."
        }

        val firstSequence = (dao.latestSequence(conversationId) ?: 0) + 1
        val terminalEntities = terminalMessages.mapIndexed { index, message ->
            val sequence = firstSequence + index
            AssistantMessageEntity(
                id = message.id,
                conversationId = conversationId,
                sequence = sequence,
                createdAtEpochMillis = message.createdAtEpochMillis,
                encryptedPayload = cipher.encryptMessage(conversationId, sequence, message)
            )
        }
        val updatedAt = maxOf(
            conversation.updatedAtEpochMillis,
            finishedAtEpochMillis,
            terminalMessages.maxOfOrNull { it.createdAtEpochMillis } ?: finishedAtEpochMillis
        )
        dao.finishTurn(
            conversation = conversation.copy(updatedAtEpochMillis = updatedAt),
            completedUserMessage = userEntity.copy(
                encryptedPayload = cipher.encryptMessage(
                    conversationId,
                    userEntity.sequence,
                    userMessage.copy(state = userMessageState)
                )
            ),
            terminalMessages = terminalEntities
        )
        requireNotNull(getDetail(conversationId))
    }

    override suspend fun list(): List<StoredAssistantConversation> = withContext(ioDispatcher) {
        dao.getConversations().map { entity ->
            val metadata = cipher.decryptConversation(entity.id, entity.encryptedMetadata)
            if (metadata.createdAtEpochMillis != entity.createdAtEpochMillis) {
                throw SecurityException("Conversation metadata failed integrity validation.")
            }
            StoredAssistantConversation(
                id = entity.id,
                title = metadata.title,
                createdAtEpochMillis = entity.createdAtEpochMillis,
                updatedAtEpochMillis = entity.updatedAtEpochMillis,
                messageCount = dao.messageCount(entity.id)
            )
        }
    }


    override suspend fun recentMessages(limit: Int): List<StoredAssistantConversationMessage> =
        withContext(ioDispatcher) {
            require(limit in 1..MAX_RETRIEVAL_SCAN_LIMIT)
            val rows = dao.getRecentMessages(limit)
            val titles = mutableMapOf<String, String>()
            rows.mapNotNull { row ->
                val title = titles[row.conversationId] ?: run {
                    val conversation = dao.getConversation(row.conversationId)
                        ?: throw SecurityException("Conversation disappeared during retrieval.")
                    val metadata = cipher.decryptConversation(
                        conversation.id,
                        conversation.encryptedMetadata
                    )
                    if (metadata.createdAtEpochMillis != conversation.createdAtEpochMillis) {
                        throw SecurityException("Conversation metadata failed integrity validation.")
                    }
                    metadata.title.also { titles[row.conversationId] = it }
                }
                val message = cipher.decryptMessage(
                    row.conversationId, row.id, row.sequence, row.encryptedPayload
                )
                if (message.createdAtEpochMillis != row.createdAtEpochMillis) {
                    throw SecurityException("Conversation message metadata failed integrity validation.")
                }
                if (message.state != StoredAssistantMessageState.COMPLETE ||
                    message.role == StoredAssistantMessageRole.TOOL_ACTIVITY
                ) return@mapNotNull null
                StoredAssistantConversationMessage(row.conversationId, title, message)
            }
        }

    override suspend fun allMessagesForSemanticIndex(
        pageSize: Int
    ): List<StoredAssistantConversationMessage> = withContext(ioDispatcher) {
        require(pageSize in 1..AssistantConversationRepository.MAX_SEMANTIC_INDEX_PAGE_SIZE)
        val titles = mutableMapOf<String, String>()
        dao.getAllMessagesPaged(pageSize).mapNotNull { row ->
            val title = titles[row.conversationId] ?: run {
                val conversation = dao.getConversation(row.conversationId)
                    ?: throw SecurityException("Conversation disappeared during semantic-index scan.")
                val metadata = cipher.decryptConversation(
                    conversation.id,
                    conversation.encryptedMetadata
                )
                if (metadata.createdAtEpochMillis != conversation.createdAtEpochMillis) {
                    throw SecurityException("Conversation metadata failed integrity validation.")
                }
                metadata.title.also { titles[row.conversationId] = it }
            }
            val message = cipher.decryptMessage(
                row.conversationId, row.id, row.sequence, row.encryptedPayload
            )
            if (message.createdAtEpochMillis != row.createdAtEpochMillis) {
                throw SecurityException("Conversation message metadata failed integrity validation.")
            }
            if (message.state != StoredAssistantMessageState.COMPLETE ||
                message.role == StoredAssistantMessageRole.TOOL_ACTIVITY
            ) return@mapNotNull null
            StoredAssistantConversationMessage(row.conversationId, title, message)
        }
    }

    override suspend fun findMessage(messageId: String): StoredAssistantConversationMessage? =
        withContext(ioDispatcher) {
            val row = dao.getMessageById(messageId) ?: return@withContext null
            val conversation = dao.getConversation(row.conversationId)
                ?: throw SecurityException("Conversation disappeared during exact message lookup.")
            val metadata = cipher.decryptConversation(
                conversation.id,
                conversation.encryptedMetadata
            )
            if (metadata.createdAtEpochMillis != conversation.createdAtEpochMillis) {
                throw SecurityException("Conversation metadata failed integrity validation.")
            }
            val message = cipher.decryptMessage(
                row.conversationId,
                row.id,
                row.sequence,
                row.encryptedPayload
            )
            if (message.createdAtEpochMillis != row.createdAtEpochMillis) {
                throw SecurityException("Conversation message metadata failed integrity validation.")
            }
            if (message.state != StoredAssistantMessageState.COMPLETE ||
                message.role == StoredAssistantMessageRole.TOOL_ACTIVITY
            ) return@withContext null
            StoredAssistantConversationMessage(
                conversationId = conversation.id,
                conversationTitle = metadata.title,
                message = message
            )
        }

    override suspend fun get(conversationId: String): StoredAssistantConversationDetail? =
        withContext(ioDispatcher) { getDetail(conversationId) }

    override suspend fun delete(conversationId: String) = withContext(ioDispatcher) {
        dao.deleteConversation(conversationId)
        Unit
    }

    private suspend fun getDetail(id: String): StoredAssistantConversationDetail? {
        val entity = dao.getConversation(id) ?: return null
        val metadata = cipher.decryptConversation(entity.id, entity.encryptedMetadata)
        if (metadata.createdAtEpochMillis != entity.createdAtEpochMillis) {
            throw SecurityException("Conversation metadata failed integrity validation.")
        }
        val messages = dao.getMessages(id).map { row ->
            cipher.decryptMessage(id, row.id, row.sequence, row.encryptedPayload).also { message ->
                if (message.createdAtEpochMillis != row.createdAtEpochMillis) {
                    throw SecurityException("Conversation message metadata failed integrity validation.")
                }
            }
        }
        return StoredAssistantConversationDetail(
            conversation = StoredAssistantConversation(
                id = entity.id,
                title = metadata.title,
                createdAtEpochMillis = entity.createdAtEpochMillis,
                updatedAtEpochMillis = entity.updatedAtEpochMillis,
                messageCount = messages.size
            ),
            messages = messages
        )
    }

    companion object {
        const val MAX_TITLE_CHARS = 80
        const val MAX_RETRIEVAL_SCAN_LIMIT = 200
    }
}
