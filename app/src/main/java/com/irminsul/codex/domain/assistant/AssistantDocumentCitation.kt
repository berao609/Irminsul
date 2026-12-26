package com.irminsul.codex.domain.assistant

data class AssistantDocumentCitationTarget(val documentId: String, val passageOrdinal: Int)

object AssistantDocumentCitation {
    private const val MAX_DOCUMENT_ID_CHARACTERS = 256
    const val MAX_CITATION_TARGETS = 50

    private val marker = Regex(
        """\[source:verified:document:([^\]\r\n]{1,256}):passage:(\d{1,10})\]"""
    )

    /**
     * Resolve a bounded set of exact targets. Saved Markdown is user-editable,
     * so citation markers must not trigger unbounded repository lookups or oversized IDs.
     */
    fun targets(text: String): List<AssistantDocumentCitationTarget> = marker.findAll(text)
        .mapNotNull { match ->
            val id = match.groupValues[1].takeIf {
                it.isNotBlank() && it.none(Char::isISOControl)
            } ?: return@mapNotNull null
            val ordinal = match.groupValues[2].toIntOrNull() ?: return@mapNotNull null
            AssistantDocumentCitationTarget(id, ordinal)
        }
        .distinct()
        .take(MAX_CITATION_TARGETS)
        .toList()
}
