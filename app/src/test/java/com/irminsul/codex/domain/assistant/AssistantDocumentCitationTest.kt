package com.irminsul.codex.domain.assistant

import org.junit.Assert.assertEquals
import org.junit.Test

class AssistantDocumentCitationTest {
    @Test fun extractsExactDocumentAndPassageTargets() {
        assertEquals(
            listOf(AssistantDocumentCitationTarget("doc-123", 0), AssistantDocumentCitationTarget("doc-123", 2), AssistantDocumentCitationTarget("doc-456", 1)),
            AssistantDocumentCitation.targets("First [source:verified:document:doc-123:passage:0], again [source:verified:document:doc-123:passage:2], and [source:verified:document:doc-456:passage:1].")
        )
    }
    @Test fun ignoresOtherSourcesAndMalformedMarkers() {
        assertEquals(emptyList<AssistantDocumentCitationTarget>(), AssistantDocumentCitation.targets("[source:verified:memory:abc] [source:verified:document::passage:x] [source:document:doc-1]"))
    }
}
