package com.irminsul.codex.domain.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class AssistantProviderConfigurationTest {
    @Test
    fun acceptsRegisteredProviderIdentities() {
        AssistantProviderRegistry.all().forEach { provider ->
            assertNull(AssistantProviderConfiguration(providerId = provider.id, endpoint = provider.defaultEndpoint, model = "model").validationError())
        }
    }

    @Test
    fun acceptsHttpsOpenAiCompatibleEndpointAndModel() {
        val configuration = AssistantProviderConfiguration(
            endpoint = "https://api.example.com/v1",
            model = "example-model"
        )
        assertNull(configuration.validationError())
    }

    @Test
    fun rejectsHttpEndpoint() {
        val configuration = AssistantProviderConfiguration(
            endpoint = "http://api.example.com/v1",
            model = "example-model"
        )
        assertNotNull(configuration.validationError())
    }

    @Test
    fun rejectsEndpointCredentialsQueryAndFragment() {
        listOf(
            "https://user:password@api.example.com/v1",
            "https://api.example.com/v1?token=secret",
            "https://api.example.com/v1#fragment"
        ).forEach { endpoint ->
            assertNotNull(
                AssistantProviderConfiguration(endpoint = endpoint, model = "example-model")
                    .validationError()
            )
        }
    }

    @Test
    fun rejectsBlankModelAndUnknownProvider() {
        assertNotNull(
            AssistantProviderConfiguration(
                endpoint = AssistantProviderConfiguration.DEFAULT_ENDPOINT,
                model = " "
            ).validationError()
        )
        assertNotNull(
            AssistantProviderConfiguration(
                providerId = "unregistered",
                endpoint = AssistantProviderConfiguration.DEFAULT_ENDPOINT,
                model = "example-model"
            ).validationError()
        )
    }

    @Test
    fun configurationFingerprintIsStableCanonicalAndSensitiveToEveryProviderField() {
        val original = AssistantProviderConfiguration(
            providerId = "openai", endpoint = "https://api.example.com/v1/", model = "model-a"
        )
        assertEquals(original.configurationFingerprintSha256(), original.copy(endpoint = "https://api.example.com/v1").configurationFingerprintSha256())
        assertNotNull(original.configurationFingerprintSha256().takeIf { it != original.copy(providerId = "gemini").configurationFingerprintSha256() })
        assertNotNull(original.configurationFingerprintSha256().takeIf { it != original.copy(endpoint = "https://other.example.com/v1").configurationFingerprintSha256() })
        assertNotNull(original.configurationFingerprintSha256().takeIf { it != original.copy(model = "model-b").configurationFingerprintSha256() })
        assertEquals(64, original.configurationFingerprintSha256().length)
    }

    @Test
    fun consentFingerprintChangesWhenEndpointOrModelChanges() {
        val original = AssistantProviderConfiguration(
            endpoint = "https://api.example.com/v1",
            model = "model-a"
        )
        val changedModel = original.copy(model = "model-b")
        val changedEndpoint = original.copy(endpoint = "https://other.example.com/v1")

        assertEquals(original.consentFingerprint(), original.copy(endpoint = "https://api.example.com/v1/").consentFingerprint())
        assertNotNull(original.consentFingerprint().takeIf { it != changedModel.consentFingerprint() })
        assertNotNull(original.consentFingerprint().takeIf { it != changedEndpoint.consentFingerprint() })
    }
}
