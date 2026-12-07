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
        LIMIT :limit
        """
    )
    suspend fun getRecentConversations(limit: Int): List<AssistantConversationEntity>

    @Query("SELECT * FROM assistant_conversations WHERE id = :id")
    suspend fun getConversation(id: String): AssistantConversationEntity?

    @Query(
        """
        SELECT * FROM assistant_messages
        WHERE conversationId = :conversationId
        ORDER BY sequence ASC
        """
    )
    suspend fun getMessages(conversationId: String): List<AssistantMessageEntity>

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

    @Query("DELETE FROM assistant_conversations WHERE id = :id")
    suspend fun deleteConversation(id: String): Int
}
