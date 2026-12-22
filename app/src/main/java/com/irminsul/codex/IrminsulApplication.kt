package com.irminsul.codex

import android.app.Application
import com.irminsul.codex.data.memory.IrminsulDatabase
import com.irminsul.codex.integration.vault.QualifiedVaultVisualAnalysisCapabilityResolver
import com.irminsul.codex.integration.vault.RoomVaultMathRecognitionQualificationRepository
import com.irminsul.codex.domain.vault.VaultRepository
import com.irminsul.codex.integration.vault.AndroidVaultRepository
import com.irminsul.codex.integration.vault.AndroidVaultAttachmentExtractor
import com.irminsul.codex.integration.assistant.AssistantProviderSettingsRepositoryImpl
import com.irminsul.codex.integration.assistant.AssistantProviderSettingsStore
import com.irminsul.codex.integration.security.AssistantProviderCredentialStore
import com.irminsul.codex.integration.vault.AndroidVaultVisualPagePreparer
import com.irminsul.codex.integration.vault.BuiltinVaultVisualAnalysisCapabilityResolver
import com.irminsul.codex.domain.vault.InMemoryVaultVisualAnalysisConsentStore
import com.irminsul.codex.integration.vault.BackendVaultVisualAnalysisTransport
import com.irminsul.codex.integration.vault.VaultVisualAnalysisCoordinator
import com.irminsul.codex.integration.vault.RoomVaultVisualAnalysisJobRepository
import com.irminsul.codex.domain.vault.VaultVisualAnalysisJobRepository
import com.irminsul.codex.domain.vault.VaultVisualAnalysisExecutor
import com.irminsul.codex.domain.assistant.AssistantConversationRepository
import com.irminsul.codex.domain.memory.MemoryArchiveService
import com.irminsul.codex.domain.memory.MemoryRepository
import com.irminsul.codex.domain.knowledge.KnowledgeGraphRepository
import com.irminsul.codex.domain.project.ProjectRepository
import com.irminsul.codex.domain.agent.AgentRepository
import com.irminsul.codex.domain.agent.AgentSpecialistPreferenceRepository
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
import com.irminsul.codex.integration.agent.RoomAgentSpecialistPreferenceRepository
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
import com.irminsul.codex.domain.retrieval.RevisionAwareVectorIndex
import com.irminsul.codex.domain.retrieval.EmbeddingGenerator
import com.irminsul.codex.integration.retrieval.AndroidEncryptedVectorIndex
import com.irminsul.codex.integration.retrieval.OpenAiCompatibleEmbeddingGenerator
import com.irminsul.codex.integration.retrieval.AndroidEmbeddingSettingsStore
import com.irminsul.codex.integration.retrieval.CanonicalSemanticIndexCoordinator
import com.irminsul.codex.integration.retrieval.ConversationSemanticIndexSource
import com.irminsul.codex.integration.retrieval.DocumentSemanticIndexSource
import com.irminsul.codex.integration.retrieval.KnowledgeGraphSemanticIndexSource
import com.irminsul.codex.integration.retrieval.MemorySemanticIndexSource
import com.irminsul.codex.integration.retrieval.ProjectSemanticIndexSource
import com.irminsul.codex.integration.retrieval.VaultSemanticIndexSource
import com.irminsul.codex.integration.retrieval.HybridGraphRetrievalService
import kotlinx.coroutines.sync.Mutex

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

    val vaultVisualAnalysisJobRepository: VaultVisualAnalysisJobRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        RoomVaultVisualAnalysisJobRepository(database.vaultVisualAnalysisJobDao(), AgentCipher(this))
    }

    val vaultRepository: VaultRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AndroidVaultRepository(this)
    }

    /** Local, bounded extraction for provider-backed attachments. Original files remain canonical. */
    val vaultAttachmentExtractor by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AndroidVaultAttachmentExtractor(this)
    }


    /** Shares the same provider settings and Keystore credentials used by Assistant chat. */
    private val visualAnalysisProviderRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AssistantProviderSettingsRepositoryImpl(
            AssistantProviderSettingsStore(this),
            AssistantProviderCredentialStore(this)
        )
    }

    /** Shared encrypted backend connection used by automation and bounded multimodal dispatch. */
    val automationConnectionStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AutomationConnectionStore(this)
    }

    val vaultMathRecognitionQualificationRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        RoomVaultMathRecognitionQualificationRepository(
            database.vaultMathRecognitionQualificationDao(),
            AgentCipher(this)
        )
    }

    /** One-shot visual consent and the only provider dispatch route for Vault visual analysis. */
    val vaultVisualAnalysisCoordinator: VaultVisualAnalysisCoordinator by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val consentStore = InMemoryVaultVisualAnalysisConsentStore()
        val capabilityResolver = QualifiedVaultVisualAnalysisCapabilityResolver(
            delegate = BuiltinVaultVisualAnalysisCapabilityResolver(),
            qualifications = vaultMathRecognitionQualificationRepository
        )
        val providerRepository = visualAnalysisProviderRepository
        val executor = VaultVisualAnalysisExecutor(
            consentVerifier = consentStore,
            transport = BackendVaultVisualAnalysisTransport(automationConnectionStore, providerRepository),
            capabilityResolver = capabilityResolver,
            maxPages = BuiltinVaultVisualAnalysisCapabilityResolver.MAX_PAGES_PER_REQUEST,
            maxBytesPerPage = BuiltinVaultVisualAnalysisCapabilityResolver.MAX_IMAGE_BYTES.toInt(),
            maxTotalBytes = BuiltinVaultVisualAnalysisCapabilityResolver.MAX_TOTAL_IMAGE_BYTES
        )
        VaultVisualAnalysisCoordinator(
            pagePreparer = AndroidVaultVisualPagePreparer(this),
            settingsRepository = providerRepository,
            credentialRepository = providerRepository,
            consentStore = consentStore,
            capabilityResolver = capabilityResolver,
            executor = executor
        )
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

    /** Serializes semantic indexing/search against consent revocation and provider identity changes. */
    val semanticEmbeddingAccessLock: Mutex by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { Mutex() }

    /** Durable semantic vectors are derived data, encrypted locally, and rebuildable from canonical sources. */
    val semanticVectorIndex: AndroidEncryptedVectorIndex by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AndroidEncryptedVectorIndex(this)
    }

    /** Semantic indexing is disabled until the user explicitly opts in under Settings. */
    val embeddingSettingsStore: AndroidEmbeddingSettingsStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AndroidEmbeddingSettingsStore(this, { semanticVectorIndex.clearAllSnapshots() }, { semanticVectorIndex.usage() }, semanticEmbeddingAccessLock)
    }

    val semanticEmbeddingGenerator: EmbeddingGenerator by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        OpenAiCompatibleEmbeddingGenerator(embeddingSettingsStore::configuration)
    }

    val semanticIndexingCoordinator: CanonicalSemanticIndexCoordinator by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        CanonicalSemanticIndexCoordinator(
            listOf(
                MemorySemanticIndexSource(memoryRepository),
                KnowledgeGraphSemanticIndexSource(knowledgeGraphRepository),
                ProjectSemanticIndexSource(projectRepository),
                DocumentSemanticIndexSource(documentRepository),
                ConversationSemanticIndexSource(assistantConversationRepository),
                VaultSemanticIndexSource(vaultRepository)
            ),
            semanticEmbeddingGenerator,
            semanticVectorIndex
        )
    }

    /** Hybrid retrieval keeps canonical source providers authoritative and adds fresh semantic ranks. */
    val retrievalService: RetrievalService by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val canonical = DefaultRetrievalService(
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
        HybridGraphRetrievalService(
            lexical = canonical,
            embedder = semanticEmbeddingGenerator,
            index = semanticVectorIndex,
            indexing = semanticIndexingCoordinator,
            configuration = embeddingSettingsStore::configuration,
            accessLock = semanticEmbeddingAccessLock
        )
    }

    val agentRepository: AgentRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        RoomAgentRepository(database.agentDao(), AgentCipher(this))
    }

    /** User-owned specialist enablement survives registry refreshes and app restarts. */
    val agentSpecialistPreferenceRepository: AgentSpecialistPreferenceRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        RoomAgentSpecialistPreferenceRepository(database.agentSpecialistPreferenceDao())
    }

    val automationRepository: AutomationRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AutomationServiceRepository(automationConnectionStore)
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
