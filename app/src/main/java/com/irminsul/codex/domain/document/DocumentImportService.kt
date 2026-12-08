package com.irminsul.codex.domain.document

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.UUID

class DocumentImportService(
    private val fileStore: DocumentFileStore,
    private val repository: DocumentRepository,
    private val clock: () -> Long = System::currentTimeMillis,
    private val idFactory: () -> String = { UUID.randomUUID().toString() }
) {
    suspend fun import(uri: String): DocumentRecord {
        val selected = fileStore.read(uri)
        try {
            require(selected.bytes.size in 1..DocumentRecord.MAX_FILE_BYTES) {
                "The selected document is empty or exceeds the 5 MiB import limit."
            }
            require(selected.mediaType in DocumentRecord.SUPPORTED_MEDIA_TYPES) {
                "Only plain-text and Markdown files are supported."
            }
            val decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            val text = try {
                decoder.decode(ByteBuffer.wrap(selected.bytes)).toString()
                    .removePrefix("\uFEFF")
                    .replace("\r\n", "\n")
                    .replace('\r', '\n')
            } catch (_: Exception) {
                throw IllegalArgumentException("The selected file is not valid UTF-8 text.")
            }
            require(text.isNotBlank()) { "The selected document contains no readable text." }
            require(text.length <= DocumentRecord.MAX_EXTRACTED_CHARACTERS) {
                "The extracted document exceeds the supported text limit."
            }
            val now = clock()
            val document = DocumentRecord(
                id = idFactory(),
                title = selected.title,
                mediaType = selected.mediaType,
                sourceUri = selected.sourceUri,
                importedAtEpochMillis = now,
                originalByteCount = selected.bytes.size,
                passages = segment(text)
            )
            repository.import(document)
            return document
        } finally {
            selected.bytes.fill(0)
        }
    }

    private fun segment(text: String): List<DocumentPassage> {
        val normalized = text.trim()
        val passages = mutableListOf<DocumentPassage>()
        var start = 0
        while (start < normalized.length) {
            var end = minOf(start + DocumentPassage.MAX_PASSAGE_CHARACTERS, normalized.length)
            if (end < normalized.length) {
                val boundary = normalized.lastIndexOf('\n', end)
                val sentence = normalized.lastIndexOf(". ", end)
                val preferred = maxOf(boundary, sentence)
                if (preferred > start + DocumentPassage.MAX_PASSAGE_CHARACTERS / 2) {
                    end = if (preferred == sentence) preferred + 1 else preferred
                }
            }
            val passage = normalized.substring(start, end).trim()
            if (passage.isNotBlank()) passages += DocumentPassage(passages.size, passage)
            if (passages.size > DocumentRecord.MAX_PASSAGES) {
                throw IllegalArgumentException("The selected document requires too many passages.")
            }
            if (end >= normalized.length) break
            start = maxOf(start + 1, end - PASSAGE_OVERLAP_CHARACTERS)
        }
        require(passages.isNotEmpty()) { "The selected document contains no readable text." }
        return passages
    }

    companion object {
        private const val PASSAGE_OVERLAP_CHARACTERS = 120
    }
}
