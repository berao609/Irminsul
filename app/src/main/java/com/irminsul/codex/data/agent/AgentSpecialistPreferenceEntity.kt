package com.irminsul.codex.data.agent

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Stores only user-owned enablement choices. Registry metadata and model credentials
 * are deliberately stored elsewhere.
 */
@Entity(tableName = "agent_specialist_preferences")
data class AgentSpecialistPreferenceEntity(
    @PrimaryKey val specialistId: String,
    val enabled: Boolean,
    val updatedAtEpochMillis: Long
)
