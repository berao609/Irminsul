package com.irminsul.codex.domain.vault

/**
 * Dataset split is explicit so training/development samples cannot accidentally qualify a model.
 * Only HELD_OUT_TEST corpora are accepted by the qualification evaluator.
 */
enum class VaultMathRecognitionDatasetSplit { TRAIN, VALIDATION, HELD_OUT_TEST }

enum class VaultMathRecognitionSourceKind { PUBLIC_DATASET, USER_CONSENTED, SYNTHETIC_FIXTURE }

enum class VaultMathRecognitionDifficulty { BASIC, INTERMEDIATE, ADVANCED, ADVERSE }

data class VaultMathRecognitionSampleProvenance(
    val corpusId: String,
    val corpusVersion: String,
    val sourceKind: VaultMathRecognitionSourceKind,
    val sourceArtifactSha256: String,
    val sourcePage: Int,
    val regionLeft: Double? = null,
    val regionTop: Double? = null,
    val regionRight: Double? = null,
    val regionBottom: Double? = null,
    val difficulty: VaultMathRecognitionDifficulty,
    val script: String,
    val annotationCount: Int,
    val adjudicated: Boolean,
    val licenseOrConsentReference: String
) {
    init {
        require(corpusId.isNotBlank() && corpusVersion.isNotBlank())
        require(sourceArtifactSha256.matches(Regex("[a-fA-F0-9]{64}"))) {
            "Source artifacts must be identified by their SHA-256 digest."
        }
        require(sourcePage >= 1)
        val bounds = listOf(regionLeft, regionTop, regionRight, regionBottom)
        require(bounds.all { it == null } || bounds.all { it != null }) {
            "A crop region must provide all four normalized bounds."
        }
        if (bounds.all { it != null }) {
            require(bounds.all { it!!.isFinite() && it in 0.0..1.0 })
            require(regionRight!! > regionLeft!!)
            require(regionBottom!! > regionTop!!)
        }
        require(script.isNotBlank())
        require(annotationCount >= 2) { "At least two independent annotations are required." }
        require(adjudicated) { "Ground truth must be adjudicated before evaluation." }
        require(licenseOrConsentReference.isNotBlank())
    }
}

data class VaultMathRecognitionEvaluationCase(
    val id: String,
    /** Stable provider/model/version label; samples from different recognizers must not mix. */
    val recognizerId: String,
    val profile: VaultVisualAnalysisProfile,
    val referenceLatex: String,
    /** Verbatim recognizer output; null is an explicit abstention. */
    val hypothesisLatex: String?,
    val provenance: VaultMathRecognitionSampleProvenance
) {
    init {
        require(id.isNotBlank())
        require(recognizerId.isNotBlank())
        require(profile == VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS ||
            profile == VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS) {
            "Math evaluation accepts printed or handwritten mathematics only."
        }
        require(referenceLatex.isNotBlank())
        require(hypothesisLatex == null || hypothesisLatex.isNotBlank())
    }
}

