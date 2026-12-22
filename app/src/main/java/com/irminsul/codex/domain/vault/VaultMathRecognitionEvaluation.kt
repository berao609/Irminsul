package com.irminsul.codex.domain.vault

/**
 * A labelled math-recognition sample. References are curator-authored ground truth; hypotheses
 * must be the recognizer's verbatim LaTeX output. Null hypotheses are explicit abstentions.
 */
data class VaultMathRecognitionEvaluationCase(
    val id: String,
    /** Stable provider/model/version label; samples from different recognizers must not mix. */
    val recognizerId: String,
    val profile: VaultVisualAnalysisProfile,
    val referenceLatex: String,
    val hypothesisLatex: String?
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

data class VaultMathRecognitionProfileMetrics(
    val profile: VaultVisualAnalysisProfile,
    val sampleCount: Int,
    val exactMatches: Int,
    val abstentions: Int,
    val exactMatchRate: Double,
    val characterErrorRate: Double
)

data class VaultMathRecognitionEvaluationReport(
    val sampleCount: Int,
    val exactMatches: Int,
    val abstentions: Int,
    val exactMatchRate: Double,
    val characterErrorRate: Double,
    val byProfile: Map<VaultVisualAnalysisProfile, VaultMathRecognitionProfileMetrics>,
    val byRecognizer: Map<String, Map<VaultVisualAnalysisProfile, VaultMathRecognitionProfileMetrics>>
)

/**
 * Deterministic corpus scorer. It deliberately does not score model confidence as correctness:
 * only exact normalized transcription and edit distance against labelled references count.
 * Whitespace is ignored, but operators, grouping, scripts, and symbol order are preserved.
 */
object VaultMathRecognitionEvaluator {
    fun evaluate(cases: List<VaultMathRecognitionEvaluationCase>): VaultMathRecognitionEvaluationReport {
        require(cases.isNotEmpty()) { "At least one labelled sample is required." }
        require(cases.map { it.id }.distinct().size == cases.size) {
            "Evaluation case IDs must be unique."
        }

        val grouped = cases.groupBy { it.profile }
        val profileMetrics = grouped.mapValues { (profile, samples) ->
            metrics(profile, samples)
        }
        val recognizerMetrics = cases.groupBy { it.recognizerId }.mapValues { (_, recognizerCases) ->
            recognizerCases.groupBy { it.profile }.mapValues { (profile, samples) -> metrics(profile, samples) }
        }
        val totalReferenceCharacters = cases.sumOf { normalize(it.referenceLatex).codePointCount(0, normalize(it.referenceLatex).length) }
        val totalDistance = cases.sumOf { sample ->
            val reference = normalize(sample.referenceLatex)
            val hypothesis = sample.hypothesisLatex?.let(::normalize).orEmpty()
            if (sample.hypothesisLatex == null) {
                reference.codePointCount(0, reference.length)
            } else {
                editDistance(reference, hypothesis)
            }
        }
        val exact = cases.count { sample ->
            sample.hypothesisLatex?.let(::normalize) == normalize(sample.referenceLatex)
        }
        val abstentions = cases.count { it.hypothesisLatex == null }
        return VaultMathRecognitionEvaluationReport(
            sampleCount = cases.size,
            exactMatches = exact,
            abstentions = abstentions,
            exactMatchRate = exact.toDouble() / cases.size,
            characterErrorRate = if (totalReferenceCharacters == 0) 0.0 else
                totalDistance.toDouble() / totalReferenceCharacters,
            byProfile = profileMetrics,
            byRecognizer = recognizerMetrics
        )
    }

    private fun metrics(
        profile: VaultVisualAnalysisProfile,
        samples: List<VaultMathRecognitionEvaluationCase>
    ): VaultMathRecognitionProfileMetrics {
        val referenceCharacters = samples.sumOf {
            val normalized = normalize(it.referenceLatex)
            normalized.codePointCount(0, normalized.length)
        }
        val distance = samples.sumOf { sample ->
            val reference = normalize(sample.referenceLatex)
            val hypothesis = sample.hypothesisLatex?.let(::normalize).orEmpty()
            if (sample.hypothesisLatex == null) reference.codePointCount(0, reference.length)
            else editDistance(reference, hypothesis)
        }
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
            characterErrorRate = if (referenceCharacters == 0) 0.0 else distance.toDouble() / referenceCharacters
        )
    }

    private fun normalize(value: String): String = value.filterNot(Char::isWhitespace)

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

/** Acceptance thresholds are profile-specific; printed results cannot qualify handwriting. */
data class VaultMathRecognitionAcceptanceThresholds(
    val minimumSamples: Int,
    val minimumExactMatchRate: Double,
    val maximumCharacterErrorRate: Double,
    val maximumAbstentionRate: Double
) {
    init {
        require(minimumSamples > 0)
        require(minimumExactMatchRate in 0.0..1.0)
        require(maximumCharacterErrorRate >= 0.0)
        require(maximumAbstentionRate in 0.0..1.0)
    }

    fun accepts(metrics: VaultMathRecognitionProfileMetrics): Boolean {
        val abstentionRate = metrics.abstentions.toDouble() / metrics.sampleCount
        return metrics.sampleCount >= minimumSamples &&
            metrics.exactMatchRate >= minimumExactMatchRate &&
            metrics.characterErrorRate <= maximumCharacterErrorRate &&
            abstentionRate <= maximumAbstentionRate
    }
}
