package com.irminsul.codex.integration.assistant

import com.irminsul.codex.domain.assistant.AssistantExecutionAuthorization
import com.irminsul.codex.domain.assistant.AssistantExecutionAuthorizer
import com.irminsul.codex.domain.assistant.AssistantProviderCredentialRepository
import com.irminsul.codex.domain.assistant.AssistantProviderDescriptor
import com.irminsul.codex.domain.assistant.AssistantProviderRegistry
import com.irminsul.codex.domain.assistant.AssistantProviderSettingsRepository
import com.irminsul.codex.domain.assistant.AssistantTransport
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultAssistantTransportFactoryTest {
    private val settings = EmptySettings()
    private val credentials = EmptyCredentials()
    private val authorizer = AssistantExecutionAuthorizer {
        AssistantExecutionAuthorization.Allowed
    }

    @Test
    fun routesEveryOpenAiCompatibleProviderToCompatibleAdapter() {
        val ids = setOf("openai-compatible", "openai", "gemini", "deepseek", "openrouter")

        ids.forEach { providerId ->
            val transport = create(providerId)
            assertTrue(
                "$providerId should use the OpenAI-compatible adapter",
                transport is OpenAiCompatibleAssistantTransport
            )
        }
    }

    @Test
    fun routesClaudeToNativeAnthropicAdapter() {
        assertTrue(create("claude") is AnthropicAssistantTransport)
    }

    private fun create(providerId: String): AssistantTransport {
        val descriptor: AssistantProviderDescriptor =
            requireNotNull(AssistantProviderRegistry.get(providerId))
        return DefaultAssistantTransportFactory.create(
            descriptor,
            settings,
            credentials,
            authorizer
        )
    }

    private class EmptySettings : AssistantProviderSettingsRepository {
        override suspend fun loadConfiguration() = null
        override suspend fun hasCurrentConsent(
            configuration: com.irminsul.codex.domain.assistant.AssistantProviderConfiguration
        ) = false
        override suspend fun saveConfiguration(
            configuration: com.irminsul.codex.domain.assistant.AssistantProviderConfiguration
        ) = Unit
        override suspend fun grantConsent(
            configuration: com.irminsul.codex.domain.assistant.AssistantProviderConfiguration
        ) = Unit
        override suspend fun revokeConsent() = Unit
    }

    private class EmptyCredentials : AssistantProviderCredentialRepository {
        override suspend fun getApiKey(providerId: String): String? = null
        override suspend fun hasApiKey(providerId: String) = false
        override suspend fun saveApiKey(providerId: String, apiKey: String) = Unit
        override suspend fun clearApiKey(providerId: String) = Unit
    }
}
