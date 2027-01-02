package com.irminsul.codex.domain.agent

/**
 * A process-independent execution lease. The raw owner token is never persisted;
 * Room stores only its SHA-256 digest. The fencing generation increases on every
 * successful claim and must accompany every owner-bound journal mutation.
 */
data class AgentRunLease(
    val runId: String,
    val ownerToken: String,
    val fencingGeneration: Long,
    val acquiredAtEpochMillis: Long,
    val heartbeatAtEpochMillis: Long,
    val expiresAtEpochMillis: Long
) {
    init {
        require(runId.isNotBlank())
        require(ownerToken.length in MIN_OWNER_TOKEN_CHARS..MAX_OWNER_TOKEN_CHARS)
        require(fencingGeneration > 0)
        require(acquiredAtEpochMillis >= 0)
        require(heartbeatAtEpochMillis >= acquiredAtEpochMillis)
        require(expiresAtEpochMillis > heartbeatAtEpochMillis)
    }

    companion object {
        const val MIN_OWNER_TOKEN_CHARS = 32
        const val MAX_OWNER_TOKEN_CHARS = 256
    }
}

/** Durable ownership operations. Claims and renewals must be database-atomic. */
interface AgentRunOwnershipRepository {
    suspend fun claimRunOwnership(
        runId: String,
        ownerToken: String,
        nowEpochMillis: Long,
        leaseDurationMillis: Long
    ): AgentRunLease?

    suspend fun renewRunOwnership(
        lease: AgentRunLease,
        nowEpochMillis: Long,
        leaseDurationMillis: Long
    ): AgentRunLease?

    suspend fun releaseRunOwnership(lease: AgentRunLease, releasedAtEpochMillis: Long): Boolean
    suspend fun releaseTerminalRunOwnership(runId: String, releasedAtEpochMillis: Long): Boolean
    suspend fun updateRunOwned(run: AgentRun, lease: AgentRunLease, nowEpochMillis: Long): Boolean = false
    suspend fun isCurrentRunOwner(lease: AgentRunLease, nowEpochMillis: Long): Boolean
    suspend fun listExpiredRunOwnership(nowEpochMillis: Long, limit: Int): List<ExpiredAgentRunOwnership>

    companion object {
        const val MIN_LEASE_DURATION_MILLIS = 1_000L
        const val MAX_LEASE_DURATION_MILLIS = 5 * 60 * 1_000L
        const val MAX_PAGE_SIZE = 200
    }
}

data class ExpiredAgentRunOwnership(
    val runId: String,
    val fencingGeneration: Long,
    val heartbeatAtEpochMillis: Long,
    val expiresAtEpochMillis: Long
)
