package com.irminsul.codex.domain.vault

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class VaultMathRecognitionQualificationRegistrarTest {
    private val now = 1_800_000_000_000L

    private fun corpus(exact: Boolean = true): VaultMathRecognitionCorpus {
        val recognizer = "openrouter/vendor/math-model@v1"
        fun sample(id: String, reference: String) = VaultMathRecognitionEvaluationCase(
            id = id,
            recognizerId = recognizer,
            profile = VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS,
            referenceLatex = reference,
            hypothesisLatex = if (exact) reference else "wrong",
            provenance = VaultMathRecognitionSampleProvenance(
                corpusId = "heldout",
                corpusVersion = "1.0",
                sourceKind = VaultMathRecognitionSourceKind.PUBLIC_DATASET,
                sourceArtifactSha256 = "a".repeat(64),
                sourcePage = 1,
                difficulty = VaultMathRecognitionDifficulty.INTERMEDIATE,
                script = "LaTeX",
                annotationCount = 2,
                adjudicated = true,
                licenseOrConsentReference = "license:verified"
            )
        )
        return VaultMathRecognitionCorpus(
            corpusId = "heldout",
            version = "1.0",
            manifestSha256 = if (exact) "b".repeat(64) else "c".repeat(64),
            split = VaultMathRecognitionDatasetSplit.HELD_OUT_TEST,
            cases = listOf(sample("sample-1", "x=1"), sample("sample-2", "y=2"))
        )
    }

    @Test fun registrarPersistsOnlySuccessfulExactVersionQualification() = runBlocking {
        var saved: VaultMathRecognitionQualification? = null
        val repository = object : VaultMathRecognitionQualificationRepository {
            override suspend fun find(
                providerId: String,
                modelId: String,
                profile: VaultVisualAnalysisProfile
            ): VaultMathRecognitionQualification? = saved

            override suspend fun save(qualification: VaultMathRecognitionQualification) {
                saved = qualification
            }
        }
        val registrar = VaultMathRecognitionQualificationRegistrar(repository) { now }
        val qualification = registrar.evaluateAndRegister(
            corpus = corpus(),
            providerId = "openrouter",
            modelId = "vendor/math-model",
            modelVersion = "v1",
            profile = VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS,
            thresholds = VaultMathRecognitionAcceptanceThresholds(2, 1.0, 0.0, 0.0),
            validityMillis = 60_000
        )

        assertEquals(qualification, saved)
        assertEquals(now, qualification.evaluatedAtEpochMillis)
        assertEquals(now + 60_000, qualification.expiresAtEpochMillis)
    }

    @Test fun registrarNeverPersistsFailedEvaluation() = runBlocking {
        var saved = false
        val repository = object : VaultMathRecognitionQualificationRepository {
            override suspend fun find(
                providerId: String,
                modelId: String,
                profile: VaultVisualAnalysisProfile
            ): VaultMathRecognitionQualification? = null

            override suspend fun save(qualification: VaultMathRecognitionQualification) {
                saved = true
            }
        }
        val registrar = VaultMathRecognitionQualificationRegistrar(repository) { now }

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                registrar.evaluateAndRegister(
                    corpus = corpus(exact = false),
                    providerId = "openrouter",
                    modelId = "vendor/math-model",
                    modelVersion = "v1",
                    profile = VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS,
                    thresholds = VaultMathRecognitionAcceptanceThresholds(2, 0.95, 0.0, 0.0),
                    validityMillis = 60_000
                )
            }
        }
        assertFalse(saved)
    }

    @Test fun registrarRejectsNonPositiveValidity() = runBlocking {
        val repository = object : VaultMathRecognitionQualificationRepository {
            override suspend fun find(
                providerId: String,
                modelId: String,
                profile: VaultVisualAnalysisProfile
            ): VaultMathRecognitionQualification? = null
            override suspend fun save(qualification: VaultMathRecognitionQualification) = Unit
        }
        val registrar = VaultMathRecognitionQualificationRegistrar(repository) { now }

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                registrar.evaluateAndRegister(
                    corpus(), "openrouter", "vendor/math-model", "v1",
                    VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS,
                    VaultMathRecognitionAcceptanceThresholds(2, 1.0, 0.0, 0.0),
                    0
                )
            }
        }
    }
}
