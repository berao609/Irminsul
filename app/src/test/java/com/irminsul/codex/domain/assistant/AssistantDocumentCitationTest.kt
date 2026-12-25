package com.irminsul.codex.domain.assistant

import org.junit.Assert.assertEquals
import org.junit.Test

class AssistantDocumentCitationTest {
    @Test
    fun extractsDistinctDocumentIdsFromEvidenceMarkers() {
        assertEquals(
            listOf("doc-123", "doc-456"),
            AssistantDocumentCitation.documentIds(
                "First [source:verified:document:doc-123:passage:0], again [source:verified:document:doc-123:passage:2], and [source:verified:document:doc-456:passage:1]."
            )
        )
    }

    @Test
    fun ignoresOtherSourcesAndMalformedMarkers() {
        assertEquals(
            emptyList<String>(),
            AssistantDocumentCitation.documentIds(
                "[source:verified:memory:abc] [source:verified:document::passage:x] [source:document:doc-1]"
            )
        )
    }
}
