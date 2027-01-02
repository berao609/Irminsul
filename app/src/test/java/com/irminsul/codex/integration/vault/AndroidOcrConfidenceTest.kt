package com.irminsul.codex.integration.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AndroidOcrConfidenceTest {
    @Test
    fun computesCharacterWeightedConfidenceAcrossLines() {
        val result = weightedOcrConfidence(listOf(10 to 0.9f, 30 to 0.7f))
        assertEquals(0.75, result!!, 0.0001)
    }

    @Test
    fun reportsUnknownWhenAnOlderModelDoesNotExposeConfidence() {
        assertNull(weightedOcrConfidence(listOf(10 to 0.9f, 8 to 0f)))
    }

    @Test
    fun ignoresEmptyLinesButRejectsInvalidConfidence() {
        assertEquals(0.8, weightedOcrConfidence(listOf(0 to 0f, 5 to 0.8f))!!, 0.0001)
        assertNull(weightedOcrConfidence(listOf(5 to Float.NaN)))
    }
}
