package com.irminsul.codex

import android.app.Application
import com.irminsul.codex.data.memory.IrminsulDatabase
import com.irminsul.codex.domain.assistant.AssistantConversationRepository
import com.irminsul.codex.domain.memory.MemoryArchiveService
import com.irminsul.codex.domain.memory.MemoryRepository
import com.irminsul.codex.domain.knowledge.KnowledgeGraphRepository
import com.irminsul.codex.domain.project.ProjectRepository
import com.irminsul.codex.domain.agent.AgentRepository
import com.irminsul.codex.domain.retrieval.RetrievalService
import com.irminsul.codex.domain.retrieval.DefaultRetrievalService
import com.irminsul.codex.domain.automation.AutomationRepository
import com.irminsul.codex.integration.automation.AutomationServiceRepository
import com.irminsul.codex.integration.security.AutomationConnectionStore
import com.irminsul.codex.integration.assistant.RoomAssistantConversationRepository
import com.irminsul.codex.integration.memory.AndroidMemoryArchiveFileStore
import com.irminsul.codex.integration.memory.EncryptedMemoryArchiveService
import com.irminsul.codex.integration.memory.MemoryArchiveCodec
import com.irminsul.codex.integration.memory.RoomMemoryRepository
import com.irminsul.codex.integration.knowledge.RoomKnowledgeGraphRepository
import com.irminsul.codex.integration.project.RoomProjectRepository
import com.irminsul.codex.integration.agent.RoomAgentRepository
import com.irminsul.codex.integration.security.AssistantConversationCipher
import com.irminsul.codex.integration.security.MemoryRecordCipher
import com.irminsul.codex.integration.security.KnowledgeGraphCipher
import com.irminsul.codex.integration.security.ProjectCipher
import com.irminsul.codex.integration.security.AgentCipher
import com.irminsul.codex.integration.retrieval.MemoryRetrievalProvider
import com.irminsul.codex.integration.retrieval.KnowledgeGraphRetrievalProvider
import com.irminsul.codex.integration.retrieval.ProjectRetrievalProvider
import com.irminsul.codex.integration.retrieval.ConversationRetrievalProvider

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

    val knowledgeGraphRepository: KnowledgeGraphRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        RoomKnowledgeGraphRepository(database.knowledgeGraphDao(), KnowledgeGraphCipher(this))
    }

    val projectRepository: ProjectRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        RoomProjectRepository(database.projectDao(), ProjectCipher(this))
    }

    /** Shared retrieval is built from the canonical encrypted repositories, never a plaintext mirror. */
    val retrievalService: RetrievalService by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        DefaultRetrievalService(
            listOf(
                MemoryRetrievalProvider(memoryRepository),
                KnowledgeGraphRetrievalProvider(knowledgeGraphRepository),
                ProjectRetrievalProvider(projectRepository),
                ConversationRetrievalProvider(assistantConversationRepository)
            )
        )
    }

    val agentRepository: AgentRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        RoomAgentRepository(database.agentDao(), AgentCipher(this))
    }

    val automationRepository: AutomationRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AutomationServiceRepository(AutomationConnectionStore(this))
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
