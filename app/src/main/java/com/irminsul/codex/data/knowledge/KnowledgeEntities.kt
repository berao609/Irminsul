package com.irminsul.codex.data.knowledge

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room stores opaque identity, ordering metadata, and an authenticated encrypted
 * payload. Names, descriptions, entity type, and provenance stay encrypted.
 */
@Entity(tableName = "knowledge_entities")
data class KnowledgeEntityRecord(
    @PrimaryKey val id: String,
    val updatedAtEpochMillis: Long,
    val encryptedPayload: String
)

/**
 * Endpoint IDs are retained as indexed relational metadata so SQLite can
 * enforce referential integrity and answer adjacency queries. Relationship
 * semantics and provenance remain in encryptedPayload.
 */
@Entity(
    tableName = "knowledge_relationships",
    foreignKeys = [
        ForeignKey(
            entity = KnowledgeEntityRecord::class,
            parentColumns = ["id"],
            childColumns = ["fromEntityId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = KnowledgeEntityRecord::class,
            parentColumns = ["id"],
            childColumns = ["toEntityId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["fromEntityId"]),
        Index(value = ["toEntityId"]),
        Index(value = ["recordedAtEpochMillis"])
    ]
)
data class KnowledgeRelationshipRecord(
    @PrimaryKey val id: String,
    val fromEntityId: String,
    val toEntityId: String,
    val recordedAtEpochMillis: Long,
    val validFromEpochMillis: Long,
    val validUntilEpochMillis: Long?,
    val encryptedPayload: String
)
