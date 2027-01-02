package com.irminsul.codex.integration.assistant

import com.irminsul.codex.domain.assistant.AssistantProviderConfiguration
import com.irminsul.codex.domain.assistant.AssistantProviderCredentialRepository
import com.irminsul.codex.domain.assistant.AssistantProviderSettingsRepository
import com.irminsul.codex.integration.security.AssistantProviderCredentialStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Adapts provider settings and the Keystore credential store to domain-owned contracts. */
class AssistantProviderSettingsRepositoryImpl(
    private val settingsStore: AssistantProviderSettingsStore,
    private val credentialStore: AssistantProviderCredentialStore,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : AssistantProviderSettingsRepository, AssistantProviderCredentialRepository {
    override suspend fun loadConfiguration(): AssistantProviderConfiguration? =
        withContext(ioDispatcher) { settingsStore.loadConfiguration() }

    override suspend fun hasCurrentConsent(configuration: AssistantProviderConfiguration): Boolean =
        withContext(ioDispatcher) { settingsStore.hasCurrentConsent(configuration) }

    override suspend fun saveConfiguration(configuration: AssistantProviderConfiguration) {
        AssistantProviderDispatchGate.withMutationLock {
            withContext(ioDispatcher) { settingsStore.saveConfiguration(configuration) }
        }
    }

    override suspend fun grantConsent(configuration: AssistantProviderConfiguration) {
        AssistantProviderDispatchGate.withMutationLock {
            withContext(ioDispatcher) { settingsStore.grantConsent(configuration) }
        }
    }

    override suspend fun revokeConsent() {
        AssistantProviderDispatchGate.withMutationLock {
            withContext(ioDispatcher) { settingsStore.revokeConsent() }
        }
    }

    override suspend fun getApiKey(providerId: String): String? =
        withContext(ioDispatcher) { credentialStore.getApiKey(providerId) }

    override suspend fun hasApiKey(providerId: String): Boolean =
        withContext(ioDispatcher) { !credentialStore.getApiKey(providerId).isNullOrBlank() }

    override suspend fun saveApiKey(providerId: String, apiKey: String) {
        AssistantProviderDispatchGate.withMutationLock {
            withContext(ioDispatcher) { credentialStore.saveApiKey(providerId, apiKey) }
        }
    }

    override suspend fun clearApiKey(providerId: String) {
        AssistantProviderDispatchGate.withMutationLock {
            withContext(ioDispatcher) { credentialStore.clearApiKey(providerId) }
        }
    }

    override suspend fun getCredentialGenerationReference(providerId: String): String? =
        withContext(ioDispatcher) { credentialStore.getCredentialGenerationReference(providerId) }

    override suspend fun getCredentialSnapshot(providerId: String): com.irminsul.codex.domain.assistant.AssistantProviderCredentialSnapshot? =
        withContext(ioDispatcher) {
            credentialStore.getCredentialSnapshot(providerId)?.let { (apiKey, generation) ->
                com.irminsul.codex.domain.assistant.AssistantProviderCredentialSnapshot(apiKey, generation)
            }
        }
}
