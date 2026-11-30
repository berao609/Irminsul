package com.irminsul.codex.presentation





import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import coil.compose.SubcomposeAsyncImage
import com.irminsul.codex.domain.model.CharacterSnapshot
import com.irminsul.codex.domain.model.DataValue
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.irminsul.codex.domain.model.RetrievalChannelState
import com.irminsul.codex.domain.model.GenshinServer
import com.irminsul.codex.domain.repository.MaterialInventoryStore
import com.irminsul.codex.data.repository.HoYoLabAccountRepository
import com.irminsul.codex.data.local.IrminsulDatabase
import com.irminsul.codex.data.local.repository.RoomAccountSnapshotStore
import com.irminsul.codex.ui.HoYoLabLoginDialog
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.irminsul.codex.domain.analysis.LineupSelectionRules
import com.irminsul.codex.presentation.viewmodel.AccountViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CodexScreen(
    accountViewModel: AccountViewModel,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    materialInventoryStore: MaterialInventoryStore
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val accountExportState by accountViewModel.uiState.collectAsStateWithLifecycle()

    var uid by remember { mutableStateOf("") }
    var credentialLoadError by remember { mutableStateOf(false) }
    var cookie by remember { mutableStateOf("") }
    var showCredentials by remember { mutableStateOf(uid.isBlank()) }
    var showWebLogin by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableStateOf(CodexTab.HOME) }
    var visualsBackStack by rememberSaveable { mutableStateOf(listOf(VisualsDestination.OVERVIEW)) }
    var showAiSheet by remember { mutableStateOf(false) }
    var showEnhancementCalculator by remember { mutableStateOf(false) }
    var showLineupSimulator by remember { mutableStateOf(false) }
    var selectedLineupCharacterIds by remember { mutableStateOf(emptyList<Int>()) }
    val aiSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showAllRecommendations by remember { mutableStateOf(false) }
    var selectedCharacterId by remember { mutableStateOf<Int?>(null) }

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
                    accountViewModel.saveExportDocument(content) {
                        context.contentResolver.openOutputStream(uri)
                    }.onSuccess { byteCount ->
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
            val saved = accountViewModel.saveCookie(normalizedCookie)
            if (saved.isFailure) {
                errorMessage = "Could not securely save HoYoLAB credentials. Clear saved credentials and sign in again."
                credentialLoadError = true
                return@launch
            }
            val uidSaved = accountViewModel.saveUid(normalizedUid)
            if (uidSaved.isFailure) {
                errorMessage = "Could not save the selected Genshin account UID."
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
            val saved = accountViewModel.saveCookie(capturedCookie.trim())
            if (saved.isFailure) {
                cookie = ""
                credentialLoadError = true
                showCredentials = true
                errorMessage = "Could not securely save the HoYoLAB session. Clear saved credentials and sign in again."
                return@launch
            }
            cookie = capturedCookie.trim()
            credentialLoadError = false
            isDetectingUid = true
            errorMessage = null
            accountViewModel.detectGenshinUid(capturedCookie)
                .onSuccess { detectedUid ->
                    isDetectingUid = false
                    uid = detectedUid
                    refreshData(detectedUid, capturedCookie)
                }
                .onFailure {
                    isDetectingUid = false
                    if (uid.isNotBlank()) {
                        refreshData(uid, capturedCookie)
                    } else {
                        errorMessage = "Could not detect your Genshin UID from this HoYoLAB session. Open Account to enter your UID manually, then tap Save & Sync."
                    }
                }
        }
    }

    fun clearSavedCredentials() {
        scope.launch {
            val cleared = accountViewModel.clearSavedCredentials()
            if (cleared.isFailure) {
                errorMessage = "Could not clear saved HoYoLAB credentials. Please retry."
                return@launch
            }
            val uidCleared = accountViewModel.clearSavedUid()
            uid = ""
            cookie = ""
            exportedJson = null
            exportStatus = null
            showJsonPreview = false
            showCredentials = true
            showWebLogin = false
            credentialLoadError = false
            errorMessage = if (uidCleared.isFailure) "Credentials were cleared, but the saved account UID could not be removed." else null
        }
    }

    LaunchedEffect(uid) {
        if (uid.isNotBlank()) {
            accountViewModel.restoreLatestSnapshot(uid)
        }
    }

    LaunchedEffect(Unit) {
        val savedUidResult = accountViewModel.loadSavedUid()
        val savedUid = savedUidResult.getOrElse {
            errorMessage = "The saved Genshin account UID could not be loaded."
            ""
        }.orEmpty()
        uid = savedUid

        val loaded = accountViewModel.loadSavedCookie()
        loaded.onSuccess { savedCookie ->
            cookie = savedCookie.orEmpty()
            credentialLoadError = false
            showCredentials = savedUid.isBlank() || cookie.isBlank()
            if (savedUid.isNotBlank() && cookie.isNotBlank()) {
                refreshData(savedUid, cookie)
            }
        }.onFailure {
            cookie = ""
            credentialLoadError = true
            showCredentials = true
            errorMessage = "Saved HoYoLAB credentials could not be decrypted. Clear them and sign in again."
        }
    }

    LaunchedEffect(accountExportState.dailyNoteChannel.status) {
        if (accountExportState.dailyNoteChannel.status == com.irminsul.codex.domain.model.RetrievalChannelState.Status.SUCCESS) {
            showCredentials = false
        }
    }

    val isInitialSignIn = selectedTab == CodexTab.HOME && (uid.isBlank() || cookie.isBlank())

    fun navigateVisuals(destination: VisualsDestination) {
        visualsBackStack = VisualsNavigationStack.navigate(visualsBackStack, destination)
    }

    fun backFromVisuals() {
        visualsBackStack = VisualsNavigationStack.back(visualsBackStack)
    }

    BackHandler(
        enabled = selectedTab == CodexTab.VISUALS && visualsBackStack.size > 1 && !showAiSheet
    ) {
        backFromVisuals()
    }

    BackHandler(
        enabled = selectedTab == CodexTab.TOOLS && showEnhancementCalculator && !showAiSheet
    ) {
        showEnhancementCalculator = false
    }

    val isNestedDestination =
        (selectedTab == CodexTab.TOOLS && showEnhancementCalculator) ||
            (selectedTab == CodexTab.VISUALS && visualsBackStack.size > 1)

    if (showWebLogin) {
        HoYoLabLoginDialog(
            onCookieCaptured = { handleWebLoginSuccess(it) },
            onDismiss = { showWebLogin = false }
        )
    }

    Scaffold(
        bottomBar = {
            if (!isNestedDestination) {
                CodexBottomNavigationBar(
                    selectedTab = selectedTab,
                    onTabSelected = { tab ->
                        selectedTab = tab
                        if (tab == CodexTab.ACCOUNT) showCredentials = true
                    },
                    onOpenAi = { showAiSheet = true }
                )
            }
        }
    ) { innerPadding ->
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
            Column(Modifier.fillMaxSize().padding(innerPadding)) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 8.dp, end = 20.dp, top = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(onClick = { showEnhancementCalculator = false }) {
                        AppIcon(AppIconName.BACK, contentDescription = "Back to Tools")
                    }
                    Text("Enhancement Calculator", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(20.dp)
                ) {
                    EnhancementCalculatorSection(characters = toolsCharacters, inventoryStore = materialInventoryStore)
                }
            }
        } else if (selectedTab == CodexTab.VISUALS) {
            VisualsSection(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                destination = visualsBackStack.last(),
                onNavigate = ::navigateVisuals,
                onBack = ::backFromVisuals,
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
                onAnalyzeAccount = { accountViewModel.analyzeAccount(uid, cookie) }
            )
        } else {
            Column(
                modifier = Modifier.fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                CodexScreenHeader(
                    uid = uid,
                    serverName = if (uid.isNotBlank()) GenshinServer.fromUid(uid) else null
                )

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
                    showSettings = selectedTab == CodexTab.ACCOUNT,
                    themeMode = themeMode,
                    onThemeModeChange = onThemeModeChange,
                    showCredentials = showCredentials,
                    onManageAccount = { showCredentials = true },
                    onHideAccountCredentials = { showCredentials = false }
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
                        onOpenEnhancementCalculator = { showEnhancementCalculator = true },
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
                        serverName = GenshinServer.fromUid(uid),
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
                            selectedTab = CodexTab.VISUALS
                            visualsBackStack = listOf(
                                VisualsDestination.OVERVIEW,
                                VisualsDestination.ACCOUNT_ANALYSIS
                            )
                        },
                        onRefreshDailyNote = { refreshData() }
                    )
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
                onDismiss = { showAiSheet = false }
            )
        }
    }
}