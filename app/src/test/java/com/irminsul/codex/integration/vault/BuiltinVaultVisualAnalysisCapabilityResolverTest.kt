package com.irminsul.codex.integration.vault

import com.irminsul.codex.domain.vault.VaultVisualAnalysisProfile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class BuiltinVaultVisualAnalysisCapabilityResolverTest {
    @Test fun resolvesOnlyTheExactVerifiedProviderModelPair() = runBlocking {
        val now = BuiltinVaultVisualAnalysisCapabilityResolver.VERIFIED_AT_EPOCH_MILLIS + 1
        val resolver = BuiltinVaultVisualAnalysisCapabilityResolver { now }

        val declaration = resolver.resolve("openrouter", "google/gemini-4-hydrogen")

        assertNotNull(declaration)
        assertTrue(declaration!!.capabilities.supportsImages)
        assertTrue(declaration.capabilities.supports(VaultVisualAnalysisProfile.GENERAL_DOCUMENT))
        assertFalse(declaration.capabilities.supports(VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS))
        assertFalse(declaration.capabilities.supports(VaultVisualAnalysisProfile.ENGINEERING_DRAWING))
        assertFalse(declaration.capabilities.supportsMultiPageContext)
        assertEquals(1, declaration.capabilities.maxPagesPerRequest)
        assertNull(resolver.resolve("openai", "google/gemini-4-hydrogen"))
        assertNull(resolver.resolve("openrouter", "google/gemini-4-hydrogen-preview"))
        assertNull(resolver.resolve("openrouter", "google/gemini-4-neon"))
        assertNotNull(resolver.resolve("openrouter", BuiltinVaultVisualAnalysisCapabilityResolver.CLAUDE_VISION_MODEL_ID))
    }

    @Test fun expiredCapabilityEvidenceFailsClosed() = runBlocking {
        val resolver = BuiltinVaultVisualAnalysisCapabilityResolver {
            BuiltinVaultVisualAnalysisCapabilityResolver.VERIFIED_AT_EPOCH_MILLIS +
                BuiltinVaultVisualAnalysisCapabilityResolver.EVIDENCE_TTL_MILLIS
        }

        assertNull(resolver.resolve("openrouter", "google/gemini-4-hydrogen"))
    }
}
