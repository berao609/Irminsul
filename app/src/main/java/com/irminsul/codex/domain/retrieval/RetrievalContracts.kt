package com.irminsul.codex.domain.retrieval

import com.irminsul.codex.domain.model.StructuredData
import java.time.Instant

/**
 * Explicit source families prevent a retrieval request from silently widening
 * into every connected or locally available data store.
 */
enum class RetrievalSource {
    MEMORY,
    KNOWLEDGE_GRAPH,
    PROJECTS,
    CONVERSATIONS,
    DOCUMENTS,
    VAULT,
    EXTERNAL_INTEGRATIONS
}

enum class RetrievalMethod {
    LEXICAL,
    STRUCTURED,
    GRAPH,
    SEMANTIC,
    TEMPORAL
}

enum class RetrievalEvidenceState {
    USER_CONFIRMED,
    ACCEPTED,
    IMPORTED,
    INFERRED,
    DISPUTED,
    SUPERSEDED,
    HISTORICAL,
    UNKNOWN
}

data class RetrievalTimeRange(
    val fromInclusive: Instant? = null,
    val untilExclusive: Instant? = null
) {
    init {
        require(fromInclusive == null || untilExclusive == null ||
            fromInclusive.isBefore(untilExclusive)) {
            "Retrieval time range must be non-empty."
        }
    }

    fun contains(value: Instant?): Boolean {
        if (value == null) return fromInclusive == null && untilExclusive == null
        return (fromInclusive == null || !value.isBefore(fromInclusive)) &&
            (untilExclusive == null || value.isBefore(untilExclusive))
    }

    /** True when a half-open evidence interval overlaps this requested interval. */
    fun overlaps(startInclusive: Instant?, endExclusive: Instant?): Boolean {
        if (fromInclusive == null && untilExclusive == null) return true
        if (startInclusive == null) return false
        return (untilExclusive == null || startInclusive.isBefore(untilExclusive)) &&
            (endExclusive == null || fromInclusive == null || endExclusive.isAfter(fromInclusive))
    }
}

/**
 * A request is deliberately explicit about eligible sources and bounded output.
 * An empty source set means no retrieval, never "search everything".
 */
data class RetrievalQuery(
    val text: String,
    val allowedSources: Set<RetrievalSource>,
    /** Global response limit across all selected sources. */
    val limit: Int = DEFAULT_LIMIT,
    val timeRange: RetrievalTimeRange = RetrievalTimeRange(),
    val includeUnverified: Boolean = false,
    /** Maximum candidates requested from each selected source before cross-source ranking. */
    val perSourceLimit: Int = limit,
    /** Exact record allowlists for explicitly selected Library items. */
    val selectedRecordIdsBySource: Map<RetrievalSource, Set<String>> = emptyMap()
) {
    init {
        require(text.isNotBlank()) { "Retrieval query must not be blank." }
        require(text.length <= MAX_QUERY_LENGTH) {
            "Retrieval query must not exceed $MAX_QUERY_LENGTH characters."
        }
        require(limit in 1..MAX_LIMIT) {
            "Retrieval limit must be between 1 and $MAX_LIMIT."
        }
        require(perSourceLimit in 1..limit) {
            "Per-source retrieval limit must be between 1 and the global limit."
        }
        require(selectedRecordIdsBySource.keys.all { it in allowedSources }) {
            "Exact record selections must belong to an explicitly allowed source."
        }
        require(selectedRecordIdsBySource.values.all { ids ->
            ids.isNotEmpty() && ids.size <= MAX_SELECTED_RECORDS_PER_SOURCE &&
                ids.all { it.isNotBlank() && it.length <= MAX_RECORD_ID_LENGTH }
        }) { "Exact record selections must contain bounded, non-blank record IDs." }
    }

    companion object {
        const val DEFAULT_LIMIT = 10
        const val MAX_LIMIT = 50
        const val MAX_QUERY_LENGTH = 500
        const val MAX_SELECTED_RECORDS_PER_SOURCE = 100
        const val MAX_RECORD_ID_LENGTH = 256
    }
}

