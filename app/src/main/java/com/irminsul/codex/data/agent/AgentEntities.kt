package com.irminsul.codex.data.agent

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "agent_profiles")
data class AgentProfileRecord(
    @PrimaryKey val id: String,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val encryptedPayload: String
)

@Entity(
    tableName = "agent_runs",
    foreignKeys = [ForeignKey(
        entity = AgentProfileRecord::class,
        parentColumns = ["id"],
        childColumns = ["agentId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index(value = ["agentId", "createdAtEpochMillis"])]
)
data class AgentRunRecord(
    @PrimaryKey val id: String,
    val agentId: String,
    val status: String,
    val createdAtEpochMillis: Long,
    val finishedAtEpochMillis: Long?,
    val encryptedPayload: String
)

@Entity(
    tableName = "agent_execution_steps",
    foreignKeys = [ForeignKey(
        entity = AgentRunRecord::class,
        parentColumns = ["id"],
        childColumns = ["runId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [
        Index(value = ["runId", "sequence"], unique = true),
        Index(value = ["runId", "toolCallId"], unique = true),
        Index(value = ["idempotencyKey"], unique = true)
    ]
)
data class AgentExecutionStepRecord(
    @PrimaryKey val id: String,
    val runId: String,
    val sequence: Int,
    val toolCallId: String,
    val idempotencyKey: String,
    val status: String,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val encryptedPayload: String,
    val resourceIdentitySha256: String?,
    val providerConfigurationFingerprintSha256: String?,
    val credentialGenerationReference: String?
)
