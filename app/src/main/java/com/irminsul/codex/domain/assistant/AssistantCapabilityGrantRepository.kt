package com.irminsul.codex.domain.assistant

/** Result of admitting an effect while its capability grant is held against revocation. */
sealed interface AssistantCapabilityGrantAdmission<out T> {
    data class Admitted<T>(val value: T) : AssistantCapabilityGrantAdmission<T>
    data object Denied : AssistantCapabilityGrantAdmission<Nothing>
}

/**
 * Durable user grants for capability availability. Implementations should serialize
 * withActiveGrant with save/revoke so revocation either prevents admission or waits for
 * an already-admitted effect to finish.
 */
interface AssistantCapabilityGrantRepository {
    suspend fun loadAll(): List<AssistantCapabilityGrant>
    suspend fun save(grant: AssistantCapabilityGrant)
    suspend fun revoke(capabilityId: String)

    suspend fun <T> withActiveGrant(
        capabilityId: String,
        manifestVersion: String,
        requiredPermissions: Set<AssistantCapabilityPermission>,
        action: suspend () -> T
    ): AssistantCapabilityGrantAdmission<T> {
        val active = loadAll().any {
            it.capabilityId == capabilityId &&
                it.manifestVersion == manifestVersion &&
                it.permissions.containsAll(requiredPermissions)
        }
        return if (active) AssistantCapabilityGrantAdmission.Admitted(action())
        else AssistantCapabilityGrantAdmission.Denied
    }
}
