package com.irminsul.codex.domain.vault

import org.junit.Assert.*
import org.junit.Test

class VaultVisualAnalysisContractTest {
    private val source = VaultExtractionSource(
        documentId = "drawing-1",
        displayName = "drawing.pdf",
        mimeType = "application/pdf",
        revision = "sha256:abc",
        sizeBytes = 4096
    )
    private val target = VaultVisualAnalysisTarget(
        page = 2,
        region = VaultSourceLocation(
            page = 2,
            regionLeft = 10,
            regionTop = 20,
            regionRight = 200,
            regionBottom = 300,
            coordinateSpace = "rendered-pixel",
            coordinateWidth = 1200,
            coordinateHeight = 1600
        )
    )

    private fun consent(
        revision: String = source.revision,
        targets: List<VaultVisualAnalysisTarget> = listOf(target)
    ) = VaultVisualAnalysisConsent(
        consentId = "consent-1",
        sourceDocumentId = source.documentId,
        sourceRevision = revision,
        providerId = "provider-a",
        modelId = "vision-model",
        destinationEndpoint = "https://provider-a.example/v1",
        task = "Explain the selected engineering drawing region",
        targets = targets,
        issuedAtEpochMillis = 1_800_000_000_000
    )

    @Test fun genericImageSupportDoesNotImplySpecialistCapabilities() {
        val capabilities = VaultVisualAnalysisCapabilities(
            supportsImages = true,
            supportsPdfPages = false,
            maxImageBytes = 2_000_000,
            maxImagePixels = 12_000_000,
            maxPagesPerRequest = 1,
            maxOutputCharacters = 20_000
        )
        assertFalse(capabilities.supports(VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS))
        assertFalse(capabilities.supports(VaultVisualAnalysisProfile.ENGINEERING_DRAWING))
        assertFalse(capabilities.supports(VaultVisualAnalysisProfile.HANDWRITTEN_NOTES))
        assertFalse(capabilities.supports(VaultVisualAnalysisProfile.VISUALLY_RICH_SCREENSHOT))
    }

    @Test fun specializedProfilesRequireTheirDeclaredCapabilities() {
        val capabilities = VaultVisualAnalysisCapabilities(
            supportsImages = true,
            supportsPdfPages = true,
            supportsMathematicalNotation = true,
            supportsLatexOutput = true,
            supportsHandwriting = true,
            supportedHandwritingScripts = setOf("Latin"),
            supportsEngineeringDrawings = true,
            supportsSpatialRelationships = true,
            supportsTables = true,
            supportsCharts = true,
            supportsPageLayout = true,
            supportsMultiPageContext = true,
            maxImageBytes = 5_000_000,
            maxImagePixels = 20_000_000,
            maxPagesPerRequest = 8,
            maxOutputCharacters = 50_000
        )
        assertTrue(capabilities.supports(VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS))
        assertTrue(capabilities.supports(VaultVisualAnalysisProfile.ENGINEERING_DRAWING))
        assertTrue(capabilities.supports(VaultVisualAnalysisProfile.HANDWRITTEN_NOTES))
        assertTrue(capabilities.supports(VaultVisualAnalysisProfile.VISUALLY_RICH_SCREENSHOT))
    }


    @Test fun handwrittenMathCapabilityDoesNotImplyGeneralHandwritingTranscription() {
        val capabilities = VaultVisualAnalysisCapabilities(
            supportsImages = true,
            supportsPdfPages = true,
            supportsMathematicalNotation = true,
            supportsLatexOutput = true,
            supportsHandwriting = false,
            supportsHandwrittenMathematics = true,
            maxImageBytes = 2_000_000,
            maxImagePixels = 12_000_000,
            maxPagesPerRequest = 1,
            maxOutputCharacters = 20_000
        )

        assertTrue(capabilities.supports(VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS))
        assertFalse(capabilities.supports(VaultVisualAnalysisProfile.HANDWRITTEN_NOTES))
    }

    @Test fun requestRequiresConsentBoundToExactSourceAndDestination() {
        val request = VaultVisualAnalysisRequest(
            source = source,
            profile = VaultVisualAnalysisProfile.ENGINEERING_DRAWING,
            task = "Explain the selected engineering drawing region",
            targets = listOf(target),
            providerId = "provider-a",
            modelId = "vision-model",
            maxOutputCharacters = 10_000,
            consent = consent()
        )
        assertEquals(source.revision, request.consent.sourceRevision)
        assertEquals(listOf(target), request.consent.targets)
        assertEquals("https://provider-a.example/v1", request.consent.destinationEndpoint)
    }

    @Test fun requestRejectsConsentForDifferentRevisionOrRegion() {
        assertThrows(IllegalArgumentException::class.java) {
            VaultVisualAnalysisRequest(
                source, VaultVisualAnalysisProfile.ENGINEERING_DRAWING,
                "Explain the selected engineering drawing region", listOf(target),
                "provider-a", "vision-model", 10_000, consent(revision = "sha256:old")
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            VaultVisualAnalysisRequest(
                source, VaultVisualAnalysisProfile.ENGINEERING_DRAWING,
                "Explain the selected engineering drawing region", listOf(target),
                "provider-a", "vision-model", 10_000,
                consent(targets = listOf(VaultVisualAnalysisTarget(page = 1)))
            )
        }
    }


    @Test fun consentRequiresAnHttpsDestinationEndpoint() {
        assertThrows(IllegalArgumentException::class.java) {
            consent().copy(destinationEndpoint = "http://insecure.example/v1")
        }
    }

    @Test fun targetRejectsInvalidOrIncompleteRegionBounds() {
        assertThrows(IllegalArgumentException::class.java) {
            VaultVisualAnalysisTarget(
                page = 1,
                region = VaultSourceLocation(regionLeft = 1, regionTop = 2, regionRight = 3)
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            VaultVisualAnalysisTarget(
                page = 1,
                region = VaultSourceLocation(regionLeft = 10, regionTop = 2, regionRight = 3, regionBottom = 8)
            )
        }
    }
}
