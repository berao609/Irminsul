package com.irminsul.codex.domain.vault

import kotlinx.coroutines.flow.Flow

/** Backend job state. OUTCOME_UNKNOWN is terminal and must never trigger an automatic retry. */
enum class VaultVisualAnalysisJobStatus {
    PENDING, RUNNING, CANCEL_REQUESTED, SUCCEEDED, FAILED, CANCELLED, OUTCOME_UNKNOWN
}

/**
 * Durable metadata for one already-authorized remote operation.
 * This record never contains image bytes, provider credentials, or device bearer tokens.
 */
data class VaultVisualAnalysisJobRecord(
    val jobId: String,
    val sourceDocumentId: String,
    val sourceDisplayName: String,
    val sourceRelativePath: String,
    val sourceMimeType: String,
    val sourceRevision: String,
    val sourceSizeBytes: Long?,
    val providerId: String,
    val modelId: String,
    val task: String,
    val consentId: String,
    val destinationEndpoint: String,
    val consentIssuedAtEpochMillis: Long,
    val selectedPages: List<Int>,
    val status: VaultVisualAnalysisJobStatus,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val errorCode: String? = null
) {
    init {
        require(jobId.isNotBlank() && sourceDocumentId.isNotBlank())
        require(sourceDisplayName.isNotBlank() && sourceRelativePath.isNotBlank())
        require(sourceMimeType.isNotBlank() && sourceRevision.isNotBlank())
        require(providerId.isNotBlank() && modelId.isNotBlank() && task.isNotBlank())
        require(consentId.isNotBlank() && destinationEndpoint.startsWith("https://"))
        require(consentIssuedAtEpochMillis > 0)
        require(selectedPages.isNotEmpty() && selectedPages.size <= 3)
        require(selectedPages == selectedPages.distinct().sorted() && selectedPages.all { it > 0 })
        require(createdAtEpochMillis > 0 && updatedAtEpochMillis >= createdAtEpochMillis)
        require(errorCode == null || errorCode.isNotBlank())
    }
}

interface VaultVisualAnalysisJobRepository {
    fun observeJobs(): Flow<List<VaultVisualAnalysisJobRecord>>
    suspend fun upsert(job: VaultVisualAnalysisJobRecord)
    suspend fun get(jobId: String): VaultVisualAnalysisJobRecord?
    suspend fun delete(jobId: String)
}

/** One server-reported lifecycle transition. */
data class VaultVisualAnalysisJobProgress(
    val jobId: String,
    val status: VaultVisualAnalysisJobStatus,
    val updatedAtEpochMillis: Long,
    val errorCode: String? = null
)