/** Immutable identity and release metadata for one held-out labelled corpus version. */
data class VaultMathRecognitionCorpus(
    val corpusId: String,
    val version: String,
    val manifestSha256: String,
    val split: VaultMathRecognitionDatasetSplit,
    val cases: List<VaultMathRecognitionEvaluationCase>
) {
    init {
        require(corpusId.isNotBlank() && version.isNotBlank())
        require(manifestSha256.matches(Regex("[a-fA-F0-9]{64}")))
        require(manifestSha256.equals(calculateManifestSha256(corpusId, version, cases, split), ignoreCase = true)) {
            "The corpus manifest digest does not match its labels and source provenance."
        }
        require(split == VaultMathRecognitionDatasetSplit.HELD_OUT_TEST) {
            "Only a held-out test corpus can qualify a recognition model."
        }
        require(cases.isNotEmpty())
        require(cases.map { it.id }.distinct().size == cases.size)
        require(cases.map { it.recognizerId }.distinct().size == 1) {
            "Each corpus evaluation run must contain predictions from exactly one recognizer."
        }
        require(cases.all {
            it.provenance.corpusId == corpusId && it.provenance.corpusVersion == version
        }) { "Every sample must belong to this exact corpus release." }
        require(cases.all { it.provenance.sourceKind != VaultMathRecognitionSourceKind.SYNTHETIC_FIXTURE }) {
            "Synthetic fixtures are unit tests, not a qualification corpus."
        }
    }

    companion object {
        fun create(
            corpusId: String,
            version: String,
            cases: List<VaultMathRecognitionEvaluationCase>,
            split: VaultMathRecognitionDatasetSplit = VaultMathRecognitionDatasetSplit.HELD_OUT_TEST
        ) = VaultMathRecognitionCorpus(
            corpusId = corpusId,
            version = version,
            manifestSha256 = calculateManifestSha256(corpusId, version, cases, split),
            split = split,
            cases = cases
        )

        fun calculateManifestSha256(
            corpusId: String,
            version: String,
            cases: List<VaultMathRecognitionEvaluationCase>,
            split: VaultMathRecognitionDatasetSplit = VaultMathRecognitionDatasetSplit.HELD_OUT_TEST
        ): String {
            val fields = mutableListOf(corpusId, version, split.name)
            cases.sortedBy { it.id }.forEach { sample ->
                val p = sample.provenance
                fields += listOf(
                    sample.id, sample.profile.name, sample.referenceLatex,
                    p.corpusId, p.corpusVersion, p.sourceKind.name, p.sourceArtifactSha256,
                    p.sourcePage.toString(), p.regionLeft?.toString().orEmpty(),
                    p.regionTop?.toString().orEmpty(), p.regionRight?.toString().orEmpty(),
                    p.regionBottom?.toString().orEmpty(), p.difficulty.name, p.script,
                    p.annotationCount.toString(), p.adjudicated.toString(), p.licenseOrConsentReference
                )
            }
            val canonical = fields.joinToString("\\n") { field ->
                java.util.Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(field.toByteArray(Charsets.UTF_8))
            }
            return java.security.MessageDigest.getInstance("SHA-256")
                .digest(canonical.toByteArray(Charsets.UTF_8))
                .joinToString("") { byte -> "%02x".format(byte) }
        }
    }
}

data class VaultMathRecognitionProfileMetrics(
    val profile: VaultVisualAnalysisProfile,
    val sampleCount: Int,
    val exactMatches: Int,
    val abstentions: Int,
    val exactMatchRate: Double,
    val characterErrorRate: Double,
    val exactMatchWilsonLowerBound: Double
) {
    init {
        require(sampleCount > 0)
        require(exactMatches in 0..sampleCount)
        require(abstentions in 0..sampleCount)
        require(exactMatches + abstentions <= sampleCount)
        require(exactMatchRate.isFinite() && exactMatchRate in 0.0..1.0)
        require(kotlin.math.abs(exactMatchRate - exactMatches.toDouble() / sampleCount) < 1e-9)
        require(characterErrorRate.isFinite() && characterErrorRate >= 0.0)
        require(exactMatchWilsonLowerBound.isFinite() &&
            exactMatchWilsonLowerBound in 0.0..exactMatchRate)
    }
}

data class VaultMathRecognitionEvaluationReport(
    val corpusId: String,
    val corpusVersion: String,
    val corpusManifestSha256: String,
    val sampleCount: Int,
    val exactMatches: Int,
    val abstentions: Int,
    val exactMatchRate: Double,
    val characterErrorRate: Double,
    /** Diagnostic aggregate only. Never use this map to qualify a model. */
    val byProfile: Map<VaultVisualAnalysisProfile, VaultMathRecognitionProfileMetrics>,
    /** Qualification must select one exact recognizer ID and one exact profile from this map. */
    val byRecognizer: Map<String, Map<VaultVisualAnalysisProfile, VaultMathRecognitionProfileMetrics>>
)

