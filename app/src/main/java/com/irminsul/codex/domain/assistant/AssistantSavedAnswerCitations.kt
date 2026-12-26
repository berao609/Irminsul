package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.document.DocumentRepository
import kotlinx.coroutines.CancellationException

enum class SavedAnswerCitationStatus {
    AVAILABLE_BUT_UNVERIFIED,
    DOCUMENT_MISSING,
    PASSAGE_MISSING,
    LOOKUP_UNAVAILABLE
}

data class SavedAnswerCitationReference(
    val documentId: String,
    val passageOrdinal: Int,
    val documentTitle: String?,
    val status: SavedAnswerCitationStatus
)

/**
 * Resolves only the exact verified-document markers retained in a saved answer.
 * Availability is not proof that the source is unchanged: the answer format does
 * not capture the source revision at generation time, so a present passage stays
 * explicitly unverified when reopened.
 */
object AssistantSavedAnswerCitations {
    suspend fun resolve(
        answer: String,
        documents: DocumentRepository?
    ): List<SavedAnswerCitationReference> {
        val targets = AssistantDocumentCitation.targets(answer)
        if (targets.isEmpty()) return emptyList()
        if (documents == null) {
            return targets.map {
                SavedAnswerCitationReference(
                    it.documentId, it.passageOrdinal, null,
                    SavedAnswerCitationStatus.LOOKUP_UNAVAILABLE
                )
            }
        }
        return targets.map { target ->
            try {
                val document = documents.get(target.documentId)
                when {
                    document == null -> SavedAnswerCitationReference(
                        target.documentId, target.passageOrdinal, null,
                        SavedAnswerCitationStatus.DOCUMENT_MISSING
                    )
                    document.passages.none { it.ordinal == target.passageOrdinal } ->
                        SavedAnswerCitationReference(
                            target.documentId, target.passageOrdinal, document.title,
                            SavedAnswerCitationStatus.PASSAGE_MISSING
                        )
                    else -> SavedAnswerCitationReference(
                        target.documentId, target.passageOrdinal, document.title,
                        SavedAnswerCitationStatus.AVAILABLE_BUT_UNVERIFIED
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                SavedAnswerCitationReference(
                    target.documentId, target.passageOrdinal, null,
                    SavedAnswerCitationStatus.LOOKUP_UNAVAILABLE
                )
            }
        }
    }
}
