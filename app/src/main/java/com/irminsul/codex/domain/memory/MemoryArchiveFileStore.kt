package com.irminsul.codex.domain.memory

/** User-selected file access for encrypted memory archives. */
interface MemoryArchiveFileStore {
    suspend fun write(destination: String, archive: ByteArray)

    suspend fun read(source: String): ByteArray
}