object VaultMathRecognitionEvaluator {
    fun evaluate(corpus: VaultMathRecognitionCorpus): VaultMathRecognitionEvaluationReport =
        evaluateCases(corpus.cases, corpus.corpusId, corpus.version, corpus.manifestSha256)

    /**
     * Low-level scorer retained for deterministic unit fixtures only. Production qualification
     * must use [evaluate] with a provenance-validated, held-out corpus.
     */
    internal fun evaluateFixtures(
        cases: List<VaultMathRecognitionEvaluationCase>
    ): VaultMathRecognitionEvaluationReport {
        require(cases.isNotEmpty()) { "At least one labelled sample is required." }
        require(cases.map { it.id }.distinct().size == cases.size) {
            "Evaluation case IDs must be unique."
        }
        val first = cases.first().provenance
        require(cases.all {
            it.provenance.corpusId == first.corpusId &&
                it.provenance.corpusVersion == first.corpusVersion
        }) { "Evaluation fixtures cannot mix corpus releases." }
        return evaluateCases(cases, first.corpusId, first.corpusVersion, "0".repeat(64))
    }

    private fun evaluateCases(
        cases: List<VaultMathRecognitionEvaluationCase>,
        corpusId: String,
        corpusVersion: String,
        manifestSha256: String
    ): VaultMathRecognitionEvaluationReport {
        require(cases.isNotEmpty()) { "At least one labelled sample is required." }
        require(cases.map { it.id }.distinct().size == cases.size) {
            "Evaluation case IDs must be unique."
        }
        val grouped = cases.groupBy { it.profile }
        val profileMetrics = grouped.mapValues { (profile, samples) -> metrics(profile, samples) }
        val recognizerMetrics = cases.groupBy { it.recognizerId }.mapValues { (_, recognizerCases) ->
            recognizerCases.groupBy { it.profile }.mapValues { (profile, samples) -> metrics(profile, samples) }
        }
        val totalReferenceCharacters = cases.sumOf { codePointLength(normalize(it.referenceLatex)) }
        val totalDistance = cases.sumOf(::distanceFor)
        val exact = cases.count { it.hypothesisLatex?.let(::normalize) == normalize(it.referenceLatex) }
        val abstentions = cases.count { it.hypothesisLatex == null }
        return VaultMathRecognitionEvaluationReport(
            corpusId = corpusId,
            corpusVersion = corpusVersion,
            corpusManifestSha256 = manifestSha256,
            sampleCount = cases.size,
            exactMatches = exact,
            abstentions = abstentions,
            exactMatchRate = exact.toDouble() / cases.size,
            characterErrorRate = if (totalReferenceCharacters == 0) 0.0 else totalDistance.toDouble() / totalReferenceCharacters,
            byProfile = profileMetrics,
            byRecognizer = recognizerMetrics
        )
    }

    private fun metrics(
        profile: VaultVisualAnalysisProfile,
        samples: List<VaultMathRecognitionEvaluationCase>
    ): VaultMathRecognitionProfileMetrics {
        val referenceCharacters = samples.sumOf { codePointLength(normalize(it.referenceLatex)) }
        val distance = samples.sumOf(::distanceFor)
        val exact = samples.count {
            it.hypothesisLatex?.let(::normalize) == normalize(it.referenceLatex)
        }
        val abstentions = samples.count { it.hypothesisLatex == null }
        return VaultMathRecognitionProfileMetrics(
            profile = profile,
            sampleCount = samples.size,
            exactMatches = exact,
            abstentions = abstentions,
            exactMatchRate = exact.toDouble() / samples.size,
            characterErrorRate = if (referenceCharacters == 0) 0.0 else distance.toDouble() / referenceCharacters,
            exactMatchWilsonLowerBound = wilsonLowerBound(exact, samples.size)
        )
    }

