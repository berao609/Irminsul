package com.irminsul.codex

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelProvider
import com.irminsul.codex.integration.assistant.AssistantConversationServiceImpl
import com.irminsul.codex.integration.document.LibrarySelectionStore
import com.irminsul.codex.domain.agent.AgentExecutionJournal
import com.irminsul.codex.integration.assistant.AssistantProviderSettingsRepositoryImpl
import com.irminsul.codex.integration.assistant.DefaultAssistantTransportFactory
import com.irminsul.codex.integration.assistant.AssistantProviderModelCatalogImpl
import com.irminsul.codex.integration.assistant.AssistantProviderSettingsStore
import com.irminsul.codex.integration.migration.LegacyAccountDataCleanup
import com.irminsul.codex.integration.security.AssistantProviderCredentialStore
import com.irminsul.codex.presentation.IrminsulTheme
import com.irminsul.codex.presentation.IrminsulScreen
import com.irminsul.codex.presentation.DEFAULT_IRMINSUL_WALLPAPER_NAME
import com.irminsul.codex.presentation.IrminsulStartupScreen
import com.irminsul.codex.presentation.viewmodel.AgentViewModel
import com.irminsul.codex.presentation.viewmodel.AssistantChatViewModel
import com.irminsul.codex.presentation.viewmodel.AssistantProviderSettingsViewModel
import com.irminsul.codex.presentation.viewmodel.AutomationViewModel
import com.irminsul.codex.presentation.viewmodel.DocumentViewModel
import com.irminsul.codex.presentation.viewmodel.KnowledgeViewModel
import com.irminsul.codex.presentation.viewmodel.MemoryViewModel
import com.irminsul.codex.presentation.viewmodel.ProjectViewModel
import com.irminsul.codex.presentation.viewmodel.VaultViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }

        setContent {
            val view = LocalView.current
            IrminsulTheme(window = window, view = view) {
                var appContainer by remember { mutableStateOf<IrminsulApplication?>(null) }
                var providerRepository by remember {
                    mutableStateOf<AssistantProviderSettingsRepositoryImpl?>(null)
                }
                var startupError by remember { mutableStateOf<String?>(null) }

                LaunchedEffect(Unit) {
                    try {
                        // Render the app shell first. The one-time legacy cleanup must
                        // not gate the first usable frame on every cold process start.
                        appContainer = application as IrminsulApplication
                        providerRepository = AssistantProviderSettingsRepositoryImpl(
                            AssistantProviderSettingsStore(applicationContext),
                            AssistantProviderCredentialStore(applicationContext)
                        )
                        withContext(Dispatchers.IO) {
                            LegacyAccountDataCleanup(applicationContext).runIfNeeded()
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        startupError = "Irminsul could not initialize its local data stores. Restart the app to retry."
                    }
                }

                val container = appContainer
                val settingsRepository = providerRepository
                if (container == null || settingsRepository == null) {
                    IrminsulStartupScreen(error = startupError)
                } else {
                    val librarySelectionStore = remember(applicationContext) { LibrarySelectionStore(applicationContext) }
                    val conversationService = remember(container, settingsRepository, librarySelectionStore) {
                        lazy {
                            AssistantConversationServiceImpl(
                                settingsRepository,
                                settingsRepository,
                                container.memoryRepository,
                                knowledgeGraphRepository = container.knowledgeGraphRepository,
                                retrievalService = container.retrievalService,
                                projectRepository = container.projectRepository,
                                vaultRepository = container.vaultRepository,
                                enableSharedCapabilityTools = true,
                                capabilityGrantRepository = container.assistantCapabilityGrantRepository,
                                mcpServerRepository = container.assistantMcpServerRepository,
                                mcpServerTransport = container.assistantMcpServerTransport,
                                executionJournal = container.agentRepository as? AgentExecutionJournal,
                                agentRepository = container.agentRepository,
                                selectedDocumentIds = librarySelectionStore::selectedIds
                            )
                        }
                    }
                    val appearancePreferences = remember(applicationContext) {
                        applicationContext.getSharedPreferences("irminsul_appearance", MODE_PRIVATE)
                    }
                    IrminsulScreen(
                        embeddingSettingsStore = container.embeddingSettingsStore,
                        initialWallpaper = appearancePreferences.getString("wallpaper", DEFAULT_IRMINSUL_WALLPAPER_NAME) ?: DEFAULT_IRMINSUL_WALLPAPER_NAME,
                        saveWallpaper = { value ->
                            appearancePreferences.edit().putString("wallpaper", value).apply()
                        },
                        getAssistantProviderSettingsViewModel = {
                            ViewModelProvider(
                                this@MainActivity,
                                AssistantProviderSettingsViewModel.Factory(settingsRepository, settingsRepository, AssistantProviderModelCatalogImpl(), DefaultAssistantTransportFactory)
                            )[AssistantProviderSettingsViewModel::class.java]
                        },
                        getMemoryViewModel = {
                            ViewModelProvider(
                                this@MainActivity,
                                MemoryViewModel.Factory(
                                    container.memoryRepository,
                                    container.memoryArchiveService,
                                    container.memoryArchiveFileStore
                                )
                            )[MemoryViewModel::class.java]
                        },
                        getAssistantChatViewModel = {
                            ViewModelProvider(
                                this@MainActivity,
                                AssistantChatViewModel.Factory(
                                    conversationService.value,
                                    container.assistantConversationRepository,
                                    container.assistantCapabilityGrantRepository,
                                    container.assistantMcpServerRepository,
                                    container.assistantMcpCredentialStore,
                                    container.assistantMcpServerTransport,
                                    container.vaultRepository,
                                    container.documentRepository,
                                    onLibraryNoteSaved = {
                                        ViewModelProvider(
                                            this@MainActivity,
                                            VaultViewModel.Factory(container.vaultRepository, container.vaultAttachmentExtractor, container.vaultVisualAnalysisCoordinator, container.vaultVisualAnalysisJobRepository, container.documentRepository)
                                        )[VaultViewModel::class.java].refresh()
                                    }
                                )
                            )[AssistantChatViewModel::class.java]
                        },
                        getKnowledgeViewModel = {
                            ViewModelProvider(
                                this@MainActivity,
                                KnowledgeViewModel.Factory(container.knowledgeGraphRepository)
                            )[KnowledgeViewModel::class.java]
                        },
                        getDocumentViewModel = {
                            ViewModelProvider(
                                this@MainActivity,
                                DocumentViewModel.Factory(
                                    container.documentRepository,
                                    container.documentImportService,
                                    container.documentFileStore,
                                    container.vaultAttachmentExtractor,
                                    librarySelectionStore
                                )
                            )[DocumentViewModel::class.java]
                        },
                        getVaultViewModel = {
                            ViewModelProvider(
                                this@MainActivity,
                                VaultViewModel.Factory(container.vaultRepository, container.vaultAttachmentExtractor, container.vaultVisualAnalysisCoordinator, container.vaultVisualAnalysisJobRepository, container.documentRepository)
                            )[VaultViewModel::class.java]
                        },
                        getProjectViewModel = {
                            ViewModelProvider(
                                this@MainActivity,
                                ProjectViewModel.Factory(container.projectRepository)
                            )[ProjectViewModel::class.java]
                        },
                        getAgentViewModel = {
                            ViewModelProvider(
                                this@MainActivity,
                                AgentViewModel.Factory(container.agentRepository, conversationService.value)
                            )[AgentViewModel::class.java]
                        },
                        getAutomationViewModel = {
                            ViewModelProvider(
                                this@MainActivity,
                                AutomationViewModel.Factory(container.automationRepository)
                            )[AutomationViewModel::class.java]
                        }
                    )
                }
            }
        }
    }
}
