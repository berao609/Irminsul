package com.irminsul.codex.domain.knowledge

/**
 * The origin and trust level of a knowledge assertion.
 *
 * AI_INFERENCE is deliberately distinct from USER_CONFIRMED: an inferred link
 * must never be presented as a user-verified fact without an explicit review.
 */
enum class KnowledgeSourceType {
    USER_CONFIRMED,
    IMPORTED,
    EXTERNAL_REFERENCE,
    DETERMINISTIC_RESULT,
    AI_INFERENCE
}

data class KnowledgeProvenance(
    val sourceType: KnowledgeSourceType,
    val sourceId: String? = null,
    val capturedAtEpochMillis: Long,
    val confidence: Float? = null
) {
    init {
        require(sourceId == null || sourceId.isNotBlank()) {
            "Knowledge source ID must not be blank."
        }
        require(capturedAtEpochMillis >= 0) {
            "Knowledge capture time must be a non-negative epoch timestamp."
        }
        require(confidence == null || confidence in 0f..1f) {
            "Knowledge confidence must be between 0 and 1."
        }
    }
}

/**
 * Canonical source family for a reference attached to a knowledge entity.
 * IDs point to records in the existing source of truth; they do not copy content.
 */
enum class KnowledgeSourceFamily {
    MEMORY,
    KNOWLEDGE_GRAPH,
    PROJECTS,
    CONVERSATIONS,
    DOCUMENTS,
    VAULT
}

data class KnowledgeSourceReference(
    val source: KnowledgeSourceFamily,
    val recordId: String,
    val revision: String? = null,
    /** Stable fingerprint of a source container, required to resolve vault IDs safely. */
    val sourceScopeId: String? = null
) {
    init {
        require(recordId.isNotBlank() && recordId.length <= MAX_RECORD_ID_LENGTH) {
            "Linked source record ID must contain 1 to $MAX_RECORD_ID_LENGTH characters."
        }
        require(revision == null || (revision.isNotBlank() && revision.length <= MAX_REVISION_LENGTH)) {
            "Linked source revision must be null or non-blank."
        }
        require(sourceScopeId == null || (
            sourceScopeId.length == SOURCE_SCOPE_FINGERPRINT_LENGTH &&
                sourceScopeId.all { it in '0'..'9' || it in 'a'..'f' }
        )) {
            "Linked source scope ID must be a lowercase SHA-256 fingerprint."
        }
    }

    companion object {
        const val MAX_RECORD_ID_LENGTH = 512
        const val MAX_REVISION_LENGTH = 256
        const val SOURCE_SCOPE_FINGERPRINT_LENGTH = 64
    }
}

enum class KnowledgeEntityType {
    PERSON,
    CONCEPT,
    ORGANIZATION,
    PROJECT,
    FILE,
    EVENT,
    DECISION,
    OTHER
}

/**
 * A canonical node in the personal knowledge layer.
 *
 * Entity identity is represented by a stable ID, not by its display name.
 * Renames therefore do not require relationship rewrites.
 */
data class KnowledgeEntity(
    val id: String,
    val type: KnowledgeEntityType,
    val name: String,
    val description: String? = null,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val provenance: KnowledgeProvenance,
    /** Stable references only; source content remains in its canonical repository. */
    val sourceReferences: List<KnowledgeSourceReference> = emptyList()
) {
    init {
        require(id.isNotBlank()) { "Knowledge entity ID must not be blank." }
        require(name.isNotBlank()) { "Knowledge entity name must not be blank." }
        require(description == null || description.isNotBlank()) {
            "Knowledge entity description must be null or non-blank."
        }
        require(createdAtEpochMillis >= 0) {
            "Knowledge entity creation time must be a non-negative epoch timestamp."
        }
        require(updatedAtEpochMillis >= createdAtEpochMillis) {
            "Knowledge entity update time must not precede creation time."
        }
        require(sourceReferences.size <= MAX_SOURCE_REFERENCES_PER_ENTITY) {
            "Knowledge entity source references must not exceed $MAX_SOURCE_REFERENCES_PER_ENTITY."
        }
        require(sourceReferences.distinctBy { it.source to it.recordId }.size == sourceReferences.size) {
            "Knowledge entity source references must be unique."
        }
    }
}

private const val MAX_SOURCE_REFERENCES_PER_ENTITY = 100

enum class KnowledgeRelationshipType {
    RELATED_TO,
    IS_A,
    PART_OF,
    CREATED_BY,
    WORKS_ON,
    OWNS,
    LOCATED_IN,
    PARTICIPATED_IN,
    DEPENDS_ON,
    DECIDED_BY,
    REFERENCES
}

enum class KnowledgeRelationshipStatus {
    ACTIVE,
    DISPUTED,
    SUPERSEDED,
    ARCHIVED
}

/**
 * A typed, directed assertion between two knowledge entities.
 *
 * validFrom/validUntil describe when the relationship is true in the world;
 * recordedAt describes when Irminsul learned or recorded the assertion.
 * These times are intentionally separate to preserve historical context.
 */
data class KnowledgeRelationship(
    val id: String,
    val fromEntityId: String,
    val toEntityId: String,
    val type: KnowledgeRelationshipType,
    val status: KnowledgeRelationshipStatus,
    val provenance: KnowledgeProvenance,
    val recordedAtEpochMillis: Long,
    val validFromEpochMillis: Long,
    val validUntilEpochMillis: Long? = null,
    val supersedesRelationshipId: String? = null
) {
    init {
        require(id.isNotBlank()) { "Knowledge relationship ID must not be blank." }
        require(fromEntityId.isNotBlank()) { "Source entity ID must not be blank." }
        require(toEntityId.isNotBlank()) { "Target entity ID must not be blank." }
        require(fromEntityId != toEntityId) {
            "A knowledge relationship cannot connect an entity to itself."
        }
        require(recordedAtEpochMillis >= 0) {
            "Relationship record time must be a non-negative epoch timestamp."
        }
        require(validFromEpochMillis >= 0) {
            "Relationship start time must be a non-negative epoch timestamp."
        }
        require(validUntilEpochMillis == null || validUntilEpochMillis >= validFromEpochMillis) {
            "Relationship end time must not precede its start time."
        }
        require(supersedesRelationshipId == null || supersedesRelationshipId.isNotBlank()) {
            "Superseded relationship ID must not be blank."
        }
        require(supersedesRelationshipId != id) {
            "A knowledge relationship cannot supersede itself."
        }
    }
}
