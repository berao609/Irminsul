package com.irminsul.codex.domain.document

import com.irminsul.codex.domain.vault.VaultExtractionResult
import com.irminsul.codex.domain.vault.VaultExtractionState
import java.util.UUID

/**
 * Promotes a bounded local vault extraction into the encrypted Library document store.
 * Partial results remain explicitly partial; failed/unsupported output is never indexed.
 */
class DocumentExtractionImportService(
    private val repository: DocumentRepository,
    private val clock: () -> Long = System::currentTimeMillis,
    private val idFactory: () -> String = { UUID.randomUUID().toString() }
) {
    suspend fun save(result: VaultExtractionResult): DocumentRecord {
        require(result.state == VaultExtractionState.COMPLETE ||
            result.state == VaultExtractionState.PARTIAL) {
            "Only complete or explicitly partial extraction results can be saved."
        }
        require(result.source.revision.isBlank() ||
            result.source.revision.matches(Regex("[a-f0-9]{64}"))) {
            "The source revision is malformed."
        }
        val sourceUri = result.source.sourceUri?.takeIf { it.startsWith("content://") }
            ?: throw IllegalArgumentException("The extracted source URI is unavailable.")
        val mediaType = when (result.format.name) {
            "PDF" -> "application/pdf"
            "DOCX" -> DOCX_MEDIA_TYPE
            "IMAGE" -> result.source.mimeType?.lowercase()
                ?.takeIf { it in DocumentRecord.SUPPORTED_IMAGE_MEDIA_TYPES }
                ?: throw IllegalArgumentException("The image MIME type is not supported for Library promotion.")
            else -> throw IllegalArgumentException("This extraction format cannot be saved as a Library document.")
        }
        require(mediaType in DocumentRecord.SUPPORTED_EXTRACTED_MEDIA_TYPES) {
            "Only PDF, DOCX, and supported printed-image OCR extraction results can be promoted in this workflow."
        }
        val passages = mutableListOf<DocumentPassage>()
        var totalCharacters = 0
        result.blocks.forEach { block ->
            val text = block.text.ifBlank {
                block.alternateRepresentations["latex"].orEmpty()
            }.trim()
            if (text.isBlank()) return@forEach
            var start = 0
            while (start < text.length) {
                val end = minOf(start + DocumentPassage.MAX_PASSAGE_CHARACTERS, text.length)
                val chunk = text.substring(start, end).trim()
                if (chunk.isNotBlank()) {
                    totalCharacters += chunk.length
                    require(totalCharacters <= DocumentRecord.MAX_EXTRACTED_CHARACTERS) {
                        "Extracted output exceeds the Library document limit."
                    }
                    passages += DocumentPassage(
                        ordinal = passages.size,
                        text = chunk,
                        page = block.location?.page,
                        semanticRole = block.semanticRole ?: block.type,
                        latex = block.alternateRepresentations["latex"]
                            ?.takeIf { it.length <= DocumentPassage.MAX_PASSAGE_CHARACTERS },
                        recognitionConfidence = block.confidence,
                        sourceSelector = (block.location?.selector ?: block.location?.let { location ->
                            val coordinates = listOf(
                                location.regionLeft, location.regionTop,
                                location.regionRight, location.regionBottom
                            )
                            if (coordinates.all { it != null } &&
                                !location.coordinateSpace.isNullOrBlank() &&
                                location.coordinateWidth != null && location.coordinateHeight != null
                            ) {
                                "region:" + location.coordinateSpace + ":" +
                                    coordinates.joinToString(",") + "@" +
                                    location.coordinateWidth + "x" + location.coordinateHeight
                            } else null
                        })?.takeIf {
                            it.length <= DocumentPassage.MAX_SOURCE_SELECTOR_CHARACTERS &&
                                it.none(Char::isISOControl)
                        }
                    )
                    require(passages.size <= DocumentRecord.MAX_PASSAGES) {
                        "Extracted output contains too many passages for one Library document."
                    }
                }
                start = end
            }
        }
        require(passages.isNotEmpty()) { "The extraction contains no readable text to save." }
        val sourceBytesLong = result.source.sizeBytes ?: result.inputBytesRead
        require(sourceBytesLong in 1L..DocumentRecord.MAX_SOURCE_BYTES.toLong()) {
            "The original source exceeds the Library storage metadata limit."
        }
        val sourceBytes = sourceBytesLong.toInt()
        val warnings = (result.warnings + result.blocks.flatMap { it.warnings })
            .distinct().take(100).map { it.take(500) }
        val verifiedRevision = result.source.revision.takeIf { it.isNotBlank() }
        val existing = verifiedRevision?.let { revision ->
            repository.findBySourceRevision(sourceUri, revision)
        }
        val record = DocumentRecord(
            id = existing?.id ?: idFactory(),
            title = result.source.displayName.take(DocumentRecord.MAX_TITLE_CHARACTERS)
                .ifBlank { "Extracted document" },
            mediaType = mediaType,
            sourceUri = sourceUri,
            importedAtEpochMillis = existing?.importedAtEpochMillis ?: clock(),
            originalByteCount = sourceBytes,
            passages = passages,
            extractionState = result.state.name,
            extractionHandler = result.handlerId,
            extractionVersion = result.handlerVersion,
            sourceRevision = verifiedRevision,
            extractionWarnings = warnings
        )
        when {
            existing == null -> repository.save(record)
            existing == record -> return existing
            else -> repository.replace(record)
        }
        return record
    }

    companion object {
        private const val DOCX_MEDIA_TYPE =
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    }
}
