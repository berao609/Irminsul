package com.irminsul.codex.data.memory

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update

@Dao
interface AssistantConversationDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertConversation(conversation: AssistantConversationEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertMessage(message: AssistantMessageEntity)

    @Update
    suspend fun updateConversation(conversation: AssistantConversationEntity): Int

    @Update
    suspend fun updateMessage(message: AssistantMessageEntity): Int

    @Query(
        """
        SELECT * FROM assistant_conversations
        ORDER BY updatedAtEpochMillis DESC, id ASC
        """
    )
    suspend fun getConversations(): List<AssistantConversationEntity>

    @Query("SELECT * FROM assistant_conversations WHERE id = :id")
    suspend fun getConversation(id: String): AssistantConversationEntity?

    @Query(
        """
        SELECT * FROM assistant_messages
        ORDER BY createdAtEpochMillis DESC, sequence DESC, id ASC
        LIMIT :limit
        """
    )
    suspend fun getRecentMessages(limit: Int): List<AssistantMessageEntity>

    @Query(
        """
        SELECT * FROM assistant_messages
        WHERE conversationId = :conversationId
        ORDER BY sequence ASC
        """
    )
    suspend fun getMessages(conversationId: String): List<AssistantMessageEntity>

    @Query(
        """
        SELECT * FROM assistant_messages
        ORDER BY createdAtEpochMillis DESC, sequence DESC, id ASC
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun getMessagePage(limit: Int, offset: Int): List<AssistantMessageEntity>

    /** One read transaction spans the complete stable message scan. */
    @Transaction
    suspend fun getAllMessagesPaged(pageSize: Int): List<AssistantMessageEntity> {
        require(pageSize in 1..200)
        val result = mutableListOf<AssistantMessageEntity>()
        var offset = 0
        while (true) {
            val page = getMessagePage(pageSize, offset)
            result.addAll(page)
            if (page.size < pageSize) break
            offset += page.size
        }
        return result
    }

    @Query("SELECT * FROM assistant_messages WHERE id = :messageId")
    suspend fun getMessageById(messageId: String): AssistantMessageEntity?

    @Query("SELECT COUNT(*) FROM assistant_messages WHERE conversationId = :conversationId")
    suspend fun messageCount(conversationId: String): Int

    @Query("SELECT MAX(sequence) FROM assistant_messages WHERE conversationId = :conversationId")
    suspend fun latestSequence(conversationId: String): Int?

    @Transaction
    suspend fun append(
        conversation: AssistantConversationEntity,
        message: AssistantMessageEntity
    ) {
        require(conversation.id == message.conversationId)
        val expectedSequence = (latestSequence(conversation.id) ?: 0) + 1
        require(message.sequence == expectedSequence) {
            "Conversation message sequence changed before append."
        }
        insertMessage(message)
        check(updateConversation(conversation) == 1) {
            "Conversation disappeared while appending a message."
        }
    }

    @Transaction
    suspend fun updateMessageAndConversation(
        conversation: AssistantConversationEntity,
        message: AssistantMessageEntity
    ) {
        require(conversation.id == message.conversationId)
        check(updateMessage(message) == 1) { "Conversation message no longer exists." }
        check(updateConversation(conversation) == 1) { "Conversation no longer exists." }
    }

    @Transaction
    suspend fun finishTurn(
        conversation: AssistantConversationEntity,
        completedUserMessage: AssistantMessageEntity,
        terminalMessages: List<AssistantMessageEntity>
    ) {
        require(conversation.id == completedUserMessage.conversationId)
        require(terminalMessages.all { it.conversationId == conversation.id })
        require(terminalMessages.none { it.id == completedUserMessage.id })
        require(terminalMessages.map { it.id }.distinct().size == terminalMessages.size)
        val firstSequence = (latestSequence(conversation.id) ?: 0) + 1
        terminalMessages.forEachIndexed { index, message ->
            require(message.sequence == firstSequence + index) {
                "Conversation message sequence changed before turn completion."
            }
        }
        check(updateMessage(completedUserMessage) == 1) {
            "Pending user message no longer exists."
        }
        terminalMessages.forEach { message -> insertMessage(message) }
        check(updateConversation(conversation) == 1) {
            "Conversation disappeared while completing the turn."
        }
    }

    @Query("DELETE FROM assistant_conversations WHERE id = :id")
    suspend fun deleteConversation(id: String): Int
}
