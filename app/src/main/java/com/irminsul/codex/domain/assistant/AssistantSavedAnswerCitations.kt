package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.document.DocumentRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

enum class SavedAnswerCitationStatus {
    AVAILABLE_BUT_UNVERIFIED,
    SOURCE_REVISION_MATCHES_SAVE_SNAPSHOT,
    SOURCE_REVISION_CHANGED_SINCE_SAVE,
    SAVE_TIME_REVISION_UNAVAILABLE,
    CURRENT_REVISION_UNAVAILABLE,
    DOCUMENT_MISSING,
    PASSAGE_MISSING,
    LOOKUP_UNAVAILABLE
}

data class SavedAnswerCitationReference(
    val documentId: String,
    val passageOrdinal: Int,
    val documentTitle: String?,
    val status: SavedAnswerCitationStatus,
    val sourceRevisionAtSave: String? = null,
    val currentSourceRevision: String? = null,
    val pageAtSave: Int? = null,
    val selectorAtSave: String? = null
)

/**
 * Resolves only exact document/passages retained in a saved answer.
 *
 * A matching save-time revision proves only that the current Library record matches
 * the snapshot taken when the note was saved. It does not prove which revision the
 * provider saw when it generated the answer.
 */
object AssistantSavedAnswerCitations {
    private data class SaveSnapshot(
        val revision: String?,
        val page: Int?,
        val selector: String?
    )

    suspend fun resolve(
        answer: String,
        documents: DocumentRepository?
    ): List<SavedAnswerCitationReference> = resolve(answer, documents, emptyMap())

    /** Reopens a complete saved Markdown note and compares its save-time snapshots to the Library. */
    suspend fun resolveSavedNote(
        note: String,
        documents: DocumentRepository?
    ): List<SavedAnswerCitationReference> {
        val frontMatter = savedAnswerFrontMatter(note)
        val snapshots = parseSaveSnapshots(frontMatter?.content)
        val answer = frontMatter?.let { note.substring(it.bodyStart) } ?: note
        return resolve(answer, documents, snapshots)
    }

    private data class SavedAnswerFrontMatter(
        val content: String,
        val bodyStart: Int
    )

    /**
     * Only strip a syntactically delimited leading front matter block.
     * A Markdown horizontal rule in ordinary note content is not metadata.
     */
    private fun savedAnswerFrontMatter(note: String): SavedAnswerFrontMatter? {
        if (!note.startsWith("---\n")) return null
        val closingDelimiter = note.indexOf("\n---\n", startIndex = 4)
        if (closingDelimiter < 0) return null
        val bodyStart = closingDelimiter + "\n---\n".length
        return SavedAnswerFrontMatter(
            content = note.substring(4, closingDelimiter),
            bodyStart = bodyStart
        )
    }