/**
 * Evidence is returned as structured data with source identity and temporal
 * metadata. The coordinator never treats a score as a truth or confidence value.
 */
data class RetrievalEvidence(
    val id: String,
    val source: RetrievalSource,
    val sourceRecordId: String,
    val title: String,
    val excerpt: String,
    val method: RetrievalMethod,
    /** Source-local relevance score. Do not compare raw scores across providers. */
    val score: Float,
    val state: RetrievalEvidenceState,
    val capturedAt: Instant? = null,
    val effectiveAt: Instant? = null,
    val validUntil: Instant? = null,
    val hasValidityInterval: Boolean = false,
    val updatedAt: Instant? = null,
    val provenance: String,
    val payload: StructuredData.ObjectValue? = null,
    /** Marks an exact target resolved through a graph reference, even when its native source is the graph. */
    val graphLinked: Boolean = false
) {
    init {
        require(id.isNotBlank()) { "Retrieval evidence ID must not be blank." }
        require(sourceRecordId.isNotBlank()) { "Source record ID must not be blank." }
        require(title.isNotBlank()) { "Retrieval evidence title must not be blank." }
        require(excerpt.isNotBlank()) { "Retrieval evidence excerpt must not be blank." }
        require(!hasValidityInterval || effectiveAt != null) {
            "Interval evidence must include a validity start."
        }
        require(validUntil == null || effectiveAt == null || !validUntil.isBefore(effectiveAt)) {
            "Evidence validity end must not precede its effective start."
        }
        require(score.isFinite() && score in 0f..1f) {
            "Retrieval score must be finite and between 0 and 1."
        }
        require(provenance.isNotBlank()) { "Retrieval provenance must not be blank." }
    }
}

enum class RetrievalSourceState {
    SEARCHED,
    NOT_AUTHORIZED,
    UNAVAILABLE,
    FAILED
}

data class RetrievalSourceOutcome(
    val source: RetrievalSource,
    val state: RetrievalSourceState,
    val resultCount: Int = 0,
    val message: String? = null
) {
    init {
        require(resultCount >= 0) { "Retrieval result count must not be negative." }
        require(state == RetrievalSourceState.FAILED || message == null) {
            "Only failed retrieval sources may include an error message."
        }
        require(state != RetrievalSourceState.FAILED || !message.isNullOrBlank()) {
            "Failed retrieval sources must explain the failure."
        }
    }
}

data class RetrievalResponse(
    val query: String,
    val generatedAt: Instant,
    val evidence: List<RetrievalEvidence>,
    val sourceOutcomes: List<RetrievalSourceOutcome>
) {
    init {
        require(query.isNotBlank()) { "Response query must not be blank." }
        require(evidence.map { it.id }.distinct().size == evidence.size) {
            "Retrieval evidence IDs must be unique."
        }
        require(sourceOutcomes.map { it.source }.distinct().size == sourceOutcomes.size) {
            "Each retrieval source must have exactly one outcome."
        }
    }
}

/**
 * Implementations must enforce bounded repository reads and return results in
 * descending source-local relevance order. The shared service fuses those ranks.
 * The KNOWLEDGE_GRAPH provider also receives the complete already-authorized
 * source set. Its reference resolver may fetch exact target records only from
 * those enabled sources and must validate source identity and optional revision.
 * Every other provider remains restricted to its own source family.
 */
interface RetrievalProvider {
    val source: RetrievalSource

    suspend fun retrieve(query: RetrievalQuery): List<RetrievalEvidence>
}

/**
 * Shared entry point for retrieval. Authorization is checked before a provider
 * is invoked; providers never receive a request for an unapproved source.
 */
interface RetrievalService {
    suspend fun retrieve(query: RetrievalQuery): RetrievalResponse
}
