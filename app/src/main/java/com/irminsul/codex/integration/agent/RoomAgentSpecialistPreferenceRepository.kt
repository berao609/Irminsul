package com.irminsul.codex.integration.agent

import com.irminsul.codex.data.agent.AgentSpecialistPreferenceDao
import com.irminsul.codex.data.agent.AgentSpecialistPreferenceEntity
import com.irminsul.codex.domain.agent.AgentSpecialistManifest
import com.irminsul.codex.domain.agent.AgentSpecialistPreference
import com.irminsul.codex.domain.agent.AgentSpecialistPreferenceRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class RoomAgentSpecialistPreferenceRepository(
    private val dao: AgentSpecialistPreferenceDao,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : AgentSpecialistPreferenceRepository {
    override suspend fun getPreference(specialistId: String): AgentSpecialistPreference? =
        withContext(ioDispatcher) {
            require(specialistId.isNotBlank())
            dao.get(specialistId)?.toDomain()
        }

    override fun observePreferences(): Flow<List<AgentSpecialistPreference>> =
        dao.observeAll().map { rows -> rows.map(AgentSpecialistPreferenceEntity::toDomain) }

    override suspend fun setEnabled(
        manifest: AgentSpecialistManifest,
        enabled: Boolean,
        updatedAtEpochMillis: Long
    ) = withContext(ioDispatcher) {
        require(manifest.isUserToggleable) {
            "Required baseline agents cannot be changed in Agent Library."
        }
        require(updatedAtEpochMillis >= 0)
        dao.upsert(
            AgentSpecialistPreferenceEntity(
                specialistId = manifest.id,
                enabled = enabled,
                updatedAtEpochMillis = updatedAtEpochMillis
            )
        )
    }

    override suspend fun clearOverride(manifest: AgentSpecialistManifest) = withContext(ioDispatcher) {
        require(manifest.isUserToggleable) {
            "Required baseline agents do not have user-toggleable overrides."
        }
        dao.delete(manifest.id)
        Unit
    }

    private fun AgentSpecialistPreferenceEntity.toDomain() =
        AgentSpecialistPreference(specialistId, enabled, updatedAtEpochMillis)
}
