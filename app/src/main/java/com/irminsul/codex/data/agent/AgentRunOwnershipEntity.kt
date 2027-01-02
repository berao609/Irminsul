package com.irminsul.codex.data.agent

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Operational lease metadata. ownerTokenHash is a one-way digest, never the bearer token.
 * A row is retained after release so fencingGeneration can never move backwards.
 */
@Entity(
    tableName = "agent_run_ownership",
    foreignKeys = [ForeignKey(
        entity = AgentRunRecord::class,
        parentColumns = ["id"],
        childColumns = ["runId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index(value = ["leaseExpiresAtEpochMillis"])]
)
data class AgentRunOwnershipRecord(
    @PrimaryKey val runId: String,
    val ownerTokenHash: String?,
    val fencingGeneration: Long,
    val leaseExpiresAtEpochMillis: Long,
    val heartbeatAtEpochMillis: Long
)
