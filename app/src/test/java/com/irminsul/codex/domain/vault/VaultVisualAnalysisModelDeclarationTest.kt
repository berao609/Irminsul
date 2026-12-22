package com.irminsul.codex.domain.vault

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class VaultVisualAnalysisModelDeclarationTest {
    private val capabilities = VaultVisualAnalysisCapabilities(
        supportsImages = true,
        supportsPdfPages = true,
        supportsMathematicalNotation = true,
        supportsLatexOutput = true,
        supportsMultiPageContext = true,
        maxImageBytes = 1024,
        maxImagePixels = 1_000_000,
        maxPagesPerRequest = 3,
        maxOutputCharacters = 5000
    )

    private fun qualification() = VaultMathRecognitionQualification(
        qualificationId = "provider-a/model-exact-1@v1/math",
        providerId = "provider-a",
        modelId = "model-exact-1",
        modelVersion = "v1",
        profile = VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS,
        corpusId = "heldout-math",
        corpusVersion = "1",
        corpusManifestSha256 = "a".repeat(64),
        metrics = VaultMathRecognitionProfileMetrics(
            VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, 200, 195, 0, 0.975, 0.01, 0.94
        ),
        thresholds = VaultMathRecognitionAcceptanceThresholds(100, 0.9, 0.05, 0.05, 0.85),
        evaluatedAtEpochMillis = 1000,
        expiresAtEpochMillis = 2000
    )

    private val declaration = VaultVisualAnalysisModelDeclaration(
        providerId = "provider-a",
        modelId = "model-exact-1",
        capabilities = capabilities,
        evidence = "Provider model metadata plus a reviewed capability fixture",
        verifiedAtEpochMillis = 1000,
        expiresAtEpochMillis = 2000,
        mathQualifications = mapOf(VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS to qualification())
    )
    private val page = VaultVisualPagePayload(
        1, "image/jpeg", 100, 100, ByteArray(100), "sha256:revision"
    )

    @Test fun declarationMatchesOnlyExactProviderAndModel() {
        assertTrue(declaration.supports(
            "provider-a", "model-exact-1", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS,
            listOf(page), 1000, 1500
        ))
        assertFalse(declaration.supports(
            "provider-b", "model-exact-1", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS,
            listOf(page), 1000, 1500
        ))
        assertFalse(declaration.supports(
            "provider-a", "model-exact-1-preview", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS,
            listOf(page), 1000, 1500
        ))
    }

    @Test fun expiredOrNotYetVerifiedDeclarationsAreRejected() {
        assertFalse(declaration.isCurrentAt(999))
        assertTrue(declaration.isCurrentAt(1000))
        assertFalse(declaration.isCurrentAt(2000))
    }

    @Test fun imageSupportDoesNotGrantSpecialistProfile() {
        val generic = declaration.copy(capabilities = capabilities.copy(
            supportsMathematicalNotation = false,
            supportsLatexOutput = false
        ))
        assertFalse(generic.supports(
            "provider-a", "model-exact-1", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS,
            listOf(page), 1000, 1500
        ))
    }

    @Test fun handwrittenMathAndChartDiagramProfilesRequireTheirOwnEvidence() {
        val math = capabilities.copy(
            supportsHandwriting = true,
            supportsHandwrittenMathematics = true
        )
        assertTrue(math.supports(VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS))
        assertFalse(capabilities.supports(VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS))

        val charts = capabilities.copy(
            supportsCharts = true,
            supportsDiagrams = true,
            supportsSpatialRelationships = true
        )
        assertTrue(charts.supports(VaultVisualAnalysisProfile.CHARTS))
        assertTrue(charts.supports(VaultVisualAnalysisProfile.DIAGRAMS))
        assertTrue(charts.supports(VaultVisualAnalysisProfile.CHARTS_AND_DIAGRAMS))
        assertFalse(capabilities.supports(VaultVisualAnalysisProfile.CHARTS))
        assertFalse(capabilities.supports(VaultVisualAnalysisProfile.DIAGRAMS))
        assertFalse(capabilities.supports(VaultVisualAnalysisProfile.CHARTS_AND_DIAGRAMS))
    }

    @Test fun mathRecognitionRequiresLatexOutputEvidence() {
        val noLatex = capabilities.copy(supportsLatexOutput = false)
        assertFalse(noLatex.supports(VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS))
        assertFalse(noLatex.copy(supportsHandwriting = true, supportsHandwrittenMathematics = true)
            .supports(VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS))
    }

    @Test fun requestLimitsArePartOfCapabilityNegotiation() {
        assertFalse(declaration.supports(
            "provider-a", "model-exact-1", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS,
            listOf(page.copy(bytes = ByteArray(1025))), 1000, 1500
        ))
        assertFalse(declaration.supports(
            "provider-a", "model-exact-1", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS,
            listOf(page.copy(width = 2000, height = 2000)), 1000, 1500
        ))
        assertFalse(declaration.supports(
            "provider-a", "model-exact-1", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS,
            listOf(page), 5001, 1500
        ))
    }

    @Test fun multiplePagesRequireExplicitMultiPageCapability() {
        val singlePage = declaration.copy(capabilities = capabilities.copy(supportsMultiPageContext = false))
        assertFalse(singlePage.supports(
            "provider-a", "model-exact-1", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS,
            listOf(page, page.copy(page = 2)), 1000, 1500
        ))
    }

    @Test fun missingCapabilityEvidenceIsRepresentedAsNoDeclaration() = runBlocking {
        val resolver = VaultVisualAnalysisCapabilityResolver { _, _ -> null }
        assertNull(resolver.resolve("provider-a", "unlisted-model"))
    }

    @Test fun mathCapabilityRequiresCurrentExactModelVersionQualification() {
        assertEquals("v1", declaration.qualifiedModelVersion(VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS))
        val expired = declaration.copy(
            mathQualifications = mapOf(
                VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS to qualification().copy(expiresAtEpochMillis = 1500)
            )
        )
        assertFalse(expired.supports(
            "provider-a", "model-exact-1", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS,
            listOf(page), 1000, 1500
        ))
        assertFalse(declaration.supports(
            "provider-a", "model-exact-1", VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS,
            listOf(page), 1000, 1500
        ))
    }

}
