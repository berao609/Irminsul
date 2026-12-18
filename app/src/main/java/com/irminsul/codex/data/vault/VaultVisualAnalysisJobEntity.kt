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
    val sourceDocumentId: String,
    val sourceDisplayName: String,
    val sourceRelativePath: String,
    val sourceMimeType: String,
    val sourceRevision: String,
    val sourceSizeBytes: Long?,
    val providerId: String,
    val modelId: String,
    val task: String,
    val consentId: String,
    val destinationEndpoint: String,
    val consentIssuedAtEpochMillis: Long,
    val selectedPagesCsv: String,
    val status: String,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val errorCode: String?
)
