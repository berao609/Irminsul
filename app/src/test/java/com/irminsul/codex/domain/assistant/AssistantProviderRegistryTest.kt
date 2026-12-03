package com.irminsul.codex.domain.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantProviderRegistryTest {
    @Test
    fun registersSupportedProviderIdentities() {
        val expected = setOf("openai-compatible", "openai", "gemini", "deepseek", "openrouter", "claude")
        assertEquals(expected, AssistantProviderRegistry.all().map { it.id }.toSet())
    }

    @Test
    fun providerDescriptorsHaveValidHttpsDefaults() {
        AssistantProviderRegistry.all().forEach { provider ->
            assertTrue(provider.defaultEndpoint.startsWith("https://"))
            assertNotNull(provider.displayName)
        }
    }

    @Test
    fun compatibleProvidersAreSeparatedFromNativeClaudeTransport() {
        val compatible = AssistantProviderRegistry.compatibleWith(
            AssistantProviderTransportKind.OPENAI_COMPATIBLE
        ).map { it.id }.toSet()
        val native = AssistantProviderRegistry.compatibleWith(
            AssistantProviderTransportKind.ANTHROPIC_NATIVE
        ).map { it.id }.toSet()

        assertEquals(setOf("openai-compatible", "openai", "gemini", "deepseek", "openrouter"), compatible)
        assertEquals(setOf("claude"), native)
        assertFalse(compatible.containsAll(native))
    }

    @Test
    fun exposesToolCallingCapabilityForRegisteredProviders() {
        AssistantProviderRegistry.all().forEach { provider ->
            assertTrue(AssistantProviderRegistry.supports(provider.id, AssistantProviderCapability.CHAT))
            assertTrue(AssistantProviderRegistry.supports(provider.id, AssistantProviderCapability.TOOL_CALLING))
        }
        assertFalse(AssistantProviderRegistry.supports("missing-provider", AssistantProviderCapability.CHAT))
    }

    @Test
    fun unknownProviderLookupReturnsNull() {
        assertNull(AssistantProviderRegistry.get("not-registered"))
    }
}
