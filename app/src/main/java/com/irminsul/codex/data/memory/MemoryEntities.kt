package com.irminsul.codex.data.memory

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(tableName = "memory_records")
data class MemoryRecordEntity(
    @PrimaryKey val id: String,
    val schemaVersion: Int,
    val category: String,
    val content: String,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val sourceType: String,
    val sourceId: String?,
    val capturedAtEpochMillis: Long,
    val effectiveAtEpochMillis: Long?,
    val confidence: Float?,
    val status: String,
    val supersedesRecordId: String?
)

@Entity(
    tableName = "memory_revisions",
    primaryKeys = ["recordId", "revision"],
    foreignKeys = [
        ForeignKey(
            entity = MemoryRecordEntity::class,
            parentColumns = ["id"],
            childColumns = ["recordId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["recordId"])]
)
data class MemoryRevisionEntity(
    val recordId: String,
    val revision: Int,
    val content: String,
    val recordedAtEpochMillis: Long,
    val sourceType: String,
    val sourceId: String?,
    val capturedAtEpochMillis: Long,
    val effectiveAtEpochMillis: Long?,
    val confidence: Float?
)

data class MemoryRecordWithRevisions(
    @Embedded val record: MemoryRecordEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "recordId"
    )
    val revisions: List<MemoryRevisionEntity>
)
