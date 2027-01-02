package com.irminsul.codex.integration.assistant

import com.irminsul.codex.domain.assistant.AssistantExecutionAuthorization
import com.irminsul.codex.domain.assistant.AssistantExecutionAuthorizer
import com.irminsul.codex.domain.assistant.AssistantExecutionBlockReason
import com.irminsul.codex.integration.security.AssistantProviderCredentialStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Re-checks persisted settings, key availability, and consent before each agent invocation. */
class AssistantProviderExecutionAuthorizer(
    private val settingsStore: AssistantProviderSettingsStore,
    private val credentialStore: AssistantProviderCredentialStore,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : AssistantExecutionAuthorizer {
    override suspend fun authorize(): AssistantExecutionAuthorization = withContext(ioDispatcher) {
        val configuration = settingsStore.loadConfiguration()
            ?: return@withContext AssistantExecutionAuthorization.Blocked(AssistantExecutionBlockReason.PROVIDER_NOT_CONFIGURED)
        if (configuration.validationError() != null) {
            return@withContext AssistantExecutionAuthorization.Blocked(AssistantExecutionBlockReason.INVALID_PROVIDER_CONFIGURATION)
        }
        if (!settingsStore.hasCurrentConsent(configuration)) {
            return@withContext AssistantExecutionAuthorization.Blocked(AssistantExecutionBlockReason.CONSENT_REQUIRED)
        }
        // Read the decrypted credential and its opaque generation under the store's
        // single lock. Separate key/generation reads could observe different rotations.
        val credential = try {
            credentialStore.getCredentialSnapshot(configuration.providerId)
        } catch (_: Exception) {
            return@withContext AssistantExecutionAuthorization.Blocked(AssistantExecutionBlockReason.CREDENTIAL_UNAVAILABLE)
        }
        if (credential == null || credential.first.isBlank() || credential.second.isBlank()) {
            return@withContext AssistantExecutionAuthorization.Blocked(AssistantExecutionBlockReason.API_KEY_MISSING)
        }
        AssistantExecutionAuthorization.Allowed
    }
}
