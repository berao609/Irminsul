package com.irminsul.codex.domain.vault

/**
 * Capability declaration for a visual-analysis engine. Generic image input is deliberately
 * separate from specialist reasoning so callers cannot infer math/diagram support from it.
 */
data class VaultVisualAnalysisCapabilities(
    val supportsImages: Boolean,
    val supportsPdfPages: Boolean,
    val supportsMathematicalNotation: Boolean = false,
    val supportsLatexOutput: Boolean = false,
    val supportsHandwriting: Boolean = false,
    val supportsHandwrittenMathematics: Boolean = false,
    val supportedHandwritingScripts: Set<String> = emptySet(),
    val supportsDiagrams: Boolean = false,
    val supportsEngineeringDrawings: Boolean = false,
    val supportsSpatialRelationships: Boolean = false,
    val supportsTables: Boolean = false,
    val supportsCharts: Boolean = false,
    val supportsPageLayout: Boolean = false,
    val supportsMultiPageContext: Boolean = false,
    val maxImageBytes: Long,
    val maxImagePixels: Long,
    val maxPagesPerRequest: Int,
    val maxOutputCharacters: Long
) {
    init {
        require(maxImageBytes > 0)
        require(maxImagePixels > 0)
        require(maxPagesPerRequest > 0)
        require(maxOutputCharacters > 0)
        require(!supportsLatexOutput || supportsMathematicalNotation) {
            "LaTeX output requires mathematical-notation support."
        }
        require(supportedHandwritingScripts.all { it.isNotBlank() })
    }

    fun supports(profile: VaultVisualAnalysisProfile): Boolean = when (profile) {
        VaultVisualAnalysisProfile.GENERAL_DOCUMENT ->
            supportsImages
        VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS ->
            supportsImages && supportsMathematicalNotation && supportsLatexOutput
        VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS ->
            supportsImages && supportsMathematicalNotation && supportsLatexOutput && supportsHandwriting && supportsHandwrittenMathematics
        VaultVisualAnalysisProfile.CHARTS ->
            supportsImages && supportsCharts
        VaultVisualAnalysisProfile.DIAGRAMS ->
            supportsImages && supportsDiagrams && supportsSpatialRelationships
        VaultVisualAnalysisProfile.CHARTS_AND_DIAGRAMS ->
            supportsImages && supportsCharts && supportsDiagrams && supportsSpatialRelationships
        VaultVisualAnalysisProfile.ENGINEERING_DRAWING ->
            supportsImages && supportsEngineeringDrawings && supportsSpatialRelationships
        VaultVisualAnalysisProfile.HANDWRITTEN_NOTES ->
            supportsImages && supportsHandwriting
        VaultVisualAnalysisProfile.VISUALLY_RICH_SCREENSHOT ->
            supportsImages && supportsPageLayout &&
                (supportsTables || supportsCharts || supportsSpatialRelationships)
    }
}

/** One selected page or visual region. Coordinates must retain their original coordinate space. */
data class VaultVisualAnalysisTarget(
    val page: Int,
    val region: VaultSourceLocation? = null
) {
    init {
        require(page >= 1) { "Page numbers are one-based." }
        region?.let {
            require(it.page == null || it.page == page) {
                "Region page must match its containing target page."
            }
            val bounds = listOf(it.regionLeft, it.regionTop, it.regionRight, it.regionBottom)
            require(bounds.all { value -> value == null } ||
                bounds.all { value -> value != null }) {
                "A region must provide all four bounds or none."
            }
            if (bounds.all { value -> value != null }) {
                require(it.regionLeft!! >= 0 && it.regionTop!! >= 0)
                require(it.regionRight!! > it.regionLeft!!)
                require(it.regionBottom!! > it.regionTop!!)
            }
        }
    }
}

/**
 * A user authorization for one remote visual-analysis operation. The authorizing UI/store must
 * issue this only after disclosing the source, selected pages/regions, task, and destination.
 */
data class VaultVisualAnalysisConsent(
    val consentId: String,
    val sourceDocumentId: String,
    val sourceRevision: String,
    val providerId: String,
    val modelId: String,
    val destinationEndpoint: String,
    val task: String,
    val targets: List<VaultVisualAnalysisTarget>,
    val issuedAtEpochMillis: Long
) {
    init {
        require(consentId.isNotBlank())
        require(sourceDocumentId.isNotBlank())
        require(sourceRevision.isNotBlank())
        require(providerId.isNotBlank())
        require(modelId.isNotBlank())
        require(destinationEndpoint.startsWith("https://"))
        require(task.isNotBlank())
        require(targets.isNotEmpty())
        require(targets.distinct().size == targets.size)
        require(issuedAtEpochMillis > 0)
    }
}

