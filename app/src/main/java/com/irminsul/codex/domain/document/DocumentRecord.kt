package com.irminsul.codex.domain.document

/**
 * Imported text is retained as encrypted, bounded passages. The source URI is
 * attribution metadata only; the local copy remains usable if the source moves.
 */
data class DocumentPassage(
    val ordinal: Int,
    val text: String,
    val page: Int? = null,
    val semanticRole: String? = null,
    val latex: String? = null,
    /** Exact package-part/paragraph selector when the extractor can establish one. */
    val sourceSelector: String? = null,
    /** OCR engine confidence estimate; not a calibrated probability of correctness. */
    val recognitionConfidence: Double? = null
) {
    init {
        require(ordinal >= 0) { "Passage ordinal must not be negative." }
        require(page == null || page > 0) { "Passage page must be positive." }
        require(recognitionConfidence == null || (recognitionConfidence.isFinite() && recognitionConfidence in 0.0..1.0)) { "Passage recognition confidence is invalid." }
        require(sourceSelector == null || (sourceSelector.length <= MAX_SOURCE_SELECTOR_CHARACTERS &&
            sourceSelector.none { it.isISOControl() })) { "Passage source selector is invalid or too long." }
        require(text.isNotBlank() && text.length <= MAX_PASSAGE_CHARACTERS) {
            "Passage text is empty or exceeds the supported size."
        }
    }

    companion object {
        const val MAX_PASSAGE_CHARACTERS = 1_200
        const val MAX_SOURCE_SELECTOR_CHARACTERS = 512
    }
}

data class DocumentRecord(
    val id: String,
    val title: String,
    val mediaType: String,
    val sourceUri: String,
    val importedAtEpochMillis: Long,
    val originalByteCount: Int,
    val passages: List<DocumentPassage>,
    val extractionState: String? = null,
    val extractionHandler: String? = null,
    val extractionVersion: String? = null,
    val sourceRevision: String? = null,
    val extractionWarnings: List<String> = emptyList()
) {
    init {
        require(id.isNotBlank()) { "Document ID must not be blank." }
        require(title.isNotBlank() && title.length <= MAX_TITLE_CHARACTERS) {
            "Document title is empty or too long."
        }
        require(mediaType in SUPPORTED_MEDIA_TYPES || mediaType in SUPPORTED_EXTRACTED_MEDIA_TYPES) { "Document media type is not supported." }
        require(extractionState == null || extractionState in setOf("COMPLETE", "PARTIAL")) {
            "Persisted extraction state must be complete or partial."
        }
        require(extractionHandler == null || extractionHandler.isNotBlank())
        require(extractionVersion == null || extractionVersion.isNotBlank())
        require(sourceRevision == null || sourceRevision.matches(Regex("[a-f0-9]{64}")))
        require(extractionWarnings.size <= 100 && extractionWarnings.all { it.length <= 500 })
        require(sourceUri.startsWith("content://")) { "Document source must be a content URI." }
        require(importedAtEpochMillis >= 0) { "Import time must not be negative." }
        require(originalByteCount in 1..MAX_SOURCE_BYTES) { "Document size is outside the supported range." }
        require(passages.isNotEmpty() && passages.size <= MAX_PASSAGES) {
            "Document passage count is outside the supported range."
        }
        require(passages.map { it.ordinal } == passages.indices.toList()) {
            "Document passages must be contiguous and ordered."
        }
        require(passages.sumOf { it.text.length } <= MAX_EXTRACTED_CHARACTERS) {
            "Extracted document text exceeds the supported size."
        }
    }

    companion object {
        const val MAX_TITLE_CHARACTERS = 240
        const val MAX_FILE_BYTES = 5 * 1024 * 1024
        const val MAX_SOURCE_BYTES = 32 * 1024 * 1024
        const val MAX_EXTRACTED_CHARACTERS = 250_000
        const val MAX_PASSAGES = 250
        val SUPPORTED_MEDIA_TYPES = setOf("text/plain", "text/markdown")
        val SUPPORTED_IMAGE_MEDIA_TYPES = setOf(
            "image/png", "image/jpeg", "image/webp", "image/bmp", "image/gif"
        )
        val SUPPORTED_EXTRACTED_MEDIA_TYPES = setOf(
            "application/pdf",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        ) + SUPPORTED_IMAGE_MEDIA_TYPES
    }
}
