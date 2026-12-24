package com.irminsul.codex.domain.vault

import java.io.InputStream

/** Stable identity for derived extraction output. The original provider document remains canonical. */
data class VaultExtractionSource(
    val documentId: String,
    val displayName: String,
    val mimeType: String?,
    val revision: String,
    val sizeBytes: Long?,
    val sourceUri: String? = null
)

enum class VaultExtractionFormat {
    MARKDOWN, PLAIN_TEXT, SOURCE_CODE, ARCHIVE, PDF, IMAGE, XML, YAML, TOML, SQL, INI, PROPERTIES, LOG, DOCX, PPTX, OTHER
}

/**
 * Describes the visual reasoning task requested by the caller. Profiles are hints to capable
 * engines, not claims that a basic OCR engine can satisfy the task.
 */
enum class VaultVisualAnalysisProfile {
    GENERAL_DOCUMENT,
    MATHEMATICAL_EQUATIONS,
    HANDWRITTEN_MATHEMATICS,
    CHARTS,
    DIAGRAMS,
    CHARTS_AND_DIAGRAMS,
    ENGINEERING_DRAWING,
    HANDWRITTEN_NOTES,
    VISUALLY_RICH_SCREENSHOT
}

enum class VaultExtractionState {
    COMPLETE, PARTIAL, UNSUPPORTED, RESOURCE_LIMITED, INVALID, PASSWORD_PROTECTED, FAILED, CANCELLED
}

data class VaultExtractionBudget(
    val maxInputBytes: Long,
    val maxOutputCharacters: Long,
    val maxElapsedMillis: Long,
    val maxNestingDepth: Int = 64,
    val maxRecords: Long = 100_000,
    val maxArchiveEntries: Int = 2_048,
    val maxArchiveEntryBytes: Long = 8L * 1024 * 1024,
    val maxArchiveSelectedBytes: Long = 16L * 1024 * 1024,
    val maxArchiveExpandedBytes: Long = 64L * 1024 * 1024,
    val maxPages: Int = 500,
    val maxImagePixels: Long = 40_000_000,
    val visualProfile: VaultVisualAnalysisProfile = VaultVisualAnalysisProfile.GENERAL_DOCUMENT,
    /** Maximum decoded characters retained for one line. */
    val maxLineCharacters: Long = 1_000_000
) {
    init {
        require(maxInputBytes > 0)
        require(maxOutputCharacters > 0)
        require(maxElapsedMillis > 0)
        require(maxNestingDepth > 0)
        require(maxRecords > 0)
        require(maxArchiveEntries > 0)
        require(maxArchiveEntryBytes > 0 && maxArchiveSelectedBytes > 0 && maxArchiveExpandedBytes > 0)
        require(maxPages > 0)
        require(maxImagePixels > 0)
        require(maxLineCharacters > 0)
    }
}

data class VaultSourceLocation(
    val page: Int? = null,
    val lineStart: Long? = null,
    val lineEnd: Long? = null,
    val selector: String? = null,
    val regionLeft: Int? = null,
    val regionTop: Int? = null,
    val regionRight: Int? = null,
    val regionBottom: Int? = null,
    /** Coordinate system for the region, e.g. rendered-pixel or normalized-page. */
    val coordinateSpace: String? = null,
    val coordinateWidth: Int? = null,
    val coordinateHeight: Int? = null
)

data class VaultExtractedBlock(
    val type: String,
    val text: String,
    val location: VaultSourceLocation? = null,
    val confidence: Double? = null,
    val warnings: List<String> = emptyList(),
    /** Zero-based ordering when the extractor can establish a stable reading order. */
    val readingOrder: Int? = null,
    /** Semantic label such as text, equation, table, diagram, dimension, or annotation. */
    val semanticRole: String? = null,
    /** Recognition engine and mode; null means the producer did not provide it. */
    val recognitionMethod: String? = null,
    /** Optional alternate forms, e.g. a verified LaTeX transcription alongside source text. */
    val alternateRepresentations: Map<String, String> = emptyMap()
) {
    init {
        require(type.isNotBlank())
        require(confidence == null || confidence in 0.0..1.0)
    }
}

data class VaultExtractionResult(
    val source: VaultExtractionSource,
    val format: VaultExtractionFormat,
    val handlerId: String,
    val handlerVersion: String,
    val state: VaultExtractionState,
    val blocks: List<VaultExtractedBlock>,
    val inputBytesRead: Long,
    val warnings: List<String> = emptyList(),
    val errorCode: String? = null
)

/** Local, read-only extraction boundary. Implementations must enforce the supplied budgets. */
interface VaultAttachmentExtractor {
    fun supports(attachment: VaultAttachment): Boolean
    suspend fun extract(
        attachment: VaultAttachment,
        budget: VaultExtractionBudget
    ): VaultExtractionResult
}

/**
 * Handlers receive a read-only stream and explicit budgets. Implementations must not execute
 * source content, perform network access, or persist output into the canonical vault.
 */
interface VaultFormatHandler {
    val id: String
    val version: String
    val format: VaultExtractionFormat
    fun supports(displayName: String, mimeType: String?): Boolean
    suspend fun extract(
        source: VaultExtractionSource,
        input: InputStream,
        budget: VaultExtractionBudget
    ): VaultExtractionResult
}

/** Deterministic registry; registration order is stable and duplicate handler IDs are rejected. */
class VaultFormatHandlerRegistry(handlers: List<VaultFormatHandler> = emptyList()) {
    private val registered = handlers.toList().also { values ->
        require(values.map { it.id }.distinct().size == values.size) {
            "Format handler IDs must be unique."
        }
        require(values.all { it.id.isNotBlank() && it.version.isNotBlank() })
    }

    fun resolve(displayName: String, mimeType: String?): VaultFormatHandler? =
        registered.firstOrNull { it.supports(displayName, mimeType) }

    fun handlers(): List<VaultFormatHandler> = registered.toList()
}
