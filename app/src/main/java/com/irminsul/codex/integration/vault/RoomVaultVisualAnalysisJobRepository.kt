package com.irminsul.codex.integration.vault

import com.irminsul.codex.data.vault.VaultVisualAnalysisJobDao
import com.irminsul.codex.data.vault.VaultVisualAnalysisJobEntity
import com.irminsul.codex.domain.vault.VaultVisualAnalysisJobRecord
import com.irminsul.codex.domain.vault.VaultVisualAnalysisJobRepository
import com.irminsul.codex.integration.security.AgentCipher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

class RoomVaultVisualAnalysisJobRepository(
    private val dao: VaultVisualAnalysisJobDao,
    private val cipher: AgentCipher,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : VaultVisualAnalysisJobRepository {
    override fun observeJobs(): Flow<List<VaultVisualAnalysisJobRecord>> =
        dao.observeAll().map { rows -> rows.map(cipher::decryptVisualAnalysisJob) }.flowOn(ioDispatcher)

    override suspend fun upsert(job: VaultVisualAnalysisJobRecord) = withContext(ioDispatcher) {
        dao.upsert(
            VaultVisualAnalysisJobEntity(
                jobId = job.jobId,
                status = job.status.name,
                createdAtEpochMillis = job.createdAtEpochMillis,
                updatedAtEpochMillis = job.updatedAtEpochMillis,
                encryptedPayload = cipher.encryptVisualAnalysisJob(job)
            )
        )
    }

    override suspend fun get(jobId: String): VaultVisualAnalysisJobRecord? = withContext(ioDispatcher) {
        require(jobId.isNotBlank())
        dao.get(jobId)?.let(cipher::decryptVisualAnalysisJob)
    }

    override suspend fun delete(jobId: String) = withContext(ioDispatcher) {
        require(jobId.isNotBlank())
        dao.delete(jobId)
    }
}
