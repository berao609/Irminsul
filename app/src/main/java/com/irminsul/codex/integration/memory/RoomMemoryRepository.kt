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
import com.irminsul.codex.domain.memory.MemoryImportConflictException
import com.irminsul.codex.domain.memory.MemoryRevisionConflictException
import com.irminsul.codex.integration.security.MemoryRecordCipher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.GeneralSecurityException
import com.irminsul.codex.domain.retrieval.RetrievalTextMatcher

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

    override suspend fun search(query: String, limit: Int): List<MemoryRecord> = withContext(ioDispatcher) {
        require(limit in 1..MemoryRepository.MAX_PAGE_SIZE) {
            "Page size must be between 1 and ${MemoryRepository.MAX_PAGE_SIZE}."
        }
        val terms = RetrievalTextMatcher.terms(query.take(500), limit = 12)
        if (terms.isEmpty()) return@withContext emptyList()
        memoryDao.getRecentRecordsWithRevisions(MemoryRepository.MAX_PAGE_SIZE)
            .asSequence()
            .map { it.toDomain(memoryCipher) }
            .filter { record ->
                RetrievalTextMatcher.matchesAll(record.content, terms)
            }
            .take(limit)
            .toList()
    }

    override suspend fun exportAll(): List<MemoryRecord> = withContext(ioDispatcher) {
        memoryDao.getAllRecordsWithRevisions().map { it.toDomain(memoryCipher) }
    }

    override suspend fun exportAllPaged(pageSize: Int): List<MemoryRecord> = withContext(ioDispatcher) {
        require(pageSize in 1..MemoryRepository.MAX_PAGE_SIZE) {
            "Page size must be between 1 and ${MemoryRepository.MAX_PAGE_SIZE}."
        }
        memoryDao.getAllRecordsInPages(pageSize).map { it.toDomain(memoryCipher) }
    }

    override suspend fun importAll(records: List<MemoryRecord>) = withContext(ioDispatcher) {
        require(records.map { it.id }.distinct().size == records.size) {
            "Import contains duplicate memory IDs."
        }
        val conflicts = memoryDao.importRecords(
            records.map { it.toEntity(memoryCipher) },
            records.flatMap { record ->
                record.revisions.map { it.toEntity(record.id, memoryCipher) }
            }
        )
        if (conflicts.isNotEmpty()) throw MemoryImportConflictException(conflicts)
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

private fun MemoryRecordWithRevisions.toDomain(cipher: MemoryRecordCipher): MemoryRecord {
    val payload = cipher.decryptRecord(record.id, record.encryptedPayload)
    if (payload.updatedAtEpochMillis != record.updatedAtEpochMillis) {
        throw GeneralSecurityException("Memory record metadata does not match its encrypted payload.")
    }
    val revisionHistory = revisions
        .sortedBy { it.revision }
        .map { revision ->
            cipher.decryptRevision(record.id, revision.revision, revision.encryptedPayload)
        }
    return MemoryRecord(
        id = record.id,
        schemaVersion = payload.schemaVersion,
        category = payload.category,
        content = payload.content,
        createdAtEpochMillis = payload.createdAtEpochMillis,
        updatedAtEpochMillis = payload.updatedAtEpochMillis,
        provenance = payload.provenance,
        status = payload.status,
        supersedesRecordId = payload.supersedesRecordId,
        revisions = revisionHistory
    )
}
