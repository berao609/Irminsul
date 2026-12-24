package com.irminsul.codex.domain.assistant

/** Provider configuration and consent persistence contract. Implementations own disk I/O. */
interface AssistantProviderSettingsRepository {
    suspend fun loadConfiguration(): AssistantProviderConfiguration?
    suspend fun hasCurrentConsent(configuration: AssistantProviderConfiguration): Boolean
    suspend fun saveConfiguration(configuration: AssistantProviderConfiguration)
    suspend fun grantConsent(configuration: AssistantProviderConfiguration)
    suspend fun revokeConsent()
}

/** Secret operations stay behind an integration-owned implementation. */
interface AssistantProviderCredentialRepository {
    suspend fun getApiKey(providerId: String): String?
    suspend fun hasApiKey(providerId: String): Boolean
    suspend fun saveApiKey(providerId: String, apiKey: String)
    suspend fun clearApiKey(providerId: String)
    /** Opaque non-secret generation reference; changes whenever the saved credential changes. */
    suspend fun getCredentialGenerationReference(providerId: String): String? = null
}


/** Provider model catalogue access. Network implementations live in the integration layer. */
data class AssistantProviderModel(
    val id: String,
    val displayName: String
)

interface AssistantProviderModelCatalog {
    suspend fun loadModels(providerId: String, endpoint: String, apiKey: String): List<AssistantProviderModel>
}
