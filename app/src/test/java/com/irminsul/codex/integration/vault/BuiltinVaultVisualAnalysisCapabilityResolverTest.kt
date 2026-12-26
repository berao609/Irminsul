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
        assertFalse(declaration.capabilities.supports(VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS))
        assertFalse(declaration.capabilities.supports(VaultVisualAnalysisProfile.HANDWRITTEN_NOTES))
        assertFalse(declaration.capabilities.supports(VaultVisualAnalysisProfile.CHARTS))
        assertFalse(declaration.capabilities.supports(VaultVisualAnalysisProfile.DIAGRAMS))
        assertFalse(declaration.capabilities.supports(VaultVisualAnalysisProfile.CHARTS_AND_DIAGRAMS))
        assertFalse(declaration.capabilities.supports(VaultVisualAnalysisProfile.ENGINEERING_DRAWING))
        assertFalse(declaration.capabilities.supports(VaultVisualAnalysisProfile.VISUALLY_RICH_SCREENSHOT))
        assertTrue(declaration.capabilities.supportsMultiPageContext)
        assertEquals(3, declaration.capabilities.maxPagesPerRequest)
        assertNull(resolver.resolve("openai", "google/gemini-4-hydrogen"))
        assertNull(resolver.resolve("openrouter", "google/gemini-4-hydrogen-preview"))
        assertNull(resolver.resolve("openrouter", "google/gemini-4-neon"))
        assertNotNull(resolver.resolve("openrouter", BuiltinVaultVisualAnalysisCapabilityResolver.CLAUDE_VISION_MODEL_ID))
    }

    @Test fun taskProfilesSeparateMathHandwritingAndChartDiagramRequests() {
        assertEquals(VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, profileForTask("Extract equations and LaTeX formulas"))
        assertEquals(VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS, profileForTask("Recognize handwritten mathematical equations"))
        assertEquals(VaultVisualAnalysisProfile.HANDWRITTEN_NOTES, profileForTask("Transcribe handwritten notes"))
        assertEquals(VaultVisualAnalysisProfile.CHARTS, profileForTask("Interpret this chart"))
        assertEquals(VaultVisualAnalysisProfile.DIAGRAMS, profileForTask("Interpret this diagram"))
        assertEquals(VaultVisualAnalysisProfile.DIAGRAMS, profileForTask("Interpret this flowchart"))
        assertEquals(VaultVisualAnalysisProfile.CHARTS_AND_DIAGRAMS, profileForTask("Interpret this chart and diagram"))
        assertEquals(VaultVisualAnalysisProfile.ENGINEERING_DRAWING, profileForTask("Read this engineering drawing"))
        assertEquals(VaultVisualAnalysisProfile.GENERAL_DOCUMENT, profileForTask("Summarize the page"))
    }

    @Test fun expiredCapabilityEvidenceFailsClosed() = runBlocking {
        val resolver = BuiltinVaultVisualAnalysisCapabilityResolver {
            BuiltinVaultVisualAnalysisCapabilityResolver.VERIFIED_AT_EPOCH_MILLIS +
                BuiltinVaultVisualAnalysisCapabilityResolver.EVIDENCE_TTL_MILLIS
        }

        assertNull(resolver.resolve("openrouter", "google/gemini-4-hydrogen"))
    }
}
