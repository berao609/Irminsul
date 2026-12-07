package com.irminsul.codex

import android.app.Application
import com.irminsul.codex.data.memory.IrminsulDatabase
import com.irminsul.codex.domain.assistant.AssistantConversationRepository
import com.irminsul.codex.domain.memory.MemoryArchiveService
import com.irminsul.codex.domain.memory.MemoryRepository
import com.irminsul.codex.integration.assistant.RoomAssistantConversationRepository
import com.irminsul.codex.integration.memory.AndroidMemoryArchiveFileStore
import com.irminsul.codex.integration.memory.EncryptedMemoryArchiveService
import com.irminsul.codex.integration.memory.MemoryArchiveCodec
import com.irminsul.codex.integration.memory.RoomMemoryRepository
import com.irminsul.codex.integration.security.AssistantConversationCipher
import com.irminsul.codex.integration.security.MemoryRecordCipher

/**
 * Owns process-scoped dependencies. The database is created lazily and is not
 * tied to an Activity or Composable lifecycle.
 */
class IrminsulApplication : Application() {
    private val database by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        IrminsulDatabase.create(this)
    }

    val memoryRepository: MemoryRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        RoomMemoryRepository(database.memoryDao(), MemoryRecordCipher(this))
    }

    val assistantConversationRepository: AssistantConversationRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        RoomAssistantConversationRepository(
            database.assistantConversationDao(),
            AssistantConversationCipher(this)
        )
    }

    val memoryArchiveService: MemoryArchiveService by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        EncryptedMemoryArchiveService(memoryRepository, MemoryArchiveCodec())
    }

    val memoryArchiveFileStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AndroidMemoryArchiveFileStore(contentResolver)
    }
}