    private suspend fun resolve(
        answer: String,
        documents: DocumentRepository?,
        snapshots: Map<Pair<String, Int>, SaveSnapshot>
    ): List<SavedAnswerCitationReference> {
        val targets = AssistantDocumentCitation.targets(answer)
        if (targets.isEmpty()) return emptyList()
        if (documents == null) {
            return targets.map { target ->
                val snapshot = snapshots[target.documentId to target.passageOrdinal]
                SavedAnswerCitationReference(
                    target.documentId, target.passageOrdinal, null,
                    SavedAnswerCitationStatus.LOOKUP_UNAVAILABLE,
                    snapshot?.revision, null, snapshot?.page, snapshot?.selector
                )
            }
        }
        // Library lookups are local repository reads. Resolve a small bounded batch in
        // parallel so a saved note with many citations does not block the reader on 50
        // sequential database round trips. Keep result order identical to marker order.
        val lookupLimit = Semaphore(MAX_CONCURRENT_DOCUMENT_LOOKUPS)
        return coroutineScope {
            targets.map { target ->
                async {
                    lookupLimit.withPermit {
                        val snapshot = snapshots[target.documentId to target.passageOrdinal]
                        try {
                val document = documents.get(target.documentId)
                val passage = document?.passages?.firstOrNull { it.ordinal == target.passageOrdinal }
                val status = when {
                    document == null -> SavedAnswerCitationStatus.DOCUMENT_MISSING
                    passage == null -> SavedAnswerCitationStatus.PASSAGE_MISSING
                    snapshot == null -> SavedAnswerCitationStatus.AVAILABLE_BUT_UNVERIFIED
                    snapshot.revision.isNullOrBlank() || snapshot.revision == "unavailable" ->
                        SavedAnswerCitationStatus.SAVE_TIME_REVISION_UNAVAILABLE
                    document.sourceRevision == null ->
                        SavedAnswerCitationStatus.CURRENT_REVISION_UNAVAILABLE
                    document.sourceRevision == snapshot.revision ->
                        SavedAnswerCitationStatus.SOURCE_REVISION_MATCHES_SAVE_SNAPSHOT
                    else -> SavedAnswerCitationStatus.SOURCE_REVISION_CHANGED_SINCE_SAVE
                }
                SavedAnswerCitationReference(
                    target.documentId, target.passageOrdinal, document?.title, status,
                    snapshot?.revision, document?.sourceRevision, snapshot?.page, snapshot?.selector
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                SavedAnswerCitationReference(
                    target.documentId, target.passageOrdinal, null,
                    SavedAnswerCitationStatus.LOOKUP_UNAVAILABLE,
                    snapshot?.revision, null, snapshot?.page, snapshot?.selector
                )
                        }
                    }
                }
            }.awaitAll()
        }
    }

    /** Parses only the bounded, known YAML fields emitted by AssistantChatViewModel. */
    private fun parseSaveSnapshots(frontMatter: String?): Map<Pair<String, Int>, SaveSnapshot> {
        if (frontMatter == null || frontMatter.length > MAX_SNAPSHOT_FRONT_MATTER_CHARACTERS) {
            return emptyMap()
        }
        val snapshots = linkedMapOf<Pair<String, Int>, SaveSnapshot>()
        val ambiguous = mutableSetOf<Pair<String, Int>>()
        var documentId: String? = null
        var ordinal: Int? = null
        var revision: String? = null
        var page: Int? = null
        var selector: String? = null
        var invalidEntry = false
        val seenFields = mutableSetOf<String>()

        fun commit() {
            val id = documentId
            val index = ordinal
            if (!invalidEntry && id != null && id.isNotBlank() && id.length <= MAX_DOCUMENT_ID_CHARACTERS &&
                id.none(Char::isISOControl) && index != null && index >= 0
            ) {
                val key = id to index
                if (key in ambiguous) {
                    // A duplicate identity is ambiguous; never let last-write-wins
                    // metadata silently choose a historical source revision.
                } else if (key in snapshots) {
                    snapshots.remove(key)
                    ambiguous += key
                } else {
                    val validRevision = revision?.takeIf {
                        it == "unavailable" || it.matches(Regex("[a-f0-9]{64}"))
                    }
                    val validSelector = selector?.takeIf {
                        it.length <= MAX_SOURCE_SELECTOR_CHARACTERS &&
                            it.none(Char::isISOControl)
                    }
                    if (revision == null || validRevision != null) {
                        snapshots[key] = SaveSnapshot(
                            revision = validRevision,
                            page = page?.takeIf { it > 0 },
                            selector = validSelector
                        )
                    }
                }
            }
            documentId = null
            ordinal = null
            revision = null
            page = null
            selector = null
            invalidEntry = false
            seenFields.clear()
        }

        fun markFieldOnce(name: String): Boolean {
            if (seenFields.add(name)) return true
            invalidEntry = true
            return false
        }

        var entryCount = 0
        frontMatter.lineSequence().forEach { line ->
            val trimmed = line.trim()
            when {
                trimmed.startsWith("- document_id:") -> {
                    commit()
                    entryCount += 1
                    if (entryCount > MAX_SAVED_CITATION_SNAPSHOTS) return emptyMap()
                    documentId = unquote(trimmed.substringAfter(":").trim())
                }
                documentId != null && trimmed.startsWith("passage_ordinal:") -> {
                    if (markFieldOnce("passage_ordinal")) ordinal = trimmed.substringAfter(":").trim().toIntOrNull()
                }
                documentId != null && trimmed.startsWith("source_revision_at_save:") -> {
                    if (markFieldOnce("source_revision_at_save")) revision = unquote(trimmed.substringAfter(":").trim())
                }
                documentId != null && trimmed.startsWith("source_page_at_save:") -> {
                    if (markFieldOnce("source_page_at_save")) page = trimmed.substringAfter(":").trim().toIntOrNull()
                }
                documentId != null && trimmed.startsWith("source_selector_at_save:") -> {
                    if (markFieldOnce("source_selector_at_save")) selector = unquote(trimmed.substringAfter(":").trim())
                }
            }
        }
        commit()
        return snapshots
    }

    private fun unquote(value: String): String {
        if (value.length < 2 || value.first() != '"' || value.last() != '"') return value
        return value.substring(1, value.lastIndex)
            .replace("\\n", "\n")
            .replace("\\r", "\r")
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
    }
    private const val MAX_CONCURRENT_DOCUMENT_LOOKUPS = 4
    private const val MAX_SNAPSHOT_FRONT_MATTER_CHARACTERS = 64 * 1024
    private const val MAX_SAVED_CITATION_SNAPSHOTS = 50
    private const val MAX_DOCUMENT_ID_CHARACTERS = 256
    private const val MAX_SOURCE_SELECTOR_CHARACTERS = 512

}
