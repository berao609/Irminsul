package com.irminsul.codex.domain.assistant

/** Durable user grants for capability availability. Revoke removes access on next registry build. */
interface AssistantCapabilityGrantRepository {
    suspend fun loadAll(): List<AssistantCapabilityGrant>
    suspend fun save(grant: AssistantCapabilityGrant)
    suspend fun revoke(capabilityId: String)
}
