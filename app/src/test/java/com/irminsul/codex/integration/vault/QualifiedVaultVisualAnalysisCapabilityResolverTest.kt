package com.irminsul.codex.integration.vault

import com.irminsul.codex.domain.vault.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class QualifiedVaultVisualAnalysisCapabilityResolverTest {
    private val now = 1_800_000_000_000L

    private fun qualification(
        profile: VaultVisualAnalysisProfile = VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS,
        provider: String = "openrouter",
        model: String = "vendor/vision-model",
        modelVersion: String = "2026-12-20"
    ) = VaultMathRecognitionQualification(
        qualificationId = "$provider/$model@$modelVersion/${profile.name}",
        providerId = provider,
        modelId = model,
        modelVersion = modelVersion,
        profile = profile,
        corpusId = "heldout-math",
        corpusVersion = "1.0",
        corpusManifestSha256 = "a".repeat(64),
        metrics = VaultMathRecognitionProfileMetrics(profile, 500, 490, 0, 0.98, 0.01, 0.96),
        thresholds = VaultMathRecognitionAcceptanceThresholds(300, 0.95, 0.03, 0.02, 0.9),
        evaluatedAtEpochMillis = now - 1000,
        expiresAtEpochMillis = now + 86_400_000
    )

    private fun baseDeclaration() = VaultVisualAnalysisModelDeclaration(
        providerId = "openrouter",
        modelId = "vendor/vision-model",
        capabilities = VaultVisualAnalysisCapabilities(
            supportsImages = true,
            supportsPdfPages = true,
            maxImageBytes = 4_000_000,
            maxImagePixels = 12_000_000,
            maxPagesPerRequest = 3,
            maxOutputCharacters = 4_000
        ),
        evidence = "Exact model has verified generic image input; no specialist capability inferred.",
        verifiedAtEpochMillis = now - 1000,
        expiresAtEpochMillis = now + 86_400_000
    )

    @Test fun printedMathIsEnabledOnlyByExactHeldOutQualification() = runBlocking {
        val q = qualification()
        val resolver = QualifiedVaultVisualAnalysisCapabilityResolver(
            VaultVisualAnalysisCapabilityResolver { _, _ -> baseDeclaration() },
            VaultMathRecognitionQualificationStore { _, _, profile ->
                q.takeIf { profile == VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS }
            },
            { now }
        )

        val declaration = resolver.resolve("openrouter", "vendor/vision-model")!!

        assertTrue(declaration.supports(
            "openrouter", "vendor/vision-model", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS,
            listOf(page()), 1000, now
        ))
        assertFalse(declaration.supports(
            "openrouter", "vendor/vision-model", VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS,
            listOf(page()), 1000, now
        ))
        assertEquals("2026-12-20", declaration.qualifiedModelVersion(VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS))
    }

    @Test fun handwrittenMathRequiresItsOwnIndependentQualification() = runBlocking {
        val q = qualification(VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS)
        val resolver = QualifiedVaultVisualAnalysisCapabilityResolver(
            VaultVisualAnalysisCapabilityResolver { _, _ -> baseDeclaration() },
            VaultMathRecognitionQualificationStore { _, _, profile ->
                q.takeIf { profile == VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS }
            },
            { now }
        )

        val declaration = resolver.resolve("openrouter", "vendor/vision-model")!!

        assertFalse(declaration.supports(
            "openrouter", "vendor/vision-model", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS,
            listOf(page()), 1000, now
        ))
        assertTrue(declaration.supports(
            "openrouter", "vendor/vision-model", VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS,
            listOf(page()), 1000, now
        ))
        assertTrue(declaration.capabilities.supportsHandwrittenMathematics)
    }

    @Test fun expiredOrMismatchedQualificationNeverUpgradesTheBaseDeclaration() = runBlocking {
        val expired = qualification().copy(expiresAtEpochMillis = now)
        val wrongModel = qualification().copy(modelId = "vendor/other-model")
        val resolver = QualifiedVaultVisualAnalysisCapabilityResolver(
            VaultVisualAnalysisCapabilityResolver { _, _ -> baseDeclaration() },
            VaultMathRecognitionQualificationStore { _, _, _ -> expired },
            { now }
        )
        val mismatchedResolver = QualifiedVaultVisualAnalysisCapabilityResolver(
            VaultVisualAnalysisCapabilityResolver { _, _ -> baseDeclaration() },
            VaultMathRecognitionQualificationStore { _, _, _ -> wrongModel },
            { now }
        )

        val first = resolver.resolve("openrouter", "vendor/vision-model")!!
        val second = mismatchedResolver.resolve("openrouter", "vendor/vision-model")!!
        assertFalse(first.capabilities.supports(VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS))
        assertFalse(second.capabilities.supports(VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS))
    }

    @Test fun missingBaseModelDeclarationCannotBeUpgradedByQualification() = runBlocking {
        val q = qualification()
        val resolver = QualifiedVaultVisualAnalysisCapabilityResolver(
            VaultVisualAnalysisCapabilityResolver { _, _ -> null },
            VaultMathRecognitionQualificationStore { _, _, _ -> q },
            { now }
        )
        assertNull(resolver.resolve("openrouter", "vendor/vision-model"))
    }

    private fun page() = VaultVisualPagePayload(
        page = 1,
        mimeType = "image/jpeg",
        width = 100,
        height = 100,
        bytes = byteArrayOf(1, 2, 3),
        sourceRevision = "sha256:source"
    )
}
