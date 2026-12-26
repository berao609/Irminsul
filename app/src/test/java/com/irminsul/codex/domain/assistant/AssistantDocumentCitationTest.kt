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
    @Test
    fun rejectsOversizedIdsControlCharactersAndOverflowingOrdinals() {
        val oversized = "x".repeat(257)
        val answer = listOf(
            "[source:verified:document:$oversized:passage:0]",
            "[source:verified:document:doc-1:passage:2147483648]",
            "[source:verified:document:doc-2:passage:-1]",
            "[source:verified:document:bad\u0000id:passage:0]"
        ).joinToString(" ")

        assertEquals(emptyList<AssistantDocumentCitationTarget>(), AssistantDocumentCitation.targets(answer))
    }

    @Test
    fun capsUniqueCitationTargetsAfterDeduplication() {
        val repeated = List(60) { "[source:verified:document:doc-repeat:passage:0]" }
        val unique = (1..50).map { "[source:verified:document:doc-$it:passage:0]" }
        val targets = AssistantDocumentCitation.targets((repeated + unique).joinToString(" "))

        assertEquals(AssistantDocumentCitation.MAX_CITATION_TARGETS, targets.size)
        assertEquals("doc-repeat", targets.first().documentId)
        assertEquals("doc-50", targets.last().documentId)
    }

}
