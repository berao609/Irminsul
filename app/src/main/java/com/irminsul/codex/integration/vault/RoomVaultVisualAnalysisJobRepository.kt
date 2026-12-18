package com.irminsul.codex.integration.vault

import com.irminsul.codex.data.vault.VaultVisualAnalysisJobDao
import com.irminsul.codex.data.vault.VaultVisualAnalysisJobEntity
import com.irminsul.codex.domain.vault.VaultVisualAnalysisJobRecord
import com.irminsul.codex.domain.vault.VaultVisualAnalysisJobRepository
import com.irminsul.codex.domain.vault.VaultVisualAnalysisJobStatus
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class RoomVaultVisualAnalysisJobRepository(
    private val dao: VaultVisualAnalysisJobDao,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : VaultVisualAnalysisJobRepository {
    override fun observeJobs(): Flow<List<VaultVisualAnalysisJobRecord>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun upsert(job: VaultVisualAnalysisJobRecord) = withContext(ioDispatcher) {
        dao.upsert(job.toEntity())
    }

    override suspend fun get(jobId: String): VaultVisualAnalysisJobRecord? = withContext(ioDispatcher) {
        require(jobId.isNotBlank())
        dao.get(jobId)?.toDomain()
    }

    override suspend fun delete(jobId: String) = withContext(ioDispatcher) {
        require(jobId.isNotBlank())
        dao.delete(jobId)
    }

    private fun VaultVisualAnalysisJobRecord.toEntity() = VaultVisualAnalysisJobEntity(
        jobId, sourceDocumentId, sourceDisplayName, sourceRelativePath, sourceMimeType,
        sourceRevision, sourceSizeBytes, providerId, modelId, task, consentId,
        destinationEndpoint, consentIssuedAtEpochMillis, selectedPages.joinToString(","),
        status.name, createdAtEpochMillis, updatedAtEpochMillis, errorCode
    )

    private fun VaultVisualAnalysisJobEntity.toDomain() = VaultVisualAnalysisJobRecord(
        jobId = jobId,
        sourceDocumentId = sourceDocumentId,
        sourceDisplayName = sourceDisplayName,
        sourceRelativePath = sourceRelativePath,
        sourceMimeType = sourceMimeType,
        sourceRevision = sourceRevision,
        sourceSizeBytes = sourceSizeBytes,
        providerId = providerId,
        modelId = modelId,
        task = task,
        consentId = consentId,
        destinationEndpoint = destinationEndpoint,
        consentIssuedAtEpochMillis = consentIssuedAtEpochMillis,
        selectedPages = selectedPagesCsv.split(',').map(String::toInt),
        status = VaultVisualAnalysisJobStatus.valueOf(status),
        createdAtEpochMillis = createdAtEpochMillis,
        updatedAtEpochMillis = updatedAtEpochMillis,
        errorCode = errorCode
    )
}
