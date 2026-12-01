package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.model.StructuredData
import java.time.Instant

/**
 * Stable, provider-independent sections that may be supplied to an assistant request.
 * Feature-specific details stay inside the structured payload owned by the feature.
 */
enum class AssistantContextSection {
    ACTIVE_WORKING_STATE,
    ACCOUNT_PROFILE,
    OWNED_ROSTER,
    CHARACTER_BUILD,
    DAILY_NOTE,
    MATERIAL_INVENTORY,
    DETERMINISTIC_RESULTS,
    EXTERNAL_DATA
}

enum class AssistantContextDataState {
    AVAILABLE,
    STALE,
    PARTIAL,
    MISSING,
    UNAVAILABLE,
    FAILED
}

enum class AssistantContextSourceKind {
    APP_STATE,
    ACCOUNT_SNAPSHOT,
    DOMAIN_RESULT,
    EXTERNAL_INTEGRATION,
    NONE
}

/** Provenance and freshness metadata for one curated context contribution. */
data class AssistantContextSource(
    val sourceId: String,
    val kind: AssistantContextSourceKind,
    val capturedAt: Instant? = null,
    val retrievedAt: Instant? = null,
    val lastSuccessfulRetrievedAt: Instant? = null,
    val provenance: String? = null
) {
    init {
        require(sourceId.isNotBlank()) { "Context source ID must not be blank." }
        if (kind != AssistantContextSourceKind.NONE) {
            require(!provenance.isNullOrBlank()) { "Context provenance is required for real sources." }
        }
    }
}

/**
 * A deliberately curated context section. Payloads must contain only facts needed by
 * the requested feature; raw account exports and credentials are never valid payloads.
 */
data class AssistantContextContribution(
    val section: AssistantContextSection,
    val ownerId: String,
    val source: AssistantContextSource,
    val state: AssistantContextDataState,
    val payload: StructuredData.ObjectValue? = null,
    val assumptions: List<String> = emptyList(),
    val message: String? = null
) {
    init {
        require(ownerId.isNotBlank()) { "Context contribution owner ID must not be blank." }
        when (state) {
            AssistantContextDataState.AVAILABLE,
            AssistantContextDataState.STALE,
            AssistantContextDataState.PARTIAL ->
                require(payload != null) { "$state context must retain its available structured payload." }
            AssistantContextDataState.MISSING,
            AssistantContextDataState.UNAVAILABLE,
            AssistantContextDataState.FAILED ->
                require(payload == null) { "$state context must not contain a payload." }
        }
        if (state == AssistantContextDataState.FAILED) {
            require(!message.isNullOrBlank()) { "Failed context must explain the failure." }
        }
    }
}

/** Request metadata only; user prompt text and provider configuration are not context. */
data class AssistantContextRequest(
    val activeFeatureId: String,
    val activeDestination: String,
    val requestedSections: Set<AssistantContextSection> = emptySet()
) {
    init {
        require(activeFeatureId.isNotBlank()) { "Active feature ID must not be blank." }
        require(activeDestination.isNotBlank()) { "Active destination must not be blank." }
        require(AssistantContextSection.ACTIVE_WORKING_STATE !in requestedSections) {
            "Active working state is supplied by the active feature provider."
        }
    }
}

/** A provider captures immutable state at invocation time; it must not scrape rendered UI. */
fun interface AssistantContextProvider {
    fun provide(request: AssistantContextRequest): List<AssistantContextContribution>
}

data class AssistantContextSectionPayload(
    val section: AssistantContextSection,
    val ownerId: String,
    val source: AssistantContextSource,
    val state: AssistantContextDataState,
    val payload: StructuredData.ObjectValue? = null,
    val assumptions: List<String> = emptyList(),
    val message: String? = null
)

data class AssistantContextEnvelope(
    val schemaVersion: Int,
    val generatedAt: Instant,
    val activeFeatureId: String,
    val activeDestination: String,
    val sections: List<AssistantContextSectionPayload>
)
