package com.irminsul.codex.data.vault

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "vault_visual_analysis_jobs",
    indices = [Index(value = ["status", "updatedAtEpochMillis"])]
)
data class VaultVisualAnalysisJobEntity(
    @PrimaryKey val jobId: String,
    val status: String,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val encryptedPayload: String
)
