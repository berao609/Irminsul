package com.irminsul.codex.data.document

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey val id: String,
    val importedAtEpochMillis: Long,
    val encryptedPayload: String
)
