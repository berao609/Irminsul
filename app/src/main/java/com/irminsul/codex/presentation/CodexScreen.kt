package com.irminsul.codex.presentation





import android.content.Context
import android.content.SharedPreferences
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
import com.irminsul.codex.api.AccountProfile
import com.irminsul.codex.api.DailyNote
import com.irminsul.codex.api.HoYoLabClient
import com.irminsul.codex.data.repository.HoYoLabAccountRepository
import com.irminsul.codex.data.repository.HoYoLabPrivateDataCoordinator
import com.irminsul.codex.domain.model.RetrievalChannelState
import com.irminsul.codex.data.export.JsonDocumentWriter
import com.irminsul.codex.data.local.IrminsulDatabase
import com.irminsul.codex.data.local.repository.RoomAccountSnapshotStore
import com.irminsul.codex.data.local.repository.RoomPrivateAccountDataStore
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
    onThemeModeChange: (ThemeMode) -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("irminsul_prefs", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    val accountExportState by accountViewModel.uiState.collectAsStateWithLifecycle()

    var uid by remember { mutableStateOf(prefs.getString("uid", "") ?: "") }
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

    val privateDataCoordinator = remember(context) {
        HoYoLabPrivateDataCoordinator(
            privateDataStore = RoomPrivateAccountDataStore(
                IrminsulDatabase.getInstance(context.applicationContext)
            )
        )
    }
    var dailyNoteChannel by remember { mutableStateOf(RetrievalChannelState<DailyNote>()) }
    var accountProfileChannel by remember { mutableStateOf(RetrievalChannelState<AccountProfile>()) }
    var privateDataUid by remember { mutableStateOf("") }
    val dailyNote = dailyNoteChannel.value
    val accountProfile = accountProfileChannel.value
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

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
                try {
                    val byteCount = JsonDocumentWriter.write(content) {
                        context.contentResolver.openOutputStream(uri)
                    }
                    val kb = (byteCount / 1024).coerceAtLeast(1)
                    errorMessage = null
                    exportStatus = "Saved JSON file ($kb KB)."
                } catch (e: Exception) {
                    exportStatus = null
                    errorMessage = "Could not save file: ${e.message ?: "Unknown error."}"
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
            val saved = accountViewModel.saveCookie(targetCookie.trim())
            if (saved.isFailure) {
                errorMessage = "Could not securely save HoYoLAB credentials. Clear saved credentials and sign in again."
                credentialLoadError = true
                return@launch
            }
            prefs.edit().putString("uid", targetUid.trim()).apply()
            credentialLoadError = false
            cookie = targetCookie.trim()
            isLoading = true
            errorMessage = null

            // One refresh starts the portable account/Battle Chronicle retrieval
            // alongside the independent Daily Note and profile channels.
            // This path updates the in-app snapshot only; JSON export remains explicit.
            accountViewModel.analyzeAccount(targetUid.trim(), targetCookie.trim())

            if (privateDataUid != targetUid.trim()) {
                privateDataUid = targetUid.trim()
                dailyNoteChannel = RetrievalChannelState()
                accountProfileChannel = RetrievalChannelState()
                try {
                    val cached = privateDataCoordinator.restore(targetUid.trim())
                    if (cached != null) {
                        dailyNoteChannel = cached.dailyNote?.let {
                            RetrievalChannelState(
                                value = it.value,
                                status = RetrievalChannelState.Status.STALE,
                                retrievedAt = it.retrievedAt,
                                lastSuccessfulRetrievedAt = it.retrievedAt,
                                message = "Showing saved Daily Note while refreshing."
                            )
                        } ?: cached.dailyNoteError?.let {
                            RetrievalChannelState(status = RetrievalChannelState.Status.FAILED, message = it)
                        } ?: RetrievalChannelState()
                        accountProfileChannel = cached.accountProfile?.let {
                            RetrievalChannelState(
                                value = it.value,
                                status = RetrievalChannelState.Status.STALE,
                                retrievedAt = it.retrievedAt,
                                lastSuccessfulRetrievedAt = it.retrievedAt,
                                message = "Showing saved profile while refreshing."
                            )
                        } ?: cached.accountProfileError?.let {
                            RetrievalChannelState(status = RetrievalChannelState.Status.FAILED, message = it)
                        } ?: RetrievalChannelState()
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    dailyNoteChannel = RetrievalChannelState(
                        status = RetrievalChannelState.Status.FAILED,
                        message = "Could not restore saved Daily Note: ${error.message ?: "local storage error"}"
                    )
                    accountProfileChannel = RetrievalChannelState(
                        status = RetrievalChannelState.Status.FAILED,
                        message = "Could not restore saved profile: ${error.message ?: "local storage error"}"
                    )
                }
            }

            dailyNoteChannel = dailyNoteChannel.loading()
            accountProfileChannel = accountProfileChannel.loading()
            val refreshed = privateDataCoordinator.refresh(targetUid.trim(), targetCookie.trim())
            dailyNoteChannel = refreshed.dailyNote.result.fold(
                onSuccess = { value ->
                    dailyNoteChannel.success(value, refreshed.dailyNote.retrievedAt).copy(
                        message = refreshed.dailyNote.persistenceError
                    )
                },
                onFailure = { error ->
                    dailyNoteChannel.failure(
                        error.message ?: "Daily Note retrieval failed.",
                        refreshed.dailyNote.retrievedAt
                    )
                }
            )
            accountProfileChannel = refreshed.accountProfile.result.fold(
                onSuccess = { value ->
                    accountProfileChannel.success(value, refreshed.accountProfile.retrievedAt).copy(
                        message = refreshed.accountProfile.persistenceError
                    )
                },
                onFailure = { error ->
                    accountProfileChannel.failure(
                        error.message ?: "HoYoLAB profile retrieval failed.",
                        refreshed.accountProfile.retrievedAt
                    )
                }
            )

            val channelFailures = buildList {
                if (dailyNoteChannel.status == RetrievalChannelState.Status.FAILED ||
                    dailyNoteChannel.status == RetrievalChannelState.Status.STALE ||
                    dailyNoteChannel.message != null
                ) add("Daily Note: ${dailyNoteChannel.message}")
                if (accountProfileChannel.status == RetrievalChannelState.Status.FAILED ||
                    accountProfileChannel.status == RetrievalChannelState.Status.STALE ||
                    accountProfileChannel.message != null
                ) add("Profile: ${accountProfileChannel.message}")
            }
            errorMessage = channelFailures.joinToString("\n").takeIf { it.isNotBlank() }
            if (dailyNoteChannel.status == RetrievalChannelState.Status.SUCCESS) {
                showCredentials = false
            }
            isLoading = false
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
        privateDataUid = ""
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
            isLoading = true
            errorMessage = null
            HoYoLabClient.fetchGenshinUid(capturedCookie)
                .onSuccess { detectedUid ->
                    uid = detectedUid
                    refreshData(detectedUid, capturedCookie)
                }
                .onFailure {
                    isLoading = false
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
            prefs.edit().remove("uid").apply()
            uid = ""
            cookie = ""
            dailyNoteChannel = RetrievalChannelState()
            accountProfileChannel = RetrievalChannelState()
            privateDataUid = ""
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
        val loaded = accountViewModel.loadSavedCookie()
        loaded.onSuccess { savedCookie ->
            cookie = savedCookie.orEmpty()
            credentialLoadError = false
            showCredentials = uid.isBlank() || cookie.isBlank()
            if (uid.isNotBlank() && cookie.isNotBlank()) {
                refreshData()
            }
        }.onFailure {
            cookie = ""
            credentialLoadError = true
            showCredentials = true
            errorMessage = "Saved HoYoLAB credentials could not be decrypted. Clear them and sign in again."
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
                errorMessage = errorMessage,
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
                    EnhancementCalculatorSection(characters = toolsCharacters, preferences = prefs)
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
                    serverName = if (uid.isNotBlank()) HoYoLabClient.detectServer(uid) else null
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

                (errorMessage ?: accountExportState.errorMessage)?.let { message ->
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
                        serverName = HoYoLabClient.detectServer(uid),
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