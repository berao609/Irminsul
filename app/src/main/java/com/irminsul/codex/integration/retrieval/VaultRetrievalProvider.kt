package com.irminsul.codex.integration.retrieval

import com.irminsul.codex.domain.model.StructuredData
import com.irminsul.codex.domain.retrieval.RetrievalEvidence
import com.irminsul.codex.domain.retrieval.RetrievalEvidenceState
import com.irminsul.codex.domain.retrieval.RetrievalMethod
import com.irminsul.codex.domain.retrieval.RetrievalProvider
import com.irminsul.codex.domain.retrieval.RetrievalQuery
import com.irminsul.codex.domain.retrieval.RetrievalSource
import com.irminsul.codex.domain.vault.VaultContentRevision
import com.irminsul.codex.domain.vault.VaultMarkdownParser
import com.irminsul.codex.domain.vault.VaultRepository
import com.irminsul.codex.domain.vault.VaultReadLimitException
import com.irminsul.codex.domain.vault.VaultSearchEngine
import com.irminsul.codex.domain.vault.VaultNote
import com.irminsul.codex.domain.vault.VaultMarkdownDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant

/** Bounded, on-demand retrieval over the selected folder-backed Markdown vault. */
class VaultRetrievalProvider(
    private val repository: VaultRepository
) : RetrievalProvider {
    override val source = RetrievalSource.VAULT

    override suspend fun retrieve(query: RetrievalQuery): List<RetrievalEvidence> = withContext(Dispatchers.Default) {
        val location = repository.currentVault() ?: return@withContext emptyList()
        require(location.isAvailable) { "The selected vault is not available." }
        val selectedIds = query.selectedRecordIdsBySource[RetrievalSource.VAULT]
        val candidates = repository.listMarkdownFiles()
            .asSequence()
            .filter { file ->
                selectedIds == null ||
                    VaultContentRevision.from(file.documentId.toByteArray(Charsets.UTF_8)) in selectedIds
            }
            .take(MAX_CANDIDATE_NOTES)
            .toList()
        val notes = linkedMapOf<String, VaultNote>()
        val documents = linkedMapOf<String, VaultMarkdownDocument>()
        var scannedBytes = 0L

        candidates.forEach { file ->
            val size = file.sizeBytes ?: return@forEach
            if (size < 0L || size > MAX_NOTE_BYTES || scannedBytes + size > MAX_TOTAL_BYTES) return@forEach
            val note = try {
                repository.readMarkdown(file, MAX_NOTE_BYTES)
            } catch (_: VaultReadLimitException) {
                return@forEach
            }
            val actualBytes = note.content.toByteArray(Charsets.UTF_8).size.toLong()
            if (actualBytes > MAX_NOTE_BYTES || scannedBytes + actualBytes > MAX_TOTAL_BYTES) return@forEach
            scannedBytes += actualBytes
            notes[file.documentId] = note
            documents[file.documentId] = VaultMarkdownParser.parse(note.content, file.displayName)
        }

        VaultSearchEngine.search(
            query = query.text,
            files = candidates.filter { it.documentId in notes },
            documents = documents,
            notes = notes,
            limit = minOf(query.limit, MAX_RESULTS)
        ).map { result ->
            val sourceRecordId = VaultContentRevision.from(result.file.documentId.toByteArray(Charsets.UTF_8))
            val modified = result.file.lastModifiedMillis?.takeIf { it >= 0L }?.let(Instant::ofEpochMilli)
            RetrievalEvidence(
                id = "vault:$sourceRecordId",
                source = source,
                sourceRecordId = sourceRecordId,
                title = result.title,
                excerpt = result.snippet,
                method = RetrievalMethod.LEXICAL,
                score = (result.score / MAX_SCORE.toFloat()).coerceIn(0.01f, 1f),
                state = RetrievalEvidenceState.IMPORTED,
                capturedAt = modified,
                updatedAt = modified,
                provenance = "Selected Markdown vault; ${result.file.relativePath}; source revision ${result.sourceRevision}",
                payload = StructuredData.ObjectValue(
                    mapOf(
                        "relative_path" to StructuredData.StringValue(result.file.relativePath),
                        "source_revision" to StructuredData.StringValue(result.sourceRevision),
                        "matched_fields" to StructuredData.ArrayValue(
                            result.matchedFields.map(StructuredData::StringValue)
                        )
                    )
                )
            )
        }
    }

    companion object {
        const val MAX_CANDIDATE_NOTES = 100
        const val MAX_NOTE_BYTES = 256 * 1024L
        const val MAX_TOTAL_BYTES = 8 * 1024 * 1024L
        const val MAX_RESULTS = 50
        private const val MAX_SCORE = 96
    }
}