/** Provider-neutral request. Page image bytes are supplied separately by a bounded content source. */
data class VaultVisualAnalysisRequest(
    val source: VaultExtractionSource,
    val profile: VaultVisualAnalysisProfile,
    val task: String,
    val targets: List<VaultVisualAnalysisTarget>,
    val providerId: String,
    val modelId: String,
    val maxOutputCharacters: Long,
    val consent: VaultVisualAnalysisConsent
) {
    init {
        require(task.isNotBlank())
        require(targets.isNotEmpty())
        require(targets.distinct().size == targets.size)
        require(maxOutputCharacters > 0)
        require(providerId.isNotBlank() && modelId.isNotBlank())
        require(consent.sourceDocumentId == source.documentId)
        require(consent.sourceRevision == source.revision)
        require(consent.providerId == providerId && consent.modelId == modelId)
        require(consent.task == task && consent.targets == targets)
    }
}

enum class VaultVisualAnalysisState {
    COMPLETE, PARTIAL, UNSUPPORTED, RESOURCE_LIMITED, FAILED, CANCELLED
}

/** Interpretation is always attributed to its provider/model and original source regions. */
data class VaultVisualAnalysisResult(
    val source: VaultExtractionSource,
    val profile: VaultVisualAnalysisProfile,
    val providerId: String,
    val modelId: String,
    val modelVersion: String?,
    val state: VaultVisualAnalysisState,
    val blocks: List<VaultExtractedBlock>,
    val warnings: List<String> = emptyList(),
    val errorCode: String? = null
) {
    init {
        require(providerId.isNotBlank() && modelId.isNotBlank())
        require(modelVersion == null || modelVersion.isNotBlank())
        require(state == VaultVisualAnalysisState.FAILED || errorCode == null)
        require(blocks.all { block ->
            block.location?.page == null || block.location.page >= 1
        })
    }
}

/**
 * Implementations must revalidate the consent against current source revision, destination,
 * task, and target selection immediately before any remote side effect.
 */
fun interface VaultVisualAnalysisConsentVerifier {
    suspend fun isCurrent(consent: VaultVisualAnalysisConsent, source: VaultExtractionSource): Boolean
}


data class VaultVisualAnalysisPagePreparation(
    val page: Int,
    val mimeType: String,
    val encodedImageBytes: Int
) {
    init { require(page >= 1 && mimeType.isNotBlank() && encodedImageBytes > 0) }
}

/** Metadata disclosed before a visual-analysis request. Image bytes are never retained here. */
data class VaultVisualAnalysisPreparation(
    val sourceDocumentId: String,
    val displayName: String,
    val sourceRelativePath: String,
    val sourceContentUri: String,
    val sourceRevision: String,
    val providerId: String,
    val modelId: String,
    val destinationEndpoint: String,
    val page: Int,
    val mimeType: String,
    val encodedImageBytes: Int,
    val warnings: List<String>,
    val pages: List<VaultVisualAnalysisPagePreparation> = emptyList()
)

/** Presentation depends on this domain contract, not on Android or provider implementation classes. */
interface VaultVisualAnalysisService {
    fun supports(attachment: VaultAttachment): Boolean
    suspend fun prepare(attachment: VaultAttachment, selectedPages: List<Int> = listOf(1)): VaultVisualAnalysisPreparation
    suspend fun analyze(
        attachment: VaultAttachment,
        preparation: VaultVisualAnalysisPreparation,
        task: String,
        onJobUpdate: suspend (VaultVisualAnalysisJobRecord) -> Unit = {}
    ): VaultVisualAnalysisResult

    /** Reattaches to an accepted backend job. This operation only polls; it never resubmits. */
    suspend fun resume(
        job: VaultVisualAnalysisJobRecord,
        onJobUpdate: suspend (VaultVisualAnalysisJobRecord) -> Unit = {}
    ): VaultVisualAnalysisResult
}

const val DEFAULT_VAULT_VISUAL_ANALYSIS_TASK =
    "Describe visible content and broad layout. Transcribe legible text. Mention prominent visual elements only at a high level and clearly mark uncertainty. Do not reconstruct tables, charts, diagrams, equations, or infer missing details."
