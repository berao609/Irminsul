package com.irminsul.codex

import android.app.Application
import com.irminsul.codex.data.memory.IrminsulDatabase
import com.irminsul.codex.domain.memory.MemoryArchiveService
import com.irminsul.codex.domain.memory.MemoryRepository
import com.irminsul.codex.integration.memory.AndroidMemoryArchiveFileStore
import com.irminsul.codex.integration.memory.EncryptedMemoryArchiveService
import com.irminsul.codex.integration.memory.MemoryArchiveCodec
import com.irminsul.codex.integration.memory.RoomMemoryRepository
import com.irminsul.codex.integration.security.MemoryRecordCipher

/**
 * Owns process-scoped dependencies. The database is created lazily and is not
 * tied to an Activity or Composable lifecycle.
 */
class IrminsulApplication : Application() {
    val memoryRepository: MemoryRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val database = IrminsulDatabase.create(this)
        RoomMemoryRepository(database.memoryDao(), MemoryRecordCipher(this))
    }

    val memoryArchiveService: MemoryArchiveService by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        EncryptedMemoryArchiveService(memoryRepository, MemoryArchiveCodec())
    }

    val memoryArchiveFileStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AndroidMemoryArchiveFileStore(contentResolver)
    }
}
