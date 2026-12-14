package com.irminsul.codex

import android.app.Application
import com.irminsul.codex.data.memory.IrminsulDatabase
import com.irminsul.codex.domain.vault.VaultRepository
import com.irminsul.codex.integration.vault.AndroidVaultRepository
import com.irminsul.codex.domain.assistant.AssistantConversationRepository
import com.irminsul.codex.domain.memory.MemoryArchiveService
import com.irminsul.codex.domain.memory.MemoryRepository
import com.irminsul.codex.domain.knowledge.KnowledgeGraphRepository
import com.irminsul.codex.domain.project.ProjectRepository
import com.irminsul.codex.domain.agent.AgentRepository
import com.irminsul.codex.domain.document.DocumentRepository
import com.irminsul.codex.domain.document.DocumentImportService
import com.irminsul.codex.integration.document.AndroidDocumentFileStore
import com.irminsul.codex.integration.document.RoomDocumentRepository
import com.irminsul.codex.integration.security.DocumentCipher
import com.irminsul.codex.domain.retrieval.RetrievalService
import com.irminsul.codex.domain.retrieval.DefaultRetrievalService
import com.irminsul.codex.domain.automation.AutomationRepository
import com.irminsul.codex.integration.automation.AutomationServiceRepository
import com.irminsul.codex.integration.security.AutomationConnectionStore
import com.irminsul.codex.integration.assistant.RoomAssistantConversationRepository
import com.irminsul.codex.domain.assistant.AssistantCapabilityGrantRepository
import com.irminsul.codex.integration.assistant.SharedPreferencesAssistantCapabilityGrantRepository
import com.irminsul.codex.domain.assistant.AssistantMcpServerRepository
import com.irminsul.codex.integration.assistant.SharedPreferencesAssistantMcpServerRepository
import com.irminsul.codex.integration.assistant.OkHttpAssistantMcpServerTransport
import com.irminsul.codex.domain.assistant.AssistantMcpServerTransport
import com.irminsul.codex.domain.assistant.AssistantMcpCredentialStore
import com.irminsul.codex.integration.assistant.AndroidAssistantMcpCredentialStore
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
import com.irminsul.codex.integration.retrieval.DocumentRetrievalProvider
import com.irminsul.codex.integration.retrieval.ConversationRetrievalProvider
import com.irminsul.codex.integration.retrieval.VaultRetrievalProvider
import com.irminsul.codex.integration.retrieval.KnowledgeGraphReferenceResolver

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

    val vaultRepository: VaultRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AndroidVaultRepository(this)
    }

    val documentRepository: DocumentRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        RoomDocumentRepository(database.documentDao(), DocumentCipher(this))
    }

    val documentFileStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AndroidDocumentFileStore(contentResolver)
    }

    val documentImportService by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        DocumentImportService(documentFileStore, documentRepository)
    }

    /** Shared retrieval is built from the canonical encrypted repositories, never a plaintext mirror. */
    val retrievalService: RetrievalService by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        DefaultRetrievalService(
            listOf(
                MemoryRetrievalProvider(memoryRepository),
                KnowledgeGraphRetrievalProvider(
                    knowledgeGraphRepository,
                    KnowledgeGraphReferenceResolver(
                        memoryRepository = memoryRepository,
                        knowledgeRepository = knowledgeGraphRepository,
                        projectRepository = projectRepository,
                        documentRepository = documentRepository,
                        conversationRepository = assistantConversationRepository,
                        vaultRepository = vaultRepository
                    )
                ),
                ProjectRetrievalProvider(projectRepository),
                DocumentRetrievalProvider(documentRepository),
                ConversationRetrievalProvider(assistantConversationRepository),
                VaultRetrievalProvider(vaultRepository)
            )
        )
    }

    val agentRepository: AgentRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        RoomAgentRepository(database.agentDao(), AgentCipher(this))
    }

    val automationRepository: AutomationRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AutomationServiceRepository(AutomationConnectionStore(this))
    }

    val assistantCapabilityGrantRepository: AssistantCapabilityGrantRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        SharedPreferencesAssistantCapabilityGrantRepository(this)
    }

    val assistantMcpServerRepository: AssistantMcpServerRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        SharedPreferencesAssistantMcpServerRepository(this)
    }

    val assistantMcpCredentialStore: AssistantMcpCredentialStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AndroidAssistantMcpCredentialStore(this)
    }

    val assistantMcpServerTransport: AssistantMcpServerTransport by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        OkHttpAssistantMcpServerTransport(credentialResolver = assistantMcpCredentialStore::resolve)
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
