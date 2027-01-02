package com.irminsul.codex.domain.assistant

/** Provider configuration and consent persistence contract. Implementations own disk I/O. */
interface AssistantProviderSettingsRepository {
    suspend fun loadConfiguration(): AssistantProviderConfiguration?
    suspend fun hasCurrentConsent(configuration: AssistantProviderConfiguration): Boolean
    suspend fun saveConfiguration(configuration: AssistantProviderConfiguration)
    suspend fun grantConsent(configuration: AssistantProviderConfiguration)
    suspend fun revokeConsent()
}

/** Secret material is short-lived and never serialized or included in logs. */
class AssistantProviderCredentialSnapshot internal constructor(
    internal val apiKey: String,
    val generationReference: String
) {
    override fun toString(): String = "AssistantProviderCredentialSnapshot(generationReference=$generationReference)"
}

/** Secret operations stay behind an integration-owned implementation. */
interface AssistantProviderCredentialRepository {
    suspend fun getApiKey(providerId: String): String?
    suspend fun hasApiKey(providerId: String): Boolean
    suspend fun saveApiKey(providerId: String, apiKey: String)
    suspend fun clearApiKey(providerId: String)
    /** Opaque non-secret generation reference; changes whenever the saved credential changes. */
    suspend fun getCredentialGenerationReference(providerId: String): String? = null
    /** Implementations should resolve the key and generation under one lock. */
    suspend fun getCredentialSnapshot(providerId: String): AssistantProviderCredentialSnapshot? {
        val key = getApiKey(providerId) ?: return null
        val generation = getCredentialGenerationReference(providerId) ?: return null
        return AssistantProviderCredentialSnapshot(key, generation)
    }
}


/** Provider model catalogue access. Network implementations live in the integration layer. */
data class AssistantProviderModel(
    val id: String,
    val displayName: String
)

interface AssistantProviderModelCatalog {
    suspend fun loadModels(providerId: String, endpoint: String, apiKey: String): List<AssistantProviderModel>
}
