package com.irminsul.codex.domain.memory

/**
 * User-owned memory with explicit provenance and append-only revision metadata.
 *
 * Timestamps are Unix epoch milliseconds. Content is deliberately opaque here;
 * extraction, validation, persistence, and indexing belong to separate layers.
 */
enum class MemoryCategory {
    PROFILE,
    KNOWLEDGE,
    PROJECT,
    DECISION,
    EXPERIENCE
}

enum class MemoryStatus {
    CANDIDATE,
    ACCEPTED,
    DISPUTED,
    SUPERSEDED,
    ARCHIVED
}

enum class MemorySourceType {
    USER_PROVIDED,
    IMPORTED,
    EXTERNAL_REFERENCE,
    DETERMINISTIC_RESULT,
    AI_INFERENCE
}

data class MemoryProvenance(
    val sourceType: MemorySourceType,
    val sourceId: String? = null,
    val capturedAtEpochMillis: Long,
    val effectiveAtEpochMillis: Long? = null,
    val confidence: Float? = null
) {
    init {
        require(capturedAtEpochMillis >= 0) { "Capture time must be a non-negative epoch timestamp." }
        require(effectiveAtEpochMillis == null || effectiveAtEpochMillis >= 0) {
            "Effective time must be a non-negative epoch timestamp."
        }
        require(confidence == null || confidence in 0f..1f) {
            "Confidence must be between 0 and 1."
        }
        require(sourceId == null || sourceId.isNotBlank()) { "Source ID must not be blank." }
    }
}

data class MemoryRevision(
    val revision: Int,
    val content: String,
    val recordedAtEpochMillis: Long,
    val provenance: MemoryProvenance
) {
    init {
        require(revision > 0) { "Revision numbers start at 1." }
        require(content.isNotBlank()) { "Memory content must not be blank." }
        require(recordedAtEpochMillis >= 0) { "Revision time must be a non-negative epoch timestamp." }
    }
}

data class MemoryRecord(
    val id: String,
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val category: MemoryCategory,
    val content: String,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val provenance: MemoryProvenance,
    val status: MemoryStatus = MemoryStatus.CANDIDATE,
    val supersedesRecordId: String? = null,
    val revisions: List<MemoryRevision> = listOf(
        MemoryRevision(
            revision = 1,
            content = content,
            recordedAtEpochMillis = createdAtEpochMillis,
            provenance = provenance
        )
    )
) {
    init {
        require(id.isNotBlank()) { "Memory ID must not be blank." }
        require(schemaVersion > 0) { "Schema version must be positive." }
        require(content.isNotBlank()) { "Memory content must not be blank." }
        require(createdAtEpochMillis >= 0) { "Creation time must be a non-negative epoch timestamp." }
        require(updatedAtEpochMillis >= createdAtEpochMillis) {
            "Update time must not precede creation time."
        }
        require(supersedesRecordId == null || supersedesRecordId.isNotBlank()) {
            "Superseded record ID must not be blank."
        }
        require(supersedesRecordId != id) { "A memory record cannot supersede itself." }
        require(revisions.isNotEmpty()) { "A memory record must have an initial revision." }
        require(revisions.map { it.revision } == revisions.indices.map { it + 1 }) {
            "Revision history must be contiguous and start at 1."
        }
        require(revisions.zipWithNext().all { (first, second) ->
            second.recordedAtEpochMillis >= first.recordedAtEpochMillis
        }) { "Revision timestamps must be chronological." }
        require(revisions.last().content == content) {
            "The latest revision must match the current content."
        }
        require(revisions.last().provenance == provenance) {
            "The latest revision provenance must match the current provenance."
        }
        require(revisions.last().recordedAtEpochMillis <= updatedAtEpochMillis) {
            "The latest revision time must not follow the record update time."
        }
    }

    fun appendRevision(
        newContent: String,
        recordedAtEpochMillis: Long,
        newProvenance: MemoryProvenance
    ): MemoryRecord {
        require(recordedAtEpochMillis >= updatedAtEpochMillis) {
            "A new revision cannot be recorded before the current update time."
        }
        val nextRevision = MemoryRevision(
            revision = revisions.last().revision + 1,
            content = newContent,
            recordedAtEpochMillis = recordedAtEpochMillis,
            provenance = newProvenance
        )
        return copy(
            content = newContent,
            updatedAtEpochMillis = recordedAtEpochMillis,
            provenance = newProvenance,
            revisions = revisions + nextRevision
        )
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}
