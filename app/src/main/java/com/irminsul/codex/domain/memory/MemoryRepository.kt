package com.irminsul.codex.domain.memory

interface MemoryRepository {
    suspend fun create(record: MemoryRecord)

    suspend fun get(id: String): MemoryRecord?

    suspend fun recent(limit: Int = DEFAULT_PAGE_SIZE): List<MemoryRecord>

    suspend fun search(query: String, limit: Int = DEFAULT_PAGE_SIZE): List<MemoryRecord>

    suspend fun appendRevision(
        id: String,
        expectedRevision: Int,
        content: String,
        recordedAtEpochMillis: Long,
        provenance: MemoryProvenance
    ): MemoryRecord

    companion object {
        const val DEFAULT_PAGE_SIZE = 50
        const val MAX_PAGE_SIZE = 100
    }
}

class MemoryRecordNotFoundException(id: String) :
    IllegalArgumentException("Memory record '$id' does not exist.")

class MemoryRevisionConflictException(
    val expectedRevision: Int,
    val actualRevision: Int?
) : IllegalStateException(
    "Memory revision conflict: expected $expectedRevision, found ${actualRevision ?: "no record"}."
)
