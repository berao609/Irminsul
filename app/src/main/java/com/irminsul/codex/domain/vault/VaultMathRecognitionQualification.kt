package com.irminsul.codex.domain.vault

/**
 * Runtime cache of evidence produced by the backend's canonical visual_evaluation.py scorer.
 * This record is imported from the authenticated backend capability endpoint; Android does not
 * create, score, or promote specialist qualifications locally.
 */
data class VaultMathRecognitionQualification(
    val qualificationId: String,
    val providerId: String,
    val modelId: String,
    val modelVersion: String,
    val profile: VaultVisualAnalysisProfile,
    val datasetId: String,
    val datasetVersion: String,
    val datasetSha256: String,
    val evaluatorVersion: String,
    val sampleCount: Int,
    val score: Double,
    val requiredScore: Double,
    val requiredSamples: Int,
    val evaluatedAtEpochMillis: Long,
    val expiresAtEpochMillis: Long,
    val evaluationConfigSha256: String,
    val evidenceSha256: String,
    val categoryCounts: Map<String, Int>,
    val categoryCoverageMet: Boolean,
    val qualified: Boolean
) {
    init {
        require(qualificationId.isNotBlank())
        require(providerId.isNotBlank())
        require(modelId.isNotBlank() && modelVersion == modelId)
        require(profile == VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS ||
            profile == VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS)
        require(datasetId.isNotBlank() && datasetVersion.isNotBlank())
        require(datasetSha256.matches(SHA256))
        require(evaluatorVersion == CURRENT_EVALUATOR_VERSION)
        val expectedRequiredScore = when (profile) {
            VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS -> 0.97
            VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS -> 0.94
            else -> error("Unsupported math profile.")
        }
        require(requiredSamples == 100 && sampleCount >= requiredSamples)
        require(requiredScore == expectedRequiredScore)
        require(score.isFinite() && score in requiredScore..1.0)
        require(evaluatedAtEpochMillis > 0 && expiresAtEpochMillis > evaluatedAtEpochMillis)
        require(evaluationConfigSha256.matches(SHA256) && evidenceSha256.matches(SHA256))
        require(qualificationId == "$providerId/$modelId/$profile/$evidenceSha256")
        require(categoryCoverageMet && MATH_CONTENT_CATEGORIES.all { (categoryCounts[it] ?: 0) >= 5 })
        require(qualified)
    }

    fun isCurrentAt(nowEpochMillis: Long): Boolean =
        nowEpochMillis >= evaluatedAtEpochMillis && nowEpochMillis < expiresAtEpochMillis

    companion object {
        const val CURRENT_EVALUATOR_VERSION = "visual-evaluator-v4"
        val MATH_CONTENT_CATEGORIES = setOf(
            "arithmetic", "algebra", "fractions", "decimals", "radicals",
            "superscripts_subscripts", "greek_symbols", "operators_relations",
            "inequalities", "calculus", "limits_series", "matrices_determinants",
            "vectors_geometry", "piecewise_functions", "multiline_derivations",
            "dense_notation", "ambiguous_glyphs"
        )
        private val SHA256 = Regex("[a-fA-F0-9]{64}")
    }
}

fun interface VaultMathRecognitionQualificationStore {
    suspend fun find(
        providerId: String,
        modelId: String,
        profile: VaultVisualAnalysisProfile
    ): VaultMathRecognitionQualification?
}

interface VaultMathRecognitionQualificationRepository : VaultMathRecognitionQualificationStore {
    suspend fun save(qualification: VaultMathRecognitionQualification)
}
