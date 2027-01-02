package com.irminsul.codex.domain.agent

import kotlinx.coroutines.flow.Flow

/**
 * Persists user enablement independently of catalogue metadata and manifest versions.
 * An absent row means the current manifest default applies.
 */
interface AgentSpecialistPreferenceRepository {
    suspend fun getPreference(specialistId: String): AgentSpecialistPreference?
    fun observePreferences(): Flow<List<AgentSpecialistPreference>>

    /** Required baseline entries are rejected, even if a caller tries to persist false. */
    suspend fun setEnabled(
        manifest: AgentSpecialistManifest,
        enabled: Boolean,
        updatedAtEpochMillis: Long
    )

    /** Removes an explicit override and returns the entry to its current manifest default. */
    suspend fun clearOverride(manifest: AgentSpecialistManifest)
}
