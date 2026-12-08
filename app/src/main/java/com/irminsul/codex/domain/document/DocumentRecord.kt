package com.irminsul.codex.domain.document

/**
 * Imported text is retained as encrypted, bounded passages. The source URI is
 * attribution metadata only; the local copy remains usable if the source moves.
 */
data class DocumentPassage(
    val ordinal: Int,
    val text: String
) {
    init {
        require(ordinal >= 0) { "Passage ordinal must not be negative." }
        require(text.isNotBlank() && text.length <= MAX_PASSAGE_CHARACTERS) {
            "Passage text is empty or exceeds the supported size."
        }
    }

    companion object {
        const val MAX_PASSAGE_CHARACTERS = 1_200
    }
}

data class DocumentRecord(
    val id: String,
    val title: String,
    val mediaType: String,
    val sourceUri: String,
    val importedAtEpochMillis: Long,
    val originalByteCount: Int,
    val passages: List<DocumentPassage>
) {
    init {
        require(id.isNotBlank()) { "Document ID must not be blank." }
        require(title.isNotBlank() && title.length <= MAX_TITLE_CHARACTERS) {
            "Document title is empty or too long."
        }
        require(mediaType in SUPPORTED_MEDIA_TYPES) { "Document media type is not supported." }
        require(sourceUri.startsWith("content://")) { "Document source must be a content URI." }
        require(importedAtEpochMillis >= 0) { "Import time must not be negative." }
        require(originalByteCount in 1..MAX_FILE_BYTES) { "Document size is outside the supported range." }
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
        const val MAX_EXTRACTED_CHARACTERS = 250_000
        const val MAX_PASSAGES = 250
        val SUPPORTED_MEDIA_TYPES = setOf("text/plain", "text/markdown")
    }
}
