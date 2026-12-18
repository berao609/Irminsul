package com.irminsul.codex.integration.vault

import com.irminsul.codex.domain.vault.VaultVisualAnalysisCapabilities
import com.irminsul.codex.domain.vault.VaultVisualAnalysisModelDeclaration
import com.irminsul.codex.domain.vault.VaultVisualAnalysisCapabilityResolver

/**
 * Conservative, exact-pair capability evidence. This is intentionally not inferred from the
 * provider's model list: listing a model does not prove image-input support.
 *
 * OpenRouter is the shared inference gateway. Exact model IDs are allowlisted only after
 * image-input support is confirmed; generic image input does not imply handwriting, math,
 * diagram, chart, or engineering-drawing competence. Refresh evidence as the catalog changes.
 */
class BuiltinVaultVisualAnalysisCapabilityResolver(
    private val clock: () -> Long = System::currentTimeMillis
) : VaultVisualAnalysisCapabilityResolver {
    override suspend fun resolve(
        providerId: String,
        modelId: String
    ): VaultVisualAnalysisModelDeclaration? {
        if (providerId != OPENROUTER_PROVIDER_ID || modelId !in VERIFIED_OPENROUTER_VISION_MODELS) return null
        return VaultVisualAnalysisModelDeclaration(
            providerId = OPENROUTER_PROVIDER_ID,
            modelId = modelId,
            capabilities = VaultVisualAnalysisCapabilities(
                supportsImages = true,
                supportsPdfPages = true,
                supportsMultiPageContext = true,
                maxImageBytes = MAX_IMAGE_BYTES,
                maxImagePixels = MAX_IMAGE_PIXELS,
                maxPagesPerRequest = MAX_PAGES_PER_REQUEST,
                maxOutputCharacters = MAX_OUTPUT_CHARACTERS
            ),
            evidence = EVIDENCE,
            verifiedAtEpochMillis = VERIFIED_AT_EPOCH_MILLIS,
            expiresAtEpochMillis = VERIFIED_AT_EPOCH_MILLIS + EVIDENCE_TTL_MILLIS
        ).takeIf { it.isCurrentAt(clock()) }
    }

    companion object {
        const val OPENROUTER_PROVIDER_ID = "openrouter"
        const val GEMINI_VISION_MODEL_ID = "google/gemini-4-hydrogen"
        const val CLAUDE_VISION_MODEL_ID = "anthropic/claude-opus-4.8"
        val VERIFIED_OPENROUTER_VISION_MODELS = setOf(GEMINI_VISION_MODEL_ID, CLAUDE_VISION_MODEL_ID)
        const val MAX_IMAGE_BYTES = 4L * 1024 * 1024
        const val MAX_PAGES_PER_REQUEST = 3
        const val MAX_TOTAL_IMAGE_BYTES = 8L * 1024 * 1024
        const val MAX_PAGES_PER_REQUEST = 3
        const val MAX_TOTAL_IMAGE_BYTES = 8L * 1024 * 1024
        const val MAX_IMAGE_PIXELS = 12_000_000L
        const val MAX_OUTPUT_CHARACTERS = 4_000L
        const val VERIFIED_AT_EPOCH_MILLIS = 1_797_379_200_000L // 2026-12-16T00:00:00Z
        const val EVIDENCE_TTL_MILLIS = 30L * 24 * 60 * 60 * 1000
        const val EVIDENCE =
            "OpenRouter model catalog and vision guide: image input is exposed through the shared chat-completions image_url content contract. Curated exact model IDs are Gemini 4 Hydrogen and Claude Opus 4.8; general image understanding only. Revalidate catalog modality metadata and model availability before production use. Verified 2026-12-18."
    }
}
