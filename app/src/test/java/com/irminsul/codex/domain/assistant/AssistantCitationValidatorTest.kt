package com.irminsul.codex.domain.assistant

import org.junit.Assert.assertEquals
import org.junit.Test

class AssistantCitationValidatorTest {
    @Test
    fun preservesMarkersForEvidenceIncludedInTheCurrentTurn() {
        assertEquals(
            "The PDF states this [source:verified:doc-17].",
            AssistantCitationValidator.validate(
                "The PDF states this [source:doc-17].",
                setOf("doc-17")
            )
        )
    }

    @Test
    fun replacesFabricatedAndUnknownEvidenceIds() {
        assertEquals(
            "Claim [unverified citation] and [unverified citation].",
            AssistantCitationValidator.validate(
                "Claim [source:invented] and [source:old-turn].",
                setOf("doc-17")
            )
        )
    }

    @Test
    fun replacesMalformedAndEmptyMarkers() {
        assertEquals(
            "A [unverified citation] B [unverified citation] C",
            AssistantCitationValidator.validate(
                "A [source:bad id] B [source:] C",
                setOf("bad", "id")
            )
        )
    }

    @Test
    fun allowsRepeatedUseOfTheSameVerifiedEvidence() {
        assertEquals(
            "[source:verified:doc-17] supports this; see also [source:verified:doc-17].",
            AssistantCitationValidator.validate(
                "[source:doc-17] supports this; see also [source:doc-17].",
                setOf("doc-17")
            )
        )
    }

    @Test
    fun leavesOrdinaryTextAndNonCitationBracketSyntaxUnchanged() {
        val text = "Use [1, 2] and [source] as literal examples."
        assertEquals(text, AssistantCitationValidator.validate(text, setOf("doc-17")))
    }
}
