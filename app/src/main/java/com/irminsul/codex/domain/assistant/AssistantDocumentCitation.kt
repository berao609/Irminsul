package com.irminsul.codex.domain.assistant

data class AssistantDocumentCitationTarget(val documentId: String, val passageOrdinal: Int)

object AssistantDocumentCitation {
    private val marker = Regex("""\[source:verified:document:(.+?):passage:(\d+)\]""")
    fun targets(text: String): List<AssistantDocumentCitationTarget> = marker.findAll(text)
        .mapNotNull { match ->
            val id = match.groupValues[1].takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val ordinal = match.groupValues[2].toIntOrNull() ?: return@mapNotNull null
            AssistantDocumentCitationTarget(id, ordinal)
        }.distinct().toList()
}
