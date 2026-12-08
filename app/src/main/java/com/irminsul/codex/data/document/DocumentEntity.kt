package com.irminsul.codex.data.document

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "documents", indices = [Index(value = ["importedAtEpochMillis"])])
data class DocumentEntity(
    @PrimaryKey val id: String,
    val importedAtEpochMillis: Long,
    val encryptedPayload: String
)