    private fun distanceFor(sample: VaultMathRecognitionEvaluationCase): Int {
        val reference = normalize(sample.referenceLatex)
        val hypothesis = sample.hypothesisLatex?.let(::normalize)
        return if (hypothesis == null) codePointLength(reference) else editDistance(reference, hypothesis)
    }

    private fun normalize(value: String): String = value.filterNot(Char::isWhitespace)

    private fun codePointLength(value: String): Int = value.codePointCount(0, value.length)

    /** Two-sided 95% Wilson lower confidence bound for the exact-match proportion. */
    private fun wilsonLowerBound(successes: Int, total: Int): Double {
        if (total <= 0) return 0.0
        val z = 1.959963984540054
        val n = total.toDouble()
        val p = successes.toDouble() / n
        val z2 = z * z
        val denominator = 1.0 + z2 / n
        val center = p + z2 / (2.0 * n)
        val margin = z * kotlin.math.sqrt((p * (1.0 - p) + z2 / (4.0 * n)) / n)
        return ((center - margin) / denominator).coerceIn(0.0, 1.0)
    }

    /** Levenshtein distance over Unicode code points, not UTF-16 code units. */
    private fun editDistance(left: String, right: String): Int {
        val a = left.codePoints().toArray()
        val b = right.codePoints().toArray()
        var previous = IntArray(b.size + 1) { it }
        for (i in a.indices) {
            val current = IntArray(b.size + 1)
            current[0] = i + 1
            for (j in b.indices) {
                val substitution = previous[j] + if (a[i] == b[j]) 0 else 1
                current[j + 1] = minOf(previous[j + 1] + 1, current[j] + 1, substitution)
            }
            previous = current
        }
        return previous[b.size]
    }
}

/** Profile-specific acceptance; no cross-model or cross-profile pooling is permitted. */
data class VaultMathRecognitionAcceptanceThresholds(
    val minimumSamples: Int,
    val minimumExactMatchRate: Double,
    val maximumCharacterErrorRate: Double,
    val maximumAbstentionRate: Double,
    val minimumExactMatchWilsonLowerBound: Double = 0.0
) {
    init {
        require(minimumSamples > 0)
        require(minimumExactMatchRate.isFinite() && minimumExactMatchRate in 0.0..1.0)
        require(maximumCharacterErrorRate.isFinite() && maximumCharacterErrorRate >= 0.0)
        require(maximumAbstentionRate.isFinite() && maximumAbstentionRate in 0.0..1.0)
        require(minimumExactMatchWilsonLowerBound.isFinite() &&
            minimumExactMatchWilsonLowerBound in 0.0..1.0)
    }

    fun accepts(metrics: VaultMathRecognitionProfileMetrics): Boolean {
        if (metrics.sampleCount < minimumSamples || metrics.sampleCount <= 0) return false
        val abstentionRate = metrics.abstentions.toDouble() / metrics.sampleCount
        return metrics.exactMatchRate >= minimumExactMatchRate &&
            metrics.characterErrorRate <= maximumCharacterErrorRate &&
            abstentionRate <= maximumAbstentionRate &&
            metrics.exactMatchWilsonLowerBound >= minimumExactMatchWilsonLowerBound
    }
}

fun VaultMathRecognitionEvaluationReport.qualifies(
    recognizerId: String,
    profile: VaultVisualAnalysisProfile,
    thresholds: VaultMathRecognitionAcceptanceThresholds
): Boolean {
    if (recognizerId.isBlank()) return false
    val metrics = byRecognizer[recognizerId]?.get(profile) ?: return false
    return thresholds.accepts(metrics)
}


