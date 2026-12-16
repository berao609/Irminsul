package com.irminsul.codex.integration.vault

import com.irminsul.codex.domain.vault.VaultVisualAnalysisCapabilities
import com.irminsul.codex.domain.vault.VaultVisualAnalysisModelDeclaration
import com.irminsul.codex.domain.vault.VaultVisualAnalysisCapabilityResolver

/**
 * Conservative, exact-pair capability evidence. This is intentionally not inferred from the
 * provider's model list: listing a model does not prove image-input support.
 *
 * The initial declaration is limited to Gemini 4 Hydrogen's documented image-understanding
 * support through Google's OpenAI-compatible chat-completions endpoint. Refresh this evidence
 * when the provider's model/API contract changes.
 */
class BuiltinVaultVisualAnalysisCapabilityResolver(
    private val clock: () -> Long = System::currentTimeMillis
) : VaultVisualAnalysisCapabilityResolver {
    override suspend fun resolve(
        providerId: String,
        modelId: String
    ): VaultVisualAnalysisModelDeclaration? {
        if (providerId != GEMINI_PROVIDER_ID || modelId != GEMINI_VISION_MODEL_ID) return null
        return VaultVisualAnalysisModelDeclaration(
            providerId = GEMINI_PROVIDER_ID,
            modelId = GEMINI_VISION_MODEL_ID,
            capabilities = VaultVisualAnalysisCapabilities(
                supportsImages = true,
                supportsPdfPages = true,
                supportsMultiPageContext = false,
                maxImageBytes = MAX_IMAGE_BYTES,
                maxImagePixels = MAX_IMAGE_PIXELS,
                maxPagesPerRequest = 1,
                maxOutputCharacters = MAX_OUTPUT_CHARACTERS
            ),
            evidence = EVIDENCE,
            verifiedAtEpochMillis = VERIFIED_AT_EPOCH_MILLIS,
            expiresAtEpochMillis = VERIFIED_AT_EPOCH_MILLIS + EVIDENCE_TTL_MILLIS
        ).takeIf { it.isCurrentAt(clock()) }
    }

    companion object {
        const val GEMINI_PROVIDER_ID = "gemini"
        const val GEMINI_VISION_MODEL_ID = "gemini-4-hydrogen"
        const val MAX_IMAGE_BYTES = 4L * 1024 * 1024
        const val MAX_IMAGE_PIXELS = 12_000_000L
        const val MAX_OUTPUT_CHARACTERS = 4_000L
        const val VERIFIED_AT_EPOCH_MILLIS = 1_797_379_200_000L // 2026-12-16T00:00:00Z
        const val EVIDENCE_TTL_MILLIS = 30L * 24 * 60 * 60 * 1000
        const val EVIDENCE =
            "Google Gemini OpenAI compatibility documentation, Image understanding section; exact model gemini-4-hydrogen; base64 data-URI image_url input. Verified 2026-12-16."
    }
}
