package com.irminsul.codex.presentation





import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.clip
import com.irminsul.codex.domain.model.DataValue
import com.irminsul.codex.domain.assistant.AssistantContextCompiler
import com.irminsul.codex.domain.assistant.AssistantContextEnvelope
import com.irminsul.codex.domain.assistant.AssistantContextRequest
import com.irminsul.codex.domain.assistant.AssistantContextSection
import com.irminsul.codex.domain.assistant.CharacterDetailsAssistantContextProvider
import com.irminsul.codex.domain.assistant.EnhancementCalculatorAssistantContextProvider
import com.irminsul.codex.domain.assistant.EnhancementCalculatorWorkingState
import com.irminsul.codex.domain.assistant.LineupSimulatorAssistantContextProvider
import com.irminsul.codex.domain.assistant.AssistantToolDispatcher
import com.irminsul.codex.domain.assistant.AssistantToolDefinition
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.irminsul.codex.domain.model.RetrievalChannelState
import com.irminsul.codex.domain.model.GenshinServer
import com.irminsul.codex.ui.HoYoLabLoginDialog
import kotlinx.coroutines.launch
import com.irminsul.codex.domain.analysis.LineupSelectionRules
import com.irminsul.codex.presentation.viewmodel.AccountViewModel
import com.irminsul.codex.presentation.viewmodel.AssistantProviderSettingsViewModel
import com.irminsul.codex.presentation.viewmodel.EnhancementCatalogueViewModel
import com.irminsul.codex.presentation.viewmodel.EnhancementCalculatorViewModel
import com.irminsul.codex.presentation.viewmodel.WeaponPassiveViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CodexScreen(
    accountViewModel: AccountViewModel,
    enhancementCatalogueViewModel: EnhancementCatalogueViewModel,
    enhancementCalculatorViewModel: EnhancementCalculatorViewModel,
    weaponPassiveViewModel: WeaponPassiveViewModel,
    assistantProviderSettingsViewModel: AssistantProviderSettingsViewModel
) {
    val scope = rememberCoroutineScope()
    val tabStateHolder = rememberSaveableStateHolder()
    val accountExportState by accountViewModel.uiState.collectAsStateWithLifecycle()

    var uid by remember { mutableStateOf("") }
    var credentialLoadError by remember { mutableStateOf(false) }
    var cookie by remember { mutableStateOf("") }
    var showCredentials by remember { mutableStateOf(uid.isBlank()) }
    var showWebLogin by remember { mutableStateOf(false) }
    var navigationState by rememberSaveable(stateSaver = AppNavigationState.Saver) {
        mutableStateOf(AppNavigationState())
    }
    val selectedTab = navigationState.selectedTab
    val visualsBackStack = navigationState.visualsStack
    val showEnhancementCalculator =
        navigationState.currentToolsDestination == ToolsDestination.ENHANCEMENT_CALCULATOR
    var showAiSheet by remember { mutableStateOf(false) }
    var assistantContext by remember { mutableStateOf<AssistantContextEnvelope?>(null) }
    var enhancementCalculatorWorkingState by remember { mutableStateOf<EnhancementCalculatorWorkingState?>(null) }
    var enhancementCalculatorAssistantDispatcher by remember { mutableStateOf<AssistantToolDispatcher?>(null) }
    var showLineupSimulator by rememberSaveable { mutableStateOf(false) }
    var selectedLineupCharacterIds by rememberSaveable { mutableStateOf(emptyList<Int>()) }
    val aiSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showAllRecommendations by rememberSaveable { mutableStateOf(false) }
    var selectedCharacterId by rememberSaveable { mutableStateOf<Int?>(null) }

    val dailyNoteChannel = accountExportState.dailyNoteChannel
    val accountProfileChannel = accountExportState.accountProfileChannel
    val dailyNote = dailyNoteChannel.value
    val accountProfile = accountProfileChannel.value
    var isDetectingUid by remember { mutableStateOf(false) }
    val isLoading = isDetectingUid || accountExportState.isExporting || accountExportState.isRefreshingPrivateData
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val displayedErrorMessage = errorMessage ?: accountExportState.privateDataErrorMessage



    var exportedJson by remember { mutableStateOf<String?>(null) }
    var exportStatus by remember { mutableStateOf<String?>(null) }
    var showJsonPreview by remember { mutableStateOf(false) }
    val clipboardManager = LocalClipboardManager.current

    val saveFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val content = exportedJson
        when {
            uri == null -> {
                exportStatus = "Save cancelled."
            }
            content == null -> {
                exportStatus = null
                errorMessage = "No export data is available to save."
            }
            else -> {
                scope.launch {
                    accountViewModel.saveExportDocument(content, uri.toString()).onSuccess { byteCount ->
                        val kb = (byteCount / 1024).coerceAtLeast(1)
                        errorMessage = null
                        exportStatus = "Saved JSON file ($kb KB)."
                    }.onFailure { error ->
                        exportStatus = null
                        errorMessage = "Could not save file: ${error.message ?: "Unknown error."}"
                    }
                }
            }
        }
    }

    fun refreshData(targetUid: String = uid, targetCookie: String = cookie) {
        if (targetUid.isBlank() || targetCookie.isBlank()) {
            errorMessage = "Enter both your UID and HoYoLAB cookie."
            return
        }
        scope.launch {
            val normalizedUid = targetUid.trim()
            val normalizedCookie = targetCookie.trim()
            val saved = accountViewModel.saveAccountSession(normalizedUid, normalizedCookie)
            if (saved.isFailure) {
                errorMessage = "Could not securely save the account session. Clear saved credentials and sign in again."
                credentialLoadError = true
                return@launch
            }
            uid = normalizedUid
            cookie = normalizedCookie
            credentialLoadError = false
            errorMessage = null
            accountViewModel.analyzeAccount(normalizedUid, normalizedCookie)
            accountViewModel.refreshPrivateData(normalizedUid, normalizedCookie)
        }
    }

    fun extractAccountJson() {
        if (uid.isBlank() || cookie.isBlank()) {
            errorMessage = "Sign in with HoYoLAB first."
            return
        }
        errorMessage = null
        exportStatus = null
        exportedJson = null
        showJsonPreview = false
        accountViewModel.exportAccount(uid, cookie)
    }

    LaunchedEffect(accountExportState.pendingExport) {
        val completedExport = accountExportState.pendingExport ?: return@LaunchedEffect
        val json = completedExport.rawJson
        exportedJson = json
        val jsonByteCount = json.toByteArray(Charsets.UTF_8).size
        val kb = (jsonByteCount / 1024).coerceAtLeast(1)
        val exportLabel = when (completedExport.snapshot.overallStatus.name) {
            "SUCCESS" -> "Complete export"
            "PARTIAL" -> "Partial export. Some sections are unavailable."
            "FAILED" -> "Export contains no successfully retrieved account sections."
            else -> "Export status unavailable. Check export_status in the JSON."
        }
        exportStatus = "$exportLabel ($kb KB). Ready to preview or save."
        showJsonPreview = false
        accountViewModel.acknowledgeExport()
    }

    fun handleWebLoginSuccess(capturedCookie: String) {
        showWebLogin = false
        scope.launch {
            cookie = capturedCookie.trim()
            credentialLoadError = false
            isDetectingUid = true
            errorMessage = null
            accountViewModel.resolveGenshinUid(capturedCookie, uid)
                .onSuccess { resolvedUid ->
                    isDetectingUid = false
                    uid = resolvedUid
                    refreshData(resolvedUid, capturedCookie)
                }
                .onFailure {
                    isDetectingUid = false
                    errorMessage = "Could not detect your Genshin UID from this HoYoLAB session. Open Account to enter your UID manually, then tap Save & Sync."
                }
        }
    }

    fun clearSavedCredentials() {
        scope.launch {
            val cleared = accountViewModel.clearSavedAccountSession()
            if (cleared.isFailure) {
                errorMessage = "Could not completely clear the saved account session. Please retry."
                return@launch
            }
            uid = ""
            cookie = ""
            exportedJson = null
            exportStatus = null
            showJsonPreview = false
            showCredentials = true
            showWebLogin = false
            credentialLoadError = false
            errorMessage = null
        }
    }

    LaunchedEffect(uid) {
        if (uid.isNotBlank()) {
            accountViewModel.restoreLatestSnapshot(uid)
        }
    }

    LaunchedEffect(Unit) {
        accountViewModel.loadSavedAccountSession()
            .onSuccess { savedSession ->
                uid = savedSession.uid.orEmpty()
                cookie = savedSession.cookie.orEmpty()
                credentialLoadError = false
                showCredentials = uid.isBlank() || cookie.isBlank()
                if (uid.isNotBlank() && cookie.isNotBlank()) {
                    refreshData(uid, cookie)
                }
            }
            .onFailure {
                uid = ""
                cookie = ""
                credentialLoadError = true
                showCredentials = true
                errorMessage = "Saved account settings or HoYoLAB credentials could not be loaded. Clear them and sign in again."
            }
    }

    LaunchedEffect(accountExportState.dailyNoteChannel.status) {
        if (accountExportState.dailyNoteChannel.status == com.irminsul.codex.domain.model.RetrievalChannelState.Status.SUCCESS) {
            showCredentials = false
        }
    }

    val isInitialSignIn = selectedTab == CodexTab.HOME && (uid.isBlank() || cookie.isBlank())

    fun openAiAssistant() {
        assistantContext = when {
            selectedTab == CodexTab.VISUALS &&
                navigationState.currentVisualsDestination == VisualsDestination.CHARACTER_DETAILS -> {
                val snapshot = accountExportState.snapshot
                val provider = CharacterDetailsAssistantContextProvider(
                    characters = snapshot?.characters ?: DataValue.Missing,
                    sectionMetadata = snapshot?.sections?.get("characters"),
                    selectedCharacterId = selectedCharacterId
                )
                AssistantContextCompiler().compile(
                    request = AssistantContextRequest(
                        activeFeatureId = CharacterDetailsAssistantContextProvider.FEATURE_ID,
                        activeDestination = "visuals.character-details",
                        requestedSections = setOf(AssistantContextSection.CHARACTER_BUILD)
                    ),
                    providers = listOf(provider)
                )
            }
            selectedTab == CodexTab.TOOLS && showEnhancementCalculator -> {
                enhancementCalculatorWorkingState?.let { workingState ->
                    val provider = EnhancementCalculatorAssistantContextProvider(workingState)
                    AssistantContextCompiler().compile(
                        request = AssistantContextRequest(
                            activeFeatureId = EnhancementCalculatorAssistantContextProvider.FEATURE_ID,
                            activeDestination = "tools.enhancement-calculator",
                            requestedSections = setOf(
                                AssistantContextSection.DETERMINISTIC_RESULTS,
                                AssistantContextSection.MATERIAL_INVENTORY
                            )
                        ),
                        providers = listOf(provider)
                    )
                }
            }
            selectedTab == CodexTab.TOOLS && !showEnhancementCalculator && showLineupSimulator -> {
                val snapshot = accountExportState.snapshot
                val provider = LineupSimulatorAssistantContextProvider(
                    roster = snapshot?.characters ?: DataValue.Missing,
                    sectionMetadata = snapshot?.sections?.get("characters"),
                    selectedCharacterIds = selectedLineupCharacterIds
                )
                AssistantContextCompiler().compile(
                    request = AssistantContextRequest(
                        activeFeatureId = LineupSimulatorAssistantContextProvider.FEATURE_ID,
                        activeDestination = "tools.lineup-simulator",
                        requestedSections = setOf(AssistantContextSection.OWNED_ROSTER)
                    ),
                    providers = listOf(provider)
                )
            }
            else -> null
        }
        showAiSheet = true
    }


    fun navigateVisuals(destination: VisualsDestination) {
        navigationState = navigationState.navigateVisuals(destination)
    }

    fun backFromVisuals() {
        navigationState = navigationState.back()
    }

    BackHandler(
        enabled = navigationState.currentTabCanGoBack && !showAiSheet
    ) {
        navigationState = navigationState.back()
    }

    val currentRouteKey = when (selectedTab) {
        CodexTab.HOME -> navigationState.homeStack.joinToString("|") { it.name }
        CodexTab.VISUALS -> navigationState.visualsStack.joinToString("|") { it.name }
        CodexTab.TOOLS -> navigationState.toolsStack.joinToString("|") { it.name }
        CodexTab.ACCOUNT -> navigationState.accountStack.joinToString("|") { it.name }
    }

    if (showWebLogin) {
        HoYoLabLoginDialog(
            onCookieCaptured = { handleWebLoginSuccess(it) },
            onDismiss = { showWebLogin = false }
        )
    }

    val isImmersiveRoster = selectedTab == CodexTab.VISUALS &&
        navigationState.currentVisualsDestination in setOf(
            VisualsDestination.CHARACTER_ROSTER,
            VisualsDestination.WEAPON_ROSTER
        )

    Scaffold(
        bottomBar = {
            if (!isImmersiveRoster) {
                CodexPrimaryNavigationBar(
                    navigationState = navigationState,
                    onTabSelected = { tab ->
                        navigationState = navigationState.selectTab(tab)
                        if (tab == CodexTab.ACCOUNT) showCredentials = true
                    }
                )
            }
        },
        floatingActionButton = {
            if (
                selectedTab == CodexTab.VISUALS &&
                navigationState.currentVisualsDestination == VisualsDestination.CHARACTER_ROSTER
            ) {
                SmallFloatingActionButton(
                    onClick = { navigateVisuals(VisualsDestination.CHARACTER_DETAILS) },
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ) {
                    AppIcon(
                        AppIconName.CHEVRON_RIGHT,
                        contentDescription = "View selected character",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        },
        floatingActionButtonPosition = FabPosition.Center
    ) { innerPadding ->
        tabStateHolder.SaveableStateProvider(key = "$selectedTab:$currentRouteKey") {
            if (isInitialSignIn) {
            InitialSignInSection(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                isLoading = isLoading,
                credentialLoadError = credentialLoadError,
                errorMessage = displayedErrorMessage,
                onSignIn = { showWebLogin = true },
                onClearSavedCredentials = { clearSavedCredentials() }
            )
        } else if (selectedTab == CodexTab.TOOLS && showEnhancementCalculator) {
            val toolsCharacters = when (val value = accountExportState.snapshot?.characters) {
                is DataValue.Available -> value.value
                is DataValue.Stale -> value.value
                else -> emptyList()
            }
            CodexNestedDestinationLayout(
                modifier = Modifier.padding(innerPadding),
                title = "Enhancement Calculator",
                onBack = { navigationState = navigationState.back() },
                onOpenAi = ::openAiAssistant,
                immersive = true
            ) {
                EnhancementCalculatorSection(
                    characters = toolsCharacters,
                    catalogueViewModel = enhancementCatalogueViewModel,
                    calculatorViewModel = enhancementCalculatorViewModel,
                    onWorkingStateChanged = { enhancementCalculatorWorkingState = it },
                    onAssistantDispatcherChanged = { enhancementCalculatorAssistantDispatcher = it }
                )
            }
        } else if (
            selectedTab == CodexTab.ACCOUNT &&
            navigationState.currentAccountDestination == AccountDestination.SETTINGS
        ) {
            CodexNestedDestinationLayout(
                modifier = Modifier.padding(innerPadding),
                title = "Settings",
                onBack = { navigationState = navigationState.back() }
            ) {
                Text("AI provider & privacy", style = MaterialTheme.typography.titleLarge)
                AssistantProviderSettingsSection(viewModel = assistantProviderSettingsViewModel)
            }
        } else if (selectedTab == CodexTab.VISUALS) {
            VisualsSection(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                destination = visualsBackStack.last(),
                onNavigate = ::navigateVisuals,
                onBack = ::backFromVisuals,
                onOpenAi = ::openAiAssistant,
                snapshot = accountExportState.snapshot,
                intelligenceOverview = accountExportState.intelligenceOverview,
                isExporting = accountExportState.isExporting,
                isRestoringSnapshot = accountExportState.isRestoringSnapshot,
                isAnalyzing = accountExportState.isAnalyzingIntelligence,
                errorMessage = accountExportState.intelligenceErrorMessage,
                hasCredentials = uid.isNotBlank() && cookie.isNotBlank(),
                selectedCharacterId = selectedCharacterId,
                onCharacterSelected = { selectedCharacterId = it },
                showAllRecommendations = showAllRecommendations,
                onShowAllRecommendationsChange = { showAllRecommendations = it },
                onAnalyzeAccount = { accountViewModel.analyzeAccount(uid, cookie) },
                weaponPassiveViewModel = weaponPassiveViewModel
            )
        } else {
            Column(
                modifier = Modifier.fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (selectedTab == CodexTab.HOME) {
                    CodexScreenHeader(
                        title = "Irminsul Codex",
                        uid = uid,
                        serverName = if (uid.isNotBlank()) GenshinServer.fromUid(uid) else null,
                        onOpenAi = ::openAiAssistant
                    )
                } else {
                    CodexScreenHeader(
                        title = "",
                        uid = "",
                        serverName = null,
                        onOpenAi = if (selectedTab == CodexTab.TOOLS) ::openAiAssistant else null
                    )
                }

                AccountSection(
                    showCredentialsPanel = showCredentials && (
                        selectedTab == CodexTab.ACCOUNT || uid.isBlank() || cookie.isBlank()
                    ),
                    uid = uid,
                    onUidChange = { uid = it },
                    cookie = cookie,
                    onCookieChange = { cookie = it },
                    credentialLoadError = credentialLoadError,
                    isLoading = isLoading,
                    isExporting = accountExportState.isExporting,
                    onSignIn = { showWebLogin = true },
                    onClearSavedCredentials = { clearSavedCredentials() },
                    onSaveAndSync = { refreshData() },
                    showExportPanel = selectedTab == CodexTab.ACCOUNT && uid.isNotBlank() && cookie.isNotBlank(),
                    exportProgress = accountExportState.progress,
                    exportStatus = exportStatus,
                    hasExport = exportedJson != null,
                    isRestoringSnapshot = accountExportState.isRestoringSnapshot,
                    onExport = { extractAccountJson() },
                    onPreview = { showJsonPreview = true },
                    onSave = {
                        if (exportedJson != null) {
                            saveFileLauncher.launch("genshin_${uid.trim()}.json")
                        }
                    },
                    showAccountOverview = selectedTab == CodexTab.ACCOUNT,
                    showCredentials = showCredentials,
                    onManageAccount = { showCredentials = true },
                    onHideAccountCredentials = { showCredentials = false },
                    onOpenSettings = {
                        navigationState = navigationState.navigateAccount(AccountDestination.SETTINGS)
                    }
                )

                if (selectedTab == CodexTab.TOOLS) {
                    val toolsCharacters = when (val value = accountExportState.snapshot?.characters) {
                        is DataValue.Available -> value.value
                        is DataValue.Stale -> value.value
                        else -> emptyList()
                    }
                    val availableLineupIds = toolsCharacters.map { it.id }.toSet()
                    val activeLineupIds = selectedLineupCharacterIds.filter { it in availableLineupIds }
                    ToolsSection(
                        characters = toolsCharacters,
                        showLineupSimulator = showLineupSimulator,
                        selectedLineupCharacterIds = activeLineupIds,
                        rosterIsStale = accountExportState.snapshot?.characters is DataValue.Stale,
                        rosterIsPartial = accountExportState.snapshot?.sections?.get("characters")?.status?.name == "PARTIAL",
                        onOpenEnhancementCalculator = {
                            navigationState = navigationState.navigateTools(ToolsDestination.ENHANCEMENT_CALCULATOR)
                        },
                        onToggleLineupSimulator = { showLineupSimulator = !showLineupSimulator },
                        onToggleLineupCharacter = { characterId ->
                            selectedLineupCharacterIds = LineupSelectionRules.toggle(activeLineupIds, characterId)
                        }
                    )
                }

                (displayedErrorMessage ?: accountExportState.errorMessage)?.let { message ->
                    ScreenErrorBanner(message)
                }

                if (selectedTab == CodexTab.HOME && isLoading && dailyNote == null) {
                    HomeInitialLoadingIndicator()
                }

                if (selectedTab == CodexTab.HOME) {
                    val homeSnapshot = accountExportState.snapshot
                    val rosterCount = when (val roster = homeSnapshot?.characters) {
                        is DataValue.Available -> roster.value.size
                        is DataValue.Stale -> roster.value.size
                        else -> null
                    }
                    HomeSection(
                        uid = uid,
                        accountProfile = accountProfile,
                        rosterCount = rosterCount,
                        exportedAt = homeSnapshot?.metadata?.exportedAt?.toString(),
                        hasSnapshot = homeSnapshot != null,
                        dailyNote = dailyNote,
                        dailyNoteStatusMessage = when (dailyNoteChannel.status) {
                            RetrievalChannelState.Status.STALE -> "Refresh failed. Showing the last successful Daily Note."
                            RetrievalChannelState.Status.FAILED -> dailyNoteChannel.message ?: "Daily Note is unavailable."
                            RetrievalChannelState.Status.SUCCESS -> dailyNoteChannel.message
                            else -> null
                        },
                        accountProfileStatusMessage = when (accountProfileChannel.status) {
                            RetrievalChannelState.Status.STALE -> "Profile refresh failed. Showing the last successful profile."
                            RetrievalChannelState.Status.FAILED -> accountProfileChannel.message ?: "Profile is unavailable."
                            RetrievalChannelState.Status.SUCCESS -> accountProfileChannel.message
                            else -> null
                        },
                        isLoading = isLoading,
                        canSync = uid.isNotBlank() && cookie.isNotBlank(),
                        isExporting = accountExportState.isExporting,
                        intelligenceOverview = accountExportState.intelligenceOverview,
                        onOpenAnalysis = {
                            navigationState = navigationState
                                .selectTab(CodexTab.VISUALS)
                                .navigateVisuals(VisualsDestination.ACCOUNT_ANALYSIS)
                        },
                        onRefreshDailyNote = { refreshData() }
                    )
                }
            }
        }
        }
        if (showJsonPreview && exportedJson != null) {
            AccountDataJsonPreviewDialog(
                json = exportedJson.orEmpty(),
                onDismiss = { showJsonPreview = false },
                onCopy = {
                    clipboardManager.setText(AnnotatedString(exportedJson.orEmpty()))
                    exportStatus = "Copied full account JSON to clipboard."
                }
            )
        }
        if (showAiSheet) {
            AiAssistantSheet(
                sheetState = aiSheetState,
                context = assistantContext,
                registeredTools = if (assistantContext?.activeFeatureId == "enhancement-calculator") enhancementCalculatorAssistantDispatcher?.definitions().orEmpty() else emptyList(),
                onDismiss = { showAiSheet = false }
            )
        }
    }
}