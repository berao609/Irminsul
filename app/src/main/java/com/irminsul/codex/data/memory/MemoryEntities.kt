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
    val updatedAtEpochMillis: Long,
    val encryptedPayload: String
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
    val encryptedPayload: String
)

data class MemoryRecordWithRevisions(
    @Embedded val record: MemoryRecordEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "recordId"
    )
    val revisions: List<MemoryRevisionEntity>
)
