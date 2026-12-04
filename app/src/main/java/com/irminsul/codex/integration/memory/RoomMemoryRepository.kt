package com.irminsul.codex.integration.memory

import com.irminsul.codex.data.memory.MemoryDao
import com.irminsul.codex.data.memory.MemoryRecordEntity
import com.irminsul.codex.data.memory.MemoryRecordWithRevisions
import com.irminsul.codex.data.memory.MemoryRevisionEntity
import com.irminsul.codex.domain.memory.MemoryCategory
import com.irminsul.codex.domain.memory.MemoryProvenance
import com.irminsul.codex.domain.memory.MemoryRecord
import com.irminsul.codex.domain.memory.MemoryRepository
import com.irminsul.codex.domain.memory.MemoryRevision
import com.irminsul.codex.domain.memory.MemorySourceType
import com.irminsul.codex.domain.memory.MemoryStatus
import com.irminsul.codex.domain.memory.MemoryRecordNotFoundException
import com.irminsul.codex.domain.memory.MemoryRevisionConflictException

class RoomMemoryRepository(
    private val memoryDao: MemoryDao
) : MemoryRepository {

    override suspend fun create(record: MemoryRecord) {
        memoryDao.insert(record.toEntity(), record.revisions.map { it.toEntity(record.id) })
    }

    override suspend fun get(id: String): MemoryRecord? =
        memoryDao.getRecordWithRevisions(id)?.toDomain()

    override suspend fun recent(limit: Int): List<MemoryRecord> {
        require(limit in 1..MemoryRepository.MAX_PAGE_SIZE) {
            "Page size must be between 1 and ${MemoryRepository.MAX_PAGE_SIZE}."
        }
        return memoryDao.getRecentRecordsWithRevisions(limit).map { it.toDomain() }
    }

    override suspend fun appendRevision(
        id: String,
        expectedRevision: Int,
        content: String,
        recordedAtEpochMillis: Long,
        provenance: MemoryProvenance
    ): MemoryRecord {
        require(expectedRevision > 0) { "Expected revision must be positive." }
        val current = get(id) ?: throw MemoryRecordNotFoundException(id)
        val latestRevision = current.revisions.last().revision
        if (latestRevision != expectedRevision) {
            throw MemoryRevisionConflictException(expectedRevision, latestRevision)
        }

        val updated = current.appendRevision(content, recordedAtEpochMillis, provenance)
        val appended = memoryDao.appendRevision(
            record = updated.toEntity(),
            revision = updated.revisions.last().toEntity(id),
            expectedRevision = expectedRevision
        )
        if (!appended) {
            throw MemoryRevisionConflictException(
                expectedRevision,
                memoryDao.latestRevisionNumber(id)
            )
        }
        return updated
    }
}

private fun MemoryRecord.toEntity() = MemoryRecordEntity(
    id = id,
    schemaVersion = schemaVersion,
    category = category.name,
    content = content,
    createdAtEpochMillis = createdAtEpochMillis,
    updatedAtEpochMillis = updatedAtEpochMillis,
    sourceType = provenance.sourceType.name,
    sourceId = provenance.sourceId,
    capturedAtEpochMillis = provenance.capturedAtEpochMillis,
    effectiveAtEpochMillis = provenance.effectiveAtEpochMillis,
    confidence = provenance.confidence,
    status = status.name,
    supersedesRecordId = supersedesRecordId
)

private fun MemoryRevision.toEntity(recordId: String) = MemoryRevisionEntity(
    recordId = recordId,
    revision = revision,
    content = content,
    recordedAtEpochMillis = recordedAtEpochMillis,
    sourceType = provenance.sourceType.name,
    sourceId = provenance.sourceId,
    capturedAtEpochMillis = provenance.capturedAtEpochMillis,
    effectiveAtEpochMillis = provenance.effectiveAtEpochMillis,
    confidence = provenance.confidence
)

private fun MemoryRecordWithRevisions.toDomain() = MemoryRecord(
    id = record.id,
    schemaVersion = record.schemaVersion,
    category = enumValueOf<MemoryCategory>(record.category),
    content = record.content,
    createdAtEpochMillis = record.createdAtEpochMillis,
    updatedAtEpochMillis = record.updatedAtEpochMillis,
    provenance = record.toProvenance(),
    status = enumValueOf<MemoryStatus>(record.status),
    supersedesRecordId = record.supersedesRecordId,
    revisions = revisions
        .sortedBy { it.revision }
        .map { revision ->
            MemoryRevision(
                revision = revision.revision,
                content = revision.content,
                recordedAtEpochMillis = revision.recordedAtEpochMillis,
                provenance = revision.toProvenance()
            )
        }
)

private fun MemoryRecordEntity.toProvenance() = MemoryProvenance(
    sourceType = enumValueOf<MemorySourceType>(sourceType),
    sourceId = sourceId,
    capturedAtEpochMillis = capturedAtEpochMillis,
    effectiveAtEpochMillis = effectiveAtEpochMillis,
    confidence = confidence
)

private fun MemoryRevisionEntity.toProvenance() = MemoryProvenance(
    sourceType = enumValueOf<MemorySourceType>(sourceType),
    sourceId = sourceId,
    capturedAtEpochMillis = capturedAtEpochMillis,
    effectiveAtEpochMillis = effectiveAtEpochMillis,
    confidence = confidence
)
