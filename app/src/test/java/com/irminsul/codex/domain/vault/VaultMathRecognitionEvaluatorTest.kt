package com.irminsul.codex.domain.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class VaultMathRecognitionEvaluatorTest {
    @Test
    fun reportsExactMatchAndCharacterErrorRateSeparatelyForPrintedAndHandwrittenMath() {
        val report = VaultMathRecognitionEvaluator.evaluateFixtures(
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
        val exact = VaultMathRecognitionEvaluator.evaluateFixtures(
            listOf(sample("unicode", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, "x̂ ≠ ŷ", "x̂≠ŷ"))
        )
        val wrongOperator = VaultMathRecognitionEvaluator.evaluateFixtures(
            listOf(sample("operator", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, "x̂ ≠ ŷ", "x̂ = ŷ"))
        )

        assertEquals(1.0, exact.exactMatchRate, 0.0)
        assertEquals(0.0, wrongOperator.exactMatchRate, 0.0)
        assertEquals(1.0 / 5.0, wrongOperator.characterErrorRate, 0.0001)
    }

    @Test
    fun rejectsEmptyCorporaDuplicateIdsAndNonMathProfiles() {
        assertThrows(IllegalArgumentException::class.java) {
            VaultMathRecognitionEvaluator.evaluateFixtures(emptyList())
        }
        assertThrows(IllegalArgumentException::class.java) {
            VaultMathRecognitionEvaluator.evaluateFixtures(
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
    ) = VaultMathRecognitionEvaluationCase(
        id, recognizer, profile, reference, hypothesis,
        VaultMathRecognitionSampleProvenance(
            corpusId = "unit-fixtures",
            corpusVersion = "1",
            sourceKind = VaultMathRecognitionSourceKind.SYNTHETIC_FIXTURE,
            sourceArtifactSha256 = "a".repeat(64),
            sourcePage = 1,
            difficulty = VaultMathRecognitionDifficulty.INTERMEDIATE,
            script = "LaTeX",
            annotationCount = 2,
            adjudicated = true,
            licenseOrConsentReference = "synthetic-unit-fixture"
        )
    )

    @Test
    fun qualificationIsIndependentPerProfileAndCountsAbstentions() {
        val report = VaultMathRecognitionEvaluator.evaluateFixtures(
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

        assertTrue(report.qualifies("fixture/model-v1", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, threshold))
        assertFalse(report.qualifies("fixture/model-v1", VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS, threshold))
        assertFalse(report.qualifies("unseen/model", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, threshold))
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
        val report = VaultMathRecognitionEvaluator.evaluateFixtures(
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


    @Test
    fun heldOutCorpusRequiresVerifiedSourceProvenanceAndUsesExactRecognizerMetrics() {
        val corpusCases = listOf(
            sample("heldout-1", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, "\\frac{a}{b}", "\\frac{a}{b}")
                .copy(provenance = heldOutProvenance()),
            sample("heldout-2", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, "x^2=1", "x^2=1")
                .copy(provenance = heldOutProvenance())
        )
        val corpus = VaultMathRecognitionCorpus.create(
            corpusId = "printed-math-v1",
            version = "1.0.0",
            cases = corpusCases
        )
        val report = VaultMathRecognitionEvaluator.evaluate(corpus)

        assertEquals("printed-math-v1", report.corpusId)
        assertEquals("1.0.0", report.corpusVersion)
        assertEquals("b".repeat(64), report.corpusManifestSha256)
        assertTrue(report.qualifies(
            "fixture/model-v1",
            VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS,
            VaultMathRecognitionAcceptanceThresholds(2, 1.0, 0.0, 0.0)
        ))
    }

    @Test
    fun corpusRejectsTrainingSplitsMixedReleasesAndSyntheticFixtures() {
        val heldOut = sample(
            "heldout", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, "x=1", "x=1"
        ).copy(provenance = heldOutProvenance())
        assertThrows(IllegalArgumentException::class.java) {
            VaultMathRecognitionCorpus.create(
                "printed-math-v1", "1.0.0", listOf(heldOut),
                VaultMathRecognitionDatasetSplit.TRAIN
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            VaultMathRecognitionCorpus.create(
                "printed-math-v1", "1.0.0",
                listOf(heldOut.copy(provenance = heldOutProvenance(corpusVersion = "0.9.0")))
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            VaultMathRecognitionCorpus.create(
                "unit-fixtures", "1",
                listOf(sample("synthetic", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, "x=1", "x=1"))
            )
        }

        assertThrows(IllegalArgumentException::class.java) {
            VaultMathRecognitionCorpus.create(
                "printed-math-v1",
                "1.0.0",
                listOf(
                    heldOut.copy(id = "model-a", recognizerId = "provider/model-a@v1"),
                    heldOut.copy(id = "model-b", recognizerId = "provider/model-b@v1")
                )
            )
        }
    }

    @Test
    fun provenanceRejectsMalformedHashesUnadjudicatedLabelsAndInvalidRegions() {
        assertThrows(IllegalArgumentException::class.java) {
            heldOutProvenance(sourceArtifactSha256 = "not-a-sha256")
        }
        assertThrows(IllegalArgumentException::class.java) {
            heldOutProvenance(adjudicated = false)
        }
        assertThrows(IllegalArgumentException::class.java) {
            heldOutProvenance(regionLeft = 0.8, regionTop = 0.2, regionRight = 0.4, regionBottom = 0.9)
        }
    }

    @Test
    fun wilsonConfidenceBoundPreventsTinyPerfectCorpusFromPassingStrictGate() {
        val report = VaultMathRecognitionEvaluator.evaluateFixtures(
            listOf(sample("tiny", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, "x=1", "x=1"))
        )
        val metrics = report.byRecognizer.getValue("fixture/model-v1")
            .getValue(VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS)

        assertEquals(1.0, metrics.exactMatchRate, 0.0)
        assertTrue(metrics.exactMatchWilsonLowerBound < 0.5)
        assertFalse(report.qualifies(
            "fixture/model-v1",
            VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS,
            VaultMathRecognitionAcceptanceThresholds(1, 1.0, 0.0, 0.0, 0.5)
        ))
    }

    private fun heldOutProvenance(
        corpusVersion: String = "1.0.0",
        sourceArtifactSha256: String = "d".repeat(64),
        adjudicated: Boolean = true,
        regionLeft: Double? = null,
        regionTop: Double? = null,
        regionRight: Double? = null,
        regionBottom: Double? = null
    ) = VaultMathRecognitionSampleProvenance(
        corpusId = "printed-math-v1",
        corpusVersion = corpusVersion,
        sourceKind = VaultMathRecognitionSourceKind.PUBLIC_DATASET,
        sourceArtifactSha256 = sourceArtifactSha256,
        sourcePage = 3,
        regionLeft = regionLeft,
        regionTop = regionTop,
        regionRight = regionRight,
        regionBottom = regionBottom,
        difficulty = VaultMathRecognitionDifficulty.ADVANCED,
        script = "LaTeX",
        annotationCount = 3,
        adjudicated = adjudicated,
        licenseOrConsentReference = "dataset-license:approved"
    )


    @Test
    fun qualificationFactoryPinsProviderModelVersionCorpusAndProfile() {
        val recognizer = "openrouter/vendor/math-model@v1"
        val cases = listOf(
            sample("qualify-1", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, "x=1", "x=1", recognizer)
                .copy(provenance = heldOutProvenance()),
            sample("qualify-2", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, "y=2", "y=2", recognizer)
                .copy(provenance = heldOutProvenance())
        )
        val report = VaultMathRecognitionEvaluator.evaluate(
            VaultMathRecognitionCorpus.create(
                "printed-math-v1", "1.0.0", cases
            )
        )
        val qualification = VaultMathRecognitionQualification.from(
            report, "openrouter", "vendor/math-model", "v1",
            VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS,
            VaultMathRecognitionAcceptanceThresholds(2, 1.0, 0.0, 0.0),
            1_800_000_000_000, 1_800_086_400_000
        )

        assertEquals("openrouter", qualification.providerId)
        assertEquals("vendor/math-model", qualification.modelId)
        assertEquals("v1", qualification.modelVersion)
        assertEquals("printed-math-v1", qualification.corpusId)
        assertEquals("e".repeat(64), qualification.corpusManifestSha256)
        assertTrue(qualification.isCurrentAt(1_800_000_000_001))
        assertFalse(qualification.isCurrentAt(1_800_086_400_000))
    }

    @Test
    fun qualificationFactoryRejectsWrongModelVersionAndFailingThresholds() {
        val recognizer = "openrouter/vendor/math-model@v1"
        val cases = listOf(
            sample("qualify-fail-1", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, "x=1", "x=2", recognizer)
                .copy(provenance = heldOutProvenance()),
            sample("qualify-fail-2", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, "y=2", "y=3", recognizer)
                .copy(provenance = heldOutProvenance())
        )
        val report = VaultMathRecognitionEvaluator.evaluate(
            VaultMathRecognitionCorpus.create(
                "printed-math-v1", "1.0.0", cases
            )
        )
        assertThrows(IllegalArgumentException::class.java) {
            VaultMathRecognitionQualification.from(
                report, "openrouter", "vendor/math-model", "v2",
                VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS,
                VaultMathRecognitionAcceptanceThresholds(2, 0.9, 0.0, 0.0),
                1_800_000_000_000, 1_800_086_400_000
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            VaultMathRecognitionQualification.from(
                report, "openrouter", "vendor/math-model", "v1",
                VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS,
                VaultMathRecognitionAcceptanceThresholds(2, 1.0, 0.0, 0.0),
                1_800_000_000_000, 1_800_086_400_000
            )
        }
    }


    @Test
    fun corpusManifestDigestChangesWhenGroundTruthOrSourceProvenanceChanges() {
        val base = sample(
            "digest-sample", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, "x=1", "x=1"
        ).copy(provenance = heldOutProvenance())
        val original = VaultMathRecognitionCorpus.create("printed-math-v1", "1.0.0", listOf(base))
        val changedLabel = base.copy(referenceLatex = "x=2")
        val changedSource = base.copy(provenance = heldOutProvenance(sourceArtifactSha256 = "e".repeat(64)))

        assertNotEquals(
            original.manifestSha256,
            VaultMathRecognitionCorpus.calculateManifestSha256("printed-math-v1", "1.0.0", listOf(changedLabel))
        )
        assertNotEquals(
            original.manifestSha256,
            VaultMathRecognitionCorpus.calculateManifestSha256("printed-math-v1", "1.0.0", listOf(changedSource))
        )
        // A different recognizer's output is not part of the corpus identity.
        assertEquals(
            original.manifestSha256,
            VaultMathRecognitionCorpus.calculateManifestSha256(
                "printed-math-v1", "1.0.0",
                listOf(base.copy(recognizerId = "provider/other-model@v9", hypothesisLatex = "incorrect"))
            )
        )
    }

}
