package com.irminsul.codex.data.agent

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "agent_effect_reconciliation_receipts",
    foreignKeys = [ForeignKey(
        entity = AgentExecutionStepRecord::class,
        parentColumns = ["id"],
        childColumns = ["stepId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [
        Index(value = ["idempotencyKey", "observedAtEpochMillis"]),
        Index(value = ["stepId"]),
        Index(value = ["runId", "observedAtEpochMillis"])
    ]
)
data class AgentEffectReconciliationReceiptRecord(
    @PrimaryKey val observationId: String,
    val idempotencyKey: String,
    val runId: String,
    val stepId: String,
    val callId: String,
    val adapterId: String,
    val outcome: String,
    val observedAtEpochMillis: Long,
    val encryptedPayload: String,
    val adapterVersion: String?,
    val requestFingerprintSha256: String?,
    val resourceIdentitySha256: String?,
    val providerConfigurationFingerprintSha256: String?,
    val credentialGenerationReference: String?
)