/** A signed-off result for one exact provider/model/version and one math-recognition profile. */
data class VaultMathRecognitionQualification(
    val qualificationId: String,
    val providerId: String,
    val modelId: String,
    val modelVersion: String,
    val profile: VaultVisualAnalysisProfile,
    val corpusId: String,
    val corpusVersion: String,
    val corpusManifestSha256: String,
    val metrics: VaultMathRecognitionProfileMetrics,
    val thresholds: VaultMathRecognitionAcceptanceThresholds,
    val evaluatedAtEpochMillis: Long,
    val expiresAtEpochMillis: Long
) {
    init {
        require(qualificationId.isNotBlank())
        require(providerId.isNotBlank() && modelId.isNotBlank() && modelVersion.isNotBlank())
        require(profile == VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS ||
            profile == VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS)
        require(metrics.profile == profile)
        require(corpusId.isNotBlank() && corpusVersion.isNotBlank())
        require(corpusManifestSha256.matches(Regex("[a-fA-F0-9]{64}")))
        require(evaluatedAtEpochMillis > 0 && expiresAtEpochMillis > evaluatedAtEpochMillis)
        require(thresholds.accepts(metrics)) { "A failing evaluation cannot create a qualification." }
    }

    fun isCurrentAt(nowEpochMillis: Long): Boolean =
        nowEpochMillis >= evaluatedAtEpochMillis && nowEpochMillis < expiresAtEpochMillis

    companion object {
        fun from(
            report: VaultMathRecognitionEvaluationReport,
            providerId: String,
            modelId: String,
            modelVersion: String,
            profile: VaultVisualAnalysisProfile,
            thresholds: VaultMathRecognitionAcceptanceThresholds,
            evaluatedAtEpochMillis: Long,
            expiresAtEpochMillis: Long
        ): VaultMathRecognitionQualification {
            val recognizerId = providerId + "/" + modelId + "@" + modelVersion
            val metrics = report.byRecognizer[recognizerId]?.get(profile)
                ?: throw IllegalArgumentException("No evaluation exists for this exact recognizer and profile.")
            require(report.corpusManifestSha256.matches(Regex("[a-fA-F0-9]{64}")) &&
                report.corpusManifestSha256 != "0".repeat(64)) {
                "A held-out corpus manifest digest is required for qualification."
            }
            require(thresholds.accepts(metrics)) { "The recognizer did not meet the profile acceptance thresholds." }
            return VaultMathRecognitionQualification(
                qualificationId = recognizerId + "/" + profile.name.lowercase() + "/" + report.corpusVersion + "/" + report.corpusManifestSha256,
                providerId = providerId,
                modelId = modelId,
                modelVersion = modelVersion,
                profile = profile,
                corpusId = report.corpusId,
                corpusVersion = report.corpusVersion,
                corpusManifestSha256 = report.corpusManifestSha256,
                metrics = metrics,
                thresholds = thresholds,
                evaluatedAtEpochMillis = evaluatedAtEpochMillis,
                expiresAtEpochMillis = expiresAtEpochMillis
            )
        }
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


/**
 * The only supported promotion path from evaluation to runtime specialist capability.
 * It requires a validated held-out corpus, exact provider/model/version identity, and passing
 * profile-specific thresholds before persisting the qualification record.
 */
class VaultMathRecognitionQualificationRegistrar(
    private val repository: VaultMathRecognitionQualificationRepository,
    private val clock: () -> Long = System::currentTimeMillis
) {
    suspend fun evaluateAndRegister(
        corpus: VaultMathRecognitionCorpus,
        providerId: String,
        modelId: String,
        modelVersion: String,
        profile: VaultVisualAnalysisProfile,
        thresholds: VaultMathRecognitionAcceptanceThresholds,
        validityMillis: Long
    ): VaultMathRecognitionQualification {
        require(validityMillis > 0)
        val evaluatedAt = clock()
        val expiresAt = Math.addExact(evaluatedAt, validityMillis)
        val report = VaultMathRecognitionEvaluator.evaluate(corpus)
        val qualification = VaultMathRecognitionQualification.from(
            report = report,
            providerId = providerId,
            modelId = modelId,
            modelVersion = modelVersion,
            profile = profile,
            thresholds = thresholds,
            evaluatedAtEpochMillis = evaluatedAt,
            expiresAtEpochMillis = expiresAt
        )
        repository.save(qualification)
        return qualification
    }
}
