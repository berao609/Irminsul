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
