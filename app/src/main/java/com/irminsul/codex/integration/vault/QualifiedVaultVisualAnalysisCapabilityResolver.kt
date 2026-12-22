package com.irminsul.codex.integration.vault

import com.irminsul.codex.domain.vault.VaultMathRecognitionQualificationStore
import com.irminsul.codex.domain.vault.VaultVisualAnalysisCapabilityResolver
import com.irminsul.codex.domain.vault.VaultVisualAnalysisModelDeclaration
import com.irminsul.codex.domain.vault.VaultVisualAnalysisProfile

/**
 * Adds specialist math capabilities only when an independently evaluated, unexpired qualification
 * exists for the exact provider/model/profile. The wrapped resolver remains authoritative for
 * generic image limits and provider availability.
 */
class QualifiedVaultVisualAnalysisCapabilityResolver(
    private val delegate: VaultVisualAnalysisCapabilityResolver,
    private val qualifications: VaultMathRecognitionQualificationStore,
    private val clock: () -> Long = System::currentTimeMillis
) : VaultVisualAnalysisCapabilityResolver {
    override suspend fun resolve(
        providerId: String,
        modelId: String
    ): VaultVisualAnalysisModelDeclaration? {
        val base = delegate.resolve(providerId, modelId) ?: return null
        val now = clock()
        val eligible = listOf(
            VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS,
            VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS
        ).mapNotNull { profile ->
            val record = qualifications.find(providerId, modelId, profile) ?: return@mapNotNull null
            if (record.providerId != providerId || record.modelId != modelId ||
                record.profile != profile || !record.isCurrentAt(now)
            ) return@mapNotNull null
            profile to record
        }.toMap()

        if (eligible.isEmpty()) return base
        val handwrittenQualified =
            VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS in eligible
        val capabilities = base.capabilities.copy(
            supportsMathematicalNotation = true,
            supportsLatexOutput = true,
            supportsHandwriting = base.capabilities.supportsHandwriting || handwrittenQualified,
            supportsHandwrittenMathematics = handwrittenQualified
        )
        return base.copy(
            capabilities = capabilities,
            mathQualifications = eligible
        )
    }
}
