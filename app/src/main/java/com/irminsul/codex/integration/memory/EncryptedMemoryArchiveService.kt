package com.irminsul.codex.integration.memory

import com.irminsul.codex.domain.memory.MemoryArchiveService
import com.irminsul.codex.domain.memory.MemoryRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Coordinates portable archive encryption with the canonical memory repository.
 * Archive cryptography and JSON processing run away from the Android main thread.
 */
class EncryptedMemoryArchiveService(
    private val repository: MemoryRepository,
    private val codec: MemoryArchiveCodec = MemoryArchiveCodec(),
    private val processingDispatcher: CoroutineDispatcher = Dispatchers.Default
) : MemoryArchiveService {

    override suspend fun createArchive(
        recoveryKey: CharArray,
        createdAtEpochMillis: Long
    ): ByteArray {
        try {
            val records = repository.exportAll()
            return withContext(processingDispatcher) {
                codec.encode(records, recoveryKey, createdAtEpochMillis)
            }
        } finally {
            recoveryKey.fill('\u0000')
        }
    }

    override suspend fun restoreArchive(
        archive: ByteArray,
        recoveryKey: CharArray
    ): Int {
        try {
            val records = withContext(processingDispatcher) {
                codec.decode(archive, recoveryKey)
            }
            repository.importAll(records)
            return records.size
        } finally {
            recoveryKey.fill('\u0000')
        }
    }
}
