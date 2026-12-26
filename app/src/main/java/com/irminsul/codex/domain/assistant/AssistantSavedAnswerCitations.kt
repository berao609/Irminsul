package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.document.DocumentRepository
import kotlinx.coroutines.CancellationException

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
        val snapshots = parseSaveSnapshots(note)
        val answer = note.substringAfter("---", "")
            .substringAfter("---", "")
            .trim()
        return resolve(answer, documents, snapshots)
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
        return targets.map { target ->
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

    /** Parses only the bounded, known YAML fields emitted by AssistantChatViewModel. */
    private fun parseSaveSnapshots(note: String): Map<Pair<String, Int>, SaveSnapshot> {
        val frontMatter = note.trimStart().takeIf { it.startsWith("---\n") }
            ?.substringAfter("---\n")?.substringBefore("\n---") ?: return emptyMap()
        val snapshots = linkedMapOf<Pair<String, Int>, SaveSnapshot>()
        var documentId: String? = null
        var ordinal: Int? = null
        var revision: String? = null
        var page: Int? = null
        var selector: String? = null

        fun commit() {
            val id = documentId
            val index = ordinal
            if (id != null && index != null) {
                snapshots[id to index] = SaveSnapshot(revision, page, selector)
            }
            documentId = null
            ordinal = null
            revision = null
            page = null
            selector = null
        }

        frontMatter.lineSequence().forEach { line ->
            val trimmed = line.trim()
            when {
                trimmed.startsWith("- document_id:") -> {
                    commit()
                    documentId = unquote(trimmed.substringAfter(":").trim())
                }
                documentId != null && trimmed.startsWith("passage_ordinal:") ->
                    ordinal = trimmed.substringAfter(":").trim().toIntOrNull()
                documentId != null && trimmed.startsWith("source_revision_at_save:") ->
                    revision = unquote(trimmed.substringAfter(":").trim())
                documentId != null && trimmed.startsWith("source_page_at_save:") ->
                    page = trimmed.substringAfter(":").trim().toIntOrNull()
                documentId != null && trimmed.startsWith("source_selector_at_save:") ->
                    selector = unquote(trimmed.substringAfter(":").trim())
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
}
