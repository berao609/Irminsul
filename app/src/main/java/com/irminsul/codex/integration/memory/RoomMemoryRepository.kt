package com.irminsul.codex.integration.memory

import com.irminsul.codex.data.memory.MemoryDao
import com.irminsul.codex.data.memory.MemoryRecordEntity
import com.irminsul.codex.data.memory.MemoryRecordWithRevisions
import com.irminsul.codex.data.memory.MemoryRevisionEntity
import com.irminsul.codex.domain.memory.MemoryProvenance
import com.irminsul.codex.domain.memory.MemoryRecord
import com.irminsul.codex.domain.memory.MemoryRepository
import com.irminsul.codex.domain.memory.MemoryRevision
import com.irminsul.codex.domain.memory.MemoryRecordNotFoundException
import com.irminsul.codex.domain.memory.MemoryRevisionConflictException
import com.irminsul.codex.integration.security.MemoryRecordCipher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class RoomMemoryRepository(
    private val memoryDao: MemoryDao,
    private val memoryCipher: MemoryRecordCipher,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : MemoryRepository {

    override suspend fun create(record: MemoryRecord) = withContext(ioDispatcher) {
        memoryDao.insert(
            record.toEntity(memoryCipher),
            record.revisions.map { it.toEntity(record.id, memoryCipher) }
        )
    }

    override suspend fun get(id: String): MemoryRecord? = withContext(ioDispatcher) {
        memoryDao.getRecordWithRevisions(id)?.toDomain(memoryCipher)
    }

    override suspend fun recent(limit: Int): List<MemoryRecord> = withContext(ioDispatcher) {
        require(limit in 1..MemoryRepository.MAX_PAGE_SIZE) {
            "Page size must be between 1 and ${MemoryRepository.MAX_PAGE_SIZE}."
        }
        memoryDao.getRecentRecordsWithRevisions(limit).map { it.toDomain(memoryCipher) }
    }

    override suspend fun appendRevision(
        id: String,
        expectedRevision: Int,
        content: String,
        recordedAtEpochMillis: Long,
        provenance: MemoryProvenance
    ): MemoryRecord = withContext(ioDispatcher) {
        require(expectedRevision > 0) { "Expected revision must be positive." }
        val current = memoryDao.getRecordWithRevisions(id)?.toDomain(memoryCipher)
            ?: throw MemoryRecordNotFoundException(id)
        val latestRevision = current.revisions.last().revision
        if (latestRevision != expectedRevision) {
            throw MemoryRevisionConflictException(expectedRevision, latestRevision)
        }

        val updated = current.appendRevision(content, recordedAtEpochMillis, provenance)
        val appended = memoryDao.appendRevision(
            record = updated.toEntity(memoryCipher),
            revision = updated.revisions.last().toEntity(id, memoryCipher),
            expectedRevision = expectedRevision
        )
        if (!appended) {
            throw MemoryRevisionConflictException(
                expectedRevision,
                memoryDao.latestRevisionNumber(id)
            )
        }
        updated
    }
}

private fun MemoryRecord.toEntity(cipher: MemoryRecordCipher) = MemoryRecordEntity(
    id = id,
    updatedAtEpochMillis = updatedAtEpochMillis,
    encryptedPayload = cipher.encryptRecord(this)
)

private fun MemoryRevision.toEntity(
    recordId: String,
    cipher: MemoryRecordCipher
) = MemoryRevisionEntity(
    recordId = recordId,
    revision = revision,
    encryptedPayload = cipher.encryptRevision(recordId, this)
)

private fun MemoryRecordWithRevisions.toDomain(cipher: MemoryRecordCipher) =
    cipher.decrypt(this)
