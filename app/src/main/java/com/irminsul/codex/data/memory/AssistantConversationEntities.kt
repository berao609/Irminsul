package com.irminsul.codex.data.memory

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "assistant_conversations")
data class AssistantConversationEntity(
    @PrimaryKey val id: String,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val encryptedMetadata: String
)

@Entity(
    tableName = "assistant_messages",
    foreignKeys = [
        ForeignKey(
            entity = AssistantConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversationId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["conversationId", "sequence"], unique = true),
        Index(value = ["conversationId"])
    ]
)
data class AssistantMessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val sequence: Int,
    val createdAtEpochMillis: Long,
    val encryptedPayload: String
)
