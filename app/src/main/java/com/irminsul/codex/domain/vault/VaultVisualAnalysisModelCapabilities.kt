package com.irminsul.codex.domain.vault

/**
 * Capability evidence for one exact provider/model pair. Declarations are never inferred from
 * provider family or model-name patterns. A declaration is usable only during its validity window.
 */
data class VaultVisualAnalysisModelDeclaration(
    val providerId: String,
    val modelId: String,
    val capabilities: VaultVisualAnalysisCapabilities,
    val evidence: String,
    val verifiedAtEpochMillis: Long,
    val expiresAtEpochMillis: Long,
    val mathQualifications: Map<VaultVisualAnalysisProfile, VaultMathRecognitionQualification> = emptyMap()
) {
    init {
        require(providerId.isNotBlank() && modelId.isNotBlank())
        require(evidence.isNotBlank())
        require(verifiedAtEpochMillis > 0)
        require(expiresAtEpochMillis > verifiedAtEpochMillis)
        require(mathQualifications.all { (profile, qualification) ->
            profile == qualification.profile &&
                qualification.providerId == providerId &&
                qualification.modelId == modelId &&
                (profile == VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS ||
                    profile == VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS)
        }) { "Math qualification evidence must match this exact model declaration." }
    }

    fun isCurrentAt(nowEpochMillis: Long): Boolean =
        nowEpochMillis >= verifiedAtEpochMillis && nowEpochMillis < expiresAtEpochMillis

    fun supports(
        provider: String,
        model: String,
        profile: VaultVisualAnalysisProfile,
        pages: List<VaultVisualPagePayload>,
        maxOutputCharacters: Long,
        nowEpochMillis: Long
    ): Boolean {
        if (providerId != provider || modelId != model || !isCurrentAt(nowEpochMillis)) return false
        if (!capabilities.supports(profile) || pages.isEmpty()) return false
        if (profile == VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS ||
            profile == VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS) {
            val qualification = mathQualifications[profile] ?: return false
            if (!qualification.isCurrentAt(nowEpochMillis)) return false
        }
        if (pages.size > capabilities.maxPagesPerRequest) return false
        if (maxOutputCharacters <= 0 || maxOutputCharacters > capabilities.maxOutputCharacters) return false
        return pages.all { page ->
            page.bytes.size.toLong() <= capabilities.maxImageBytes &&
                page.width.toLong() * page.height.toLong() <= capabilities.maxImagePixels
        } && (pages.size == 1 || capabilities.supportsMultiPageContext)
    }


    fun qualifiedModelVersion(profile: VaultVisualAnalysisProfile): String? =
        mathQualifications[profile]?.modelVersion
}

/** Returns evidence only for the exact configured provider/model pair. Missing evidence fails closed. */
fun interface VaultVisualAnalysisCapabilityResolver {
    suspend fun resolve(providerId: String, modelId: String): VaultVisualAnalysisModelDeclaration?
}
