package com.irminsul.codex.domain.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfSelectableMathSegmenterTest {
    @Test fun segmentsEquationCandidatesWithoutDiscardingSurroundingText() {
        val segments = PdfSelectableMathSegmenter.segment(
            "A short introduction.\nE = mc^2\nThis is the explanatory paragraph.\n" +
                "x^2 + y^2 = z^2\nThe final sentence."
        )

        assertEquals(
            listOf(
                PdfSelectableMathSegmenter.Kind.TEXT,
                PdfSelectableMathSegmenter.Kind.EQUATION_CANDIDATE,
                PdfSelectableMathSegmenter.Kind.TEXT,
                PdfSelectableMathSegmenter.Kind.EQUATION_CANDIDATE,
                PdfSelectableMathSegmenter.Kind.TEXT
            ),
            segments.map { it.kind }
        )
        assertEquals("E = mc^2", segments[1].text)
        assertEquals(2L, segments[1].lineStart)
        assertEquals(2L, segments[1].lineEnd)
        assertEquals("x^2 + y^2 = z^2", segments[3].text)
    }

    @Test fun groupsConsecutiveEquationLinesAndRetainsOriginalLineNumbers() {
        val segments = PdfSelectableMathSegmenter.segment(
            "Heading\n\\frac{a}{b} = c\n\\sqrt{x} = y\nCaption"
        )
        val equation = segments.single { it.kind == PdfSelectableMathSegmenter.Kind.EQUATION_CANDIDATE }
        assertEquals("\\frac{a}{b} = c\n\\sqrt{x} = y", equation.text)
        assertEquals(2L, equation.lineStart)
        assertEquals(3L, equation.lineEnd)
    }

    @Test fun ordinaryProseAndSimpleHyphenatedTextAreNotEquationCandidates() {
        assertFalse(PdfSelectableMathSegmenter.isEquationCandidate("The result is approximately equal to the previous value."))
        assertFalse(PdfSelectableMathSegmenter.isEquationCandidate("state-of-the-art extraction pipeline"))
        assertFalse(PdfSelectableMathSegmenter.isEquationCandidate("This sentence contains 2026 and a date."))
    }

    @Test fun explicitMathematicalNotationIsFlaggedForReview() {
        assertTrue(PdfSelectableMathSegmenter.isEquationCandidate("∫_0^1 x dx"))
        assertTrue(PdfSelectableMathSegmenter.isEquationCandidate("a^2 + b^2 = c^2"))
        assertTrue(PdfSelectableMathSegmenter.isEquationCandidate("a+b=c"))
        assertTrue(PdfSelectableMathSegmenter.isEquationCandidate("x < 5"))
        assertTrue(PdfSelectableMathSegmenter.isEquationCandidate("\\frac{x+1}{y}"))
    }

    @Test fun blankPageTextProducesNoSegments() {
        assertTrue(PdfSelectableMathSegmenter.segment(" \n\t\n ").isEmpty())
    }
}
