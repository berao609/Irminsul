package com.irminsul.codex.domain.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VaultMathRecognitionEvaluatorTest {
    @Test
    fun reportsExactMatchAndCharacterErrorRateSeparatelyForPrintedAndHandwrittenMath() {
        val report = VaultMathRecognitionEvaluator.evaluate(
            listOf(
                sample("printed-1", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, "\\frac{a}{b}", " \\frac { a } { b } "),
                sample("printed-2", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, "x^2+y^2=z^2", "x^2+y^2=z"),
                sample("handwritten-1", VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS, "\\int_0^1 x dx", "\\int_0^1 x dx"),
                sample("handwritten-2", VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS, "a\\neq b", null)
            )
        )

        assertEquals(4, report.sampleCount)
        assertEquals(2, report.exactMatches)
        assertEquals(1, report.abstentions)
        assertEquals(0.5, report.exactMatchRate, 0.0)
        assertEquals(2, report.byProfile.getValue(VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS).sampleCount)
        assertEquals(2, report.byProfile.getValue(VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS).sampleCount)
        assertEquals(1, report.byProfile.getValue(VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS).abstentions)
        assertEquals(0.0, report.byProfile.getValue(VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS).exactMatchRate - 0.5, 0.0)
    }

    @Test
    fun unicodeSymbolsAreComparedAsCodePointsAndNotDroppedAsWhitespace() {
        val exact = VaultMathRecognitionEvaluator.evaluate(
            listOf(sample("unicode", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, "x̂ ≠ ŷ", "x̂≠ŷ"))
        )
        val wrongOperator = VaultMathRecognitionEvaluator.evaluate(
            listOf(sample("operator", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, "x̂ ≠ ŷ", "x̂ = ŷ"))
        )

        assertEquals(1.0, exact.exactMatchRate, 0.0)
        assertEquals(0.0, wrongOperator.exactMatchRate, 0.0)
        assertEquals(1.0 / 5.0, wrongOperator.characterErrorRate, 0.0001)
    }

    @Test
    fun rejectsEmptyCorporaDuplicateIdsAndNonMathProfiles() {
        assertThrows(IllegalArgumentException::class.java) {
            VaultMathRecognitionEvaluator.evaluate(emptyList())
        }
        assertThrows(IllegalArgumentException::class.java) {
            VaultMathRecognitionEvaluator.evaluate(
                listOf(
                    sample("same", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, "x=1", "x=1"),
                    sample("same", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, "y=2", "y=2")
                )
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            sample("notes", VaultVisualAnalysisProfile.HANDWRITTEN_NOTES, "x=1", "x=1")
        }
    }

    private fun sample(
        id: String,
        profile: VaultVisualAnalysisProfile,
        reference: String,
        hypothesis: String?,
        recognizer: String = "fixture/model-v1"
    ) = VaultMathRecognitionEvaluationCase(id, recognizer, profile, reference, hypothesis)

    @Test
    fun qualificationIsIndependentPerProfileAndCountsAbstentions() {
        val report = VaultMathRecognitionEvaluator.evaluate(
            listOf(
                sample("p1", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, "x^2+y^2=z^2", "x^2+y^2=z^2"),
                sample("p2", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, "a=b", "a=b"),
                sample("h1", VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS, "x=1", "x=1"),
                sample("h2", VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS, "y=2", null)
            )
        )
        val threshold = VaultMathRecognitionAcceptanceThresholds(
            minimumSamples = 2,
            minimumExactMatchRate = 0.9,
            maximumCharacterErrorRate = 0.1,
            maximumAbstentionRate = 0.0
        )

        assertTrue(threshold.accepts(report.byProfile.getValue(VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS)))
        assertFalse(threshold.accepts(report.byProfile.getValue(VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS)))
    }

    @Test
    fun invalidAcceptanceThresholdsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            VaultMathRecognitionAcceptanceThresholds(0, 0.9, 0.1, 0.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            VaultMathRecognitionAcceptanceThresholds(10, 1.1, 0.1, 0.0)
        }
    }


    @Test
    fun metricsNeverMixPredictionsFromDifferentRecognizers() {
        val report = VaultMathRecognitionEvaluator.evaluate(
            listOf(
                sample("same-source-a", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, "x=1", "x=1", "provider/model-a@v1"),
                sample("same-source-b", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, "x=1", "x=2", "provider/model-b@v2")
            )
        )

        assertEquals(2, report.byRecognizer.size)
        assertEquals(1.0, report.byRecognizer.getValue("provider/model-a@v1")
            .getValue(VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS).exactMatchRate, 0.0)
        assertEquals(0.0, report.byRecognizer.getValue("provider/model-b@v2")
            .getValue(VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS).exactMatchRate, 0.0)
    }

}
