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

    @Test fun compactSymbolicRelationsAreDetectedWithoutNumericOperands() {
        assertTrue(PdfSelectableMathSegmenter.isEquationCandidate("a = b"))
        assertTrue(PdfSelectableMathSegmenter.isEquationCandidate("f(x) = g(x)"))
        assertTrue(PdfSelectableMathSegmenter.isEquationCandidate("x < y"))
        assertTrue(PdfSelectableMathSegmenter.isEquationCandidate("x != y"))
        assertTrue(PdfSelectableMathSegmenter.isEquationCandidate("P(A) ≠ P(B)"))
        assertTrue(PdfSelectableMathSegmenter.isEquationCandidate("x ∈ S"))
        assertTrue(PdfSelectableMathSegmenter.isEquationCandidate("x → y"))
        assertTrue(PdfSelectableMathSegmenter.isEquationCandidate("a ≡ b"))
        assertTrue(PdfSelectableMathSegmenter.isEquationCandidate("x̂ = ŷ"))
        assertFalse(PdfSelectableMathSegmenter.isEquationCandidate("temperature < threshold"))
    }



    @Test fun combiningMarksRemainInsideEquationTextAndPageOffsets() {
        val page = "Heading\nx̂ = ŷ\nFooter"
        val equation = PdfSelectableMathSegmenter.segment(page)
            .single { it.kind == PdfSelectableMathSegmenter.Kind.EQUATION_CANDIDATE }
        val start = page.indexOf("x̂ = ŷ")
        assertEquals("x̂ = ŷ", equation.text)
        assertEquals(start.toLong(), equation.characterStart)
        assertEquals((start + "x̂ = ŷ".length).toLong(), equation.characterEnd)
        assertEquals(
            equation.text,
            page.substring(equation.characterStart.toInt(), equation.characterEnd.toInt())
        )
    }

    @Test fun provenanceOffsetsRemainUtf16BasedAfterSupplementaryUnicode() {
        val page = "🧭 cover\nE = mc^2\n"
        val equation = PdfSelectableMathSegmenter.segment(page)
            .single { it.kind == PdfSelectableMathSegmenter.Kind.EQUATION_CANDIDATE }

        val expectedStart = page.indexOf("E = mc^2")
        assertEquals(expectedStart.toLong(), equation.characterStart)
        assertEquals((expectedStart + "E = mc^2".length).toLong(), equation.characterEnd)
        assertEquals("E = mc^2", page.substring(
            equation.characterStart.toInt(), equation.characterEnd.toInt()
        ))
    }

    @Test fun crlfPageBoundariesPreserveExactOffsetsAndLineNumbers() {
        val page = "Introduction\r\nE = mc^2\r\nConclusion"
        val segments = PdfSelectableMathSegmenter.segment(page)
        val equation = segments.single {
            it.kind == PdfSelectableMathSegmenter.Kind.EQUATION_CANDIDATE
        }

        assertEquals(2L, equation.lineStart)
        assertEquals(2L, equation.lineEnd)
        assertEquals(page.indexOf("E = mc^2").toLong(), equation.characterStart)
        assertEquals((page.indexOf("E = mc^2") + "E = mc^2".length).toLong(), equation.characterEnd)
        assertEquals("E = mc^2", page.substring(
            equation.characterStart.toInt(), equation.characterEnd.toInt()
        ))
    }

    @Test fun blankPageTextProducesNoSegments() {
        assertTrue(PdfSelectableMathSegmenter.segment(" \n\t\n ").isEmpty())
    }

    @Test fun inlineMathematicsInsideNaturalLanguageRemainsOrdinaryText() {
        assertFalse(PdfSelectableMathSegmenter.isEquationCandidate("This equation is x^2 in the paragraph."))
        assertFalse(PdfSelectableMathSegmenter.isEquationCandidate("The formula x = 3 appears in this sentence."))
        assertFalse(PdfSelectableMathSegmenter.isEquationCandidate("Please calculate 2 + 2 = 4 before continuing."))
        assertFalse(PdfSelectableMathSegmenter.isEquationCandidate("The value of \\frac{x}{y} is described below."))
        assertTrue(PdfSelectableMathSegmenter.isEquationCandidate("x^2 + y^2 = z^2"))
    }

    @Test fun labeledSelectablePageTextRegressionFixturesMeetPrecisionAndRecallGate() {
        // These are labeled extracted-line fixtures for heuristic regression, not a representative PDF corpus.
        val fixtures = listOf(
            true to "E = mc^2",
            true to "x^2 + y^2 = z^2",
            true to "\\frac{a}{b} = c",
            true to "\\sqrt{x^2 + 1}",
            true to "\\sum_{i=1}^{n} i",
            true to "∫_0^1 x dx",
            true to "x < 5",
            true to "2 + 2 = 4",
            true to "f(x) = x^2",
            true to "∂f/∂x = 0",
            true to "3.14 × 2 = 6.28",
            true to "v_0 = 10 m/s",
            true to "\\lim_{x\\to 0} \\frac{\\sin x}{x}",
            true to "a+b=c",
            true to "y = mx + b",
            true to "∇ · F = 0",
            true to "x_1 + x_2 = 10",
            true to "√(x^2 + y^2)",
            true to "P(A|B) = P(A∩B)/P(B)",
            true to "A = πr^2",
            true to "a = b",
            true to "f(x) = g(x)",
            true to "x < y",
            true to "x != y",
            true to "P(A) ≠ P(B)",
            true to "x ∈ S",
            true to "x → y",
            true to "a ≡ b",
            true to "x̂ = ŷ",
            false to "temperature < threshold",
            false to "This equation is x^2 in the paragraph.",
            false to "The result is approximately equal to the previous value.",
            false to "The state-of-the-art extraction pipeline is ready.",
            false to "This sentence contains 2026 and a date.",
            false to "Use version_2 for the updated API.",
            false to "The formula x = 3 appears in this sentence.",
            false to "Please calculate 2 + 2 = 4 before continuing.",
            false to "The value of \\frac{x}{y} is described below.",
            false to "Temperature is 20 C in the experiment.",
            false to "The ratio a/b is shown in the next section.",
            false to "Chapter 2: Introduction to mathematics.",
            false to "A short explanatory paragraph about the method.",
            false to "Read pages 10-12 for more details.",
            false to "The variable x_1 is used as an identifier.",
            false to "Email user@example.com for support.",
            false to "This is a normal sentence with no equation.",
            false to "An example of a chart title: Revenue by month.",
            false to "The equation is shown above.",
            false to "Use x^2 when describing the squared value.",
            false to "The sequence starts at 1 and ends at 10."
        )
        val truePositives = fixtures.count { (expected, line) ->
            expected && PdfSelectableMathSegmenter.isEquationCandidate(line)
        }
        val falsePositives = fixtures.count { (expected, line) ->
            !expected && PdfSelectableMathSegmenter.isEquationCandidate(line)
        }
        val falseNegatives = fixtures.count { (expected, line) ->
            expected && !PdfSelectableMathSegmenter.isEquationCandidate(line)
        }
        val precision = truePositives.toDouble() / (truePositives + falsePositives)
        val recall = truePositives.toDouble() / (truePositives + falseNegatives)
        assertEquals(1.0, precision, 0.0001)
        assertEquals(1.0, recall, 0.0001)
    }
}
