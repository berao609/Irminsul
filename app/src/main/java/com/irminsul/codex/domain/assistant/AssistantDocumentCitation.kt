package com.irminsul.codex.domain.assistant

/** Extracts only document evidence markers using the stable retrieval ID format. */
object AssistantDocumentCitation {
    private val documentMarker = Regex("""\[source:verified:document:(.+?):passage:\d+\]""")

    fun documentIds(text: String): List<String> = documentMarker.findAll(text)
        .map { it.groupValues[1] }
        .filter { it.isNotBlank() }
        .distinct()
        .toList()
}
