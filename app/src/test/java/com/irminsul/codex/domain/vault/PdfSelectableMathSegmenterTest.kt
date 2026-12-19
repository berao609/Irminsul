package com.irminsul.codex.domain.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfSelectableMathSegmenterTest {
    @Test fun extractsEquationCandidatesAndPreservesSurroundingText() {
        val page = "A short introduction.\nE = mc^2\nThis is the explanatory paragraph.\n" +
            "x^2 + y^2 = z^2\nThe final sentence."
        val segments = PdfSelectableMathSegmenter.segment(page)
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
        val equation = segments[1]
        assertEquals("E = mc^2", equation.text)
        assertEquals(2L, equation.lineStart)
        assertEquals(2L, equation.lineEnd)
        assertEquals(page.indexOf("E = mc^2").toLong(), equation.characterStart)
        assertEquals((page.indexOf("E = mc^2") + "E = mc^2".length).toLong(), equation.characterEnd)
    }

    @Test fun groupsAdjacentEquationLinesAndRetainsExactPageOffsets() {
        val page = "Heading\n\\frac{a}{b} = c\n\\sqrt{x} = y\nCaption"
        val equation = PdfSelectableMathSegmenter.segment(page)
            .single { it.kind == PdfSelectableMathSegmenter.Kind.EQUATION_CANDIDATE }
        assertEquals("\\frac{a}{b} = c\n\\sqrt{x} = y", equation.text)
        assertEquals(2L, equation.lineStart)
        assertEquals(3L, equation.lineEnd)
        assertEquals(page.indexOf("\\frac").toLong(), equation.characterStart)
        assertEquals(page.indexOf("\nCaption").toLong(), equation.characterEnd)
    }

    @Test fun blankLinesRemainBoundariesAndOffsetsRemainPageRelative() {
        val page = "x = 1\n\n y = 2 "
        val equations = PdfSelectableMathSegmenter.segment(page)
            .filter { it.kind == PdfSelectableMathSegmenter.Kind.EQUATION_CANDIDATE }
        assertEquals(2, equations.size)
        assertEquals(1L, equations[0].lineStart)
        assertEquals(3L, equations[1].lineStart)
        assertEquals(page.indexOf("y = 2").toLong(), equations[1].characterStart)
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
