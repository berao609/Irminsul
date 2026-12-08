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
import com.irminsul.codex.integration.assistant.AssistantProviderSettingsRepositoryImpl
import com.irminsul.codex.integration.assistant.AssistantProviderSettingsStore
import com.irminsul.codex.integration.migration.LegacyAccountDataCleanup
import com.irminsul.codex.integration.security.AssistantProviderCredentialStore
import com.irminsul.codex.presentation.IrminsulTheme
import com.irminsul.codex.presentation.IrminsulScreen
import com.irminsul.codex.presentation.IrminsulStartupScreen
import com.irminsul.codex.presentation.viewmodel.AssistantChatViewModel
import com.irminsul.codex.presentation.viewmodel.AssistantProviderSettingsViewModel
import com.irminsul.codex.presentation.viewmodel.MemoryViewModel
import com.irminsul.codex.presentation.viewmodel.DocumentViewModel
import com.irminsul.codex.presentation.viewmodel.KnowledgeViewModel
import com.irminsul.codex.presentation.viewmodel.ProjectViewModel
import com.irminsul.codex.presentation.viewmodel.AgentViewModel
import com.irminsul.codex.presentation.viewmodel.AutomationViewModel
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
                var settingsViewModel by remember {
                    mutableStateOf<AssistantProviderSettingsViewModel?>(null)
                }
                var assistantChatViewModel by remember {
                    mutableStateOf<AssistantChatViewModel?>(null)
                }
                var memoryViewModel by remember {
                    mutableStateOf<MemoryViewModel?>(null)
                }
                var projectViewModel by remember { mutableStateOf<ProjectViewModel?>(null) }
                var agentViewModel by remember { mutableStateOf<AgentViewModel?>(null) }
                var automationViewModel by remember { mutableStateOf<AutomationViewModel?>(null) }
                var documentViewModel by remember { mutableStateOf<DocumentViewModel?>(null) }
                var vaultViewModel by remember { mutableStateOf<VaultViewModel?>(null) }
                var knowledgeViewModel by remember {
                    mutableStateOf<KnowledgeViewModel?>(null)
                }
                var startupError by remember { mutableStateOf<String?>(null) }

                LaunchedEffect(Unit) {
                    try {
                        withContext(Dispatchers.IO) {
                            LegacyAccountDataCleanup(applicationContext).runIfNeeded()
                        }
                        val providerRepository = AssistantProviderSettingsRepositoryImpl(
                            AssistantProviderSettingsStore(applicationContext),
                            AssistantProviderCredentialStore(applicationContext)
                        )
                        settingsViewModel = ViewModelProvider(
                            this@MainActivity,
                            AssistantProviderSettingsViewModel.Factory(
                                providerRepository,
                                providerRepository
                            )
                        )[AssistantProviderSettingsViewModel::class.java]

                        val appContainer = application as IrminsulApplication
                        memoryViewModel = ViewModelProvider(
                            this@MainActivity,
                            MemoryViewModel.Factory(
                                appContainer.memoryRepository,
                                appContainer.memoryArchiveService,
                                appContainer.memoryArchiveFileStore
                            )
                        )[MemoryViewModel::class.java]
                        documentViewModel = ViewModelProvider(
                            this@MainActivity,
                            DocumentViewModel.Factory(
                                appContainer.documentRepository,
                                appContainer.documentImportService,
                                appContainer.documentFileStore
                            )
                        )[DocumentViewModel::class.java]
                        vaultViewModel = ViewModelProvider(
                            this@MainActivity,
                            VaultViewModel.Factory(appContainer.vaultRepository)
                        )[VaultViewModel::class.java]
                        knowledgeViewModel = ViewModelProvider(
                            this@MainActivity,
                            KnowledgeViewModel.Factory(appContainer.knowledgeGraphRepository)
                        )[KnowledgeViewModel::class.java]
                        projectViewModel = ViewModelProvider(
                            this@MainActivity,
                            ProjectViewModel.Factory(appContainer.projectRepository)
                        )[ProjectViewModel::class.java]
                        val conversationService = AssistantConversationServiceImpl(
                            providerRepository,
                            providerRepository,
                            appContainer.memoryRepository,
                            knowledgeGraphRepository = appContainer.knowledgeGraphRepository,
                            retrievalService = appContainer.retrievalService
                        )
                        assistantChatViewModel = ViewModelProvider(
                            this@MainActivity,
                            AssistantChatViewModel.Factory(
                                conversationService,
                                appContainer.assistantConversationRepository
                            )
                        )[AssistantChatViewModel::class.java]
                        agentViewModel = ViewModelProvider(
                            this@MainActivity,
                            AgentViewModel.Factory(appContainer.agentRepository, conversationService)
                        )[AgentViewModel::class.java]
                        automationViewModel = ViewModelProvider(
                            this@MainActivity,
                            AutomationViewModel.Factory(appContainer.automationRepository)
                        )[AutomationViewModel::class.java]
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        startupError = "Irminsul could not initialize its local data stores. Restart the app to retry."
                    }
                }

                val currentSettingsViewModel = settingsViewModel
                val currentMemoryViewModel = memoryViewModel
                val currentAssistantChatViewModel = assistantChatViewModel
                val currentKnowledgeViewModel = knowledgeViewModel
                val currentDocumentViewModel = documentViewModel
                val currentVaultViewModel = vaultViewModel
                val currentProjectViewModel = projectViewModel
                val currentAgentViewModel = agentViewModel
                val currentAutomationViewModel = automationViewModel
                if (currentSettingsViewModel == null || currentMemoryViewModel == null || currentAssistantChatViewModel == null || currentKnowledgeViewModel == null || currentDocumentViewModel == null || currentVaultViewModel == null || currentProjectViewModel == null || currentAgentViewModel == null || currentAutomationViewModel == null) {
                    IrminsulStartupScreen(error = startupError)
                } else {
                    IrminsulScreen(
                        assistantProviderSettingsViewModel = currentSettingsViewModel,
                        memoryViewModel = currentMemoryViewModel,
                        assistantChatViewModel = currentAssistantChatViewModel,
                        knowledgeViewModel = currentKnowledgeViewModel,
                        documentViewModel = currentDocumentViewModel,
                        vaultViewModel = currentVaultViewModel,
                        projectViewModel = currentProjectViewModel,
                        agentViewModel = currentAgentViewModel,
                        automationViewModel = currentAutomationViewModel
                    )
                }
            }
        }
    }
}
