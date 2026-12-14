package com.irminsul.codex.domain.memory

interface MemoryRepository {
    suspend fun create(record: MemoryRecord)

    suspend fun get(id: String): MemoryRecord?

    suspend fun recent(limit: Int = DEFAULT_PAGE_SIZE): List<MemoryRecord>

    suspend fun search(query: String, limit: Int = DEFAULT_PAGE_SIZE): List<MemoryRecord>

    /** Returns the complete local dataset for an explicit user-requested export. */
    suspend fun exportAll(): List<MemoryRecord>

    /** Reads the complete dataset through bounded database pages under one consistent read transaction. */
    suspend fun exportAllPaged(pageSize: Int = MAX_PAGE_SIZE): List<MemoryRecord> {
        require(pageSize in 1..MAX_PAGE_SIZE)
n        return exportAll()
    }

    /** Atomically adds records without replacing any existing user-owned record. */
    suspend fun importAll(records: List<MemoryRecord>)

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

class MemoryImportConflictException(val conflictingIds: List<String>) :
    IllegalStateException("Import would overwrite existing memory IDs: ${conflictingIds.joinToString()}")

class MemoryRecordNotFoundException(id: String) :
    IllegalArgumentException("Memory record '$id' does not exist.")

class MemoryRevisionConflictException(
    val expectedRevision: Int,
    val actualRevision: Int?
) : IllegalStateException(
    "Memory revision conflict: expected $expectedRevision, found ${actualRevision ?: "no record"}."
)
