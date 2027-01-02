package com.irminsul.codex.domain.assistant

/**
 * Validates provider-authored source markers against evidence supplied for the current turn.
 * Invalid markers remain visible as unverified references instead of looking authoritative.
 */
object AssistantCitationValidator {
    private val markerLike = Regex("""\[source:[^\]\r\n]*(?:\]|$)""")
    private val completeMarker = Regex("""^\[source:([A-Za-z0-9][A-Za-z0-9._:-]{0,127})\]$""")

    fun validate(text: String, allowedEvidenceIds: Set<String>): String {
        if (text.isEmpty() || !text.contains("[source:")) return text
        return markerLike.replace(text) { match ->
            val token = match.value
            val id = completeMarker.matchEntire(token)?.groupValues?.getOrNull(1)
            if (id != null && id in allowedEvidenceIds) "[source:verified:$id]" else "[unverified citation]"
        }
    }
}
