package com.irminsul.codex.domain.memory

/**
 * Creates and restores user-owned memory archives without exposing persistence
 * or cryptographic implementation details to the presentation layer.
 *
 * Implementations own and clear the supplied recovery-key buffer.
 */
interface MemoryArchiveService {
    suspend fun createArchive(
        recoveryKey: CharArray,
        createdAtEpochMillis: Long
    ): ByteArray

    /** Returns the number of records restored. Existing IDs must never be overwritten. */
    suspend fun restoreArchive(
        archive: ByteArray,
        recoveryKey: CharArray
    ): Int
}
