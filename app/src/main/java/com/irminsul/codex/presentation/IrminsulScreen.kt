package com.irminsul.codex.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.composables.icons.lucide.R
import com.irminsul.codex.presentation.viewmodel.*
import com.irminsul.codex.domain.retrieval.EmbeddingSettingsRepository
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IrminsulScreen(
    embeddingSettingsStore: EmbeddingSettingsRepository,
    getAssistantProviderSettingsViewModel: () -> AssistantProviderSettingsViewModel,
    getMemoryViewModel: () -> MemoryViewModel,
    getAssistantChatViewModel: () -> AssistantChatViewModel,
    getKnowledgeViewModel: () -> KnowledgeViewModel,
    getDocumentViewModel: () -> DocumentViewModel,
    getVaultViewModel: () -> VaultViewModel,
    getProjectViewModel: () -> ProjectViewModel,
    getAgentViewModel: () -> AgentViewModel,
    getAutomationViewModel: () -> AutomationViewModel,
    initialWallpaper: String = DEFAULT_IRMINSUL_WALLPAPER_NAME,
    saveWallpaper: (String) -> Unit = {}
) {
    var selectedDestination by rememberSaveable { mutableStateOf(IrminsulDestination.HOME.name) }
    var pendingLibraryDocumentId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingLibraryPassageOrdinal by rememberSaveable { mutableStateOf<Int?>(null) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var mcpSettingsOpen by rememberSaveable { mutableStateOf(false) }
    var optionsOpen by rememberSaveable { mutableStateOf(false) }
    var wallpaperOpen by rememberSaveable { mutableStateOf(false) }
    var selectedWallpaperName by rememberSaveable { mutableStateOf(initialWallpaper) }
    var draftWallpaperName by rememberSaveable { mutableStateOf(selectedWallpaperName) }
    val selectedWallpaper = IrminsulWallpaper.values()
        .firstOrNull { it.name == selectedWallpaperName } ?: IrminsulWallpaper.NONE
    val draftWallpaper = IrminsulWallpaper.values()
        .firstOrNull { it.name == draftWallpaperName } ?: selectedWallpaper
    val destination = IrminsulDestination.valueOf(selectedDestination)
    val stateHolder = rememberSaveableStateHolder()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var dockExpanded by rememberSaveable { mutableStateOf(true) }
    val dockScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                when {
                    consumed.y < -1f -> dockExpanded = false
                    consumed.y > 1f -> dockExpanded = true
                }
                return Offset.Zero
            }
        }
    }

    BackHandler(enabled = settingsOpen || optionsOpen || wallpaperOpen) {
        when {
            wallpaperOpen -> wallpaperOpen = false
            optionsOpen -> optionsOpen = false
            mcpSettingsOpen -> mcpSettingsOpen = false
            else -> settingsOpen = false
        }
    }

    Box(Modifier.fillMaxSize()) {
        IrminsulWallpaperLayer(if (wallpaperOpen) draftWallpaper else selectedWallpaper)
        ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = !settingsOpen,
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier.widthIn(max = 340.dp)
                    .liquidGlass(RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp)),
                drawerContainerColor = Color(0xD91A202B)
            ) {
                Column(
                    Modifier.fillMaxHeight().navigationBarsPadding()
                        .padding(horizontal = IrminsulSpacing.md, vertical = IrminsulSpacing.lg)
                ) {
                    Text("Irminsul", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Personal knowledge workspace",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = IrminsulSpacing.xs, bottom = IrminsulSpacing.lg)
                    )
                    HorizontalDivider()
                    Column(
                        Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = IrminsulSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)
                    ) {
                        IrminsulDestination.entries.forEach { item ->
                            NavigationDrawerItem(
                                label = { Text(item.label) },
                                icon = { Icon(painterResource(item.iconRes), contentDescription = null) },
                                selected = !settingsOpen && destination == item,
                                onClick = {
                                    selectedDestination = item.name
                                    settingsOpen = false
                                    mcpSettingsOpen = false
                                    scope.launch { drawerState.close() }
                                }
                            )
                        }
                    }
                    HorizontalDivider()
                    NavigationDrawerItem(
                        label = { Text("Appearance & wallpaper") },
                        icon = { Icon(painterResource(R.drawable.lucide_ic_palette), contentDescription = null) },
                        selected = wallpaperOpen,
                        onClick = {
                            draftWallpaperName = selectedWallpaperName
                            wallpaperOpen = true
                            scope.launch { drawerState.close() }
                        },
                        modifier = Modifier.padding(top = IrminsulSpacing.md)
                    )
                    NavigationDrawerItem(
                        label = { Text("MCP Servers") },
                        icon = { Icon(painterResource(R.drawable.lucide_ic_settings), contentDescription = null) },
                        selected = settingsOpen && mcpSettingsOpen,
                        onClick = {
                            settingsOpen = true
                            mcpSettingsOpen = true
                            scope.launch { drawerState.close() }
                        },
                        modifier = Modifier.padding(top = IrminsulSpacing.md)
                    )
                    NavigationDrawerItem(
                        label = { Text("AI provider settings") },
                        icon = { Icon(painterResource(R.drawable.lucide_ic_settings), contentDescription = null) },
                        selected = settingsOpen && !mcpSettingsOpen,
                        onClick = {
                            settingsOpen = true
                            mcpSettingsOpen = false
                            scope.launch { drawerState.close() }
                        },
                        modifier = Modifier.padding(top = IrminsulSpacing.md)
                    )
                }
            }
        }
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            modifier = Modifier.nestedScroll(dockScrollConnection),
            bottomBar = {
                // Assistant is an immersive workspace. Keep global navigation in
                // the drawer so the chat and composer retain the full screen height.
                if (!settingsOpen && destination != IrminsulDestination.ASSISTANT) {
                    ScrollReactiveNavigationDock(
                        expanded = dockExpanded,
                        selectedDestination = destination,
                        onSelect = { selectedDestination = it.name }
                    )
                }
            },
            topBar = {
                val topBarShape = RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)
                TopAppBar(
                    modifier = Modifier
                        .clip(topBarShape)
                        .liquidGlass(topBarShape),
                    title = {
                        Text(
                            if (settingsOpen) if (mcpSettingsOpen) "MCP Servers" else "Settings" else if (destination == IrminsulDestination.HOME) "Irminsul" else destination.label,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = {
                            if (settingsOpen) { if (mcpSettingsOpen) mcpSettingsOpen = false else settingsOpen = false } else scope.launch { drawerState.open() }
                        }) {
                            Icon(
                                painterResource(if (settingsOpen) R.drawable.lucide_ic_arrow_left else R.drawable.lucide_ic_menu),
                                contentDescription = if (settingsOpen) "Back" else "Open navigation"
                            )
                        }
                    },
                    actions = {
                        if (!settingsOpen) {
                            IconButton(onClick = { optionsOpen = true }) {
                                Icon(painterResource(R.drawable.lucide_ic_sliders_horizontal), contentDescription = "Open screen options")
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xC91A202B))
                )
            }
        ) { padding ->
            if (settingsOpen) {
                if (mcpSettingsOpen) {
                    AssistantMcpServersSettingsScreen(remember { getAssistantChatViewModel() }, Modifier.padding(padding))
                } else {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding)
                            .padding(horizontal = IrminsulSpacing.md, vertical = IrminsulSpacing.sm),
                        verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.md)
                    ) {
                        Text("Configure the AI provider used by the assistant.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        AssistantProviderSettingsSection(remember { getAssistantProviderSettingsViewModel() })
                        SemanticEmbeddingSettingsSection(embeddingSettingsStore)
                        TextButton(onClick = { mcpSettingsOpen = true }) { Text("Manage MCP servers") }
                    }
                }
            } else {
                stateHolder.SaveableStateProvider(destination.name) {
                    DestinationContent(
                        destination = destination,
                        padding = padding,
                        onNavigate = { selectedDestination = it.name },
                        getMemoryViewModel = getMemoryViewModel,
                        getAssistantChatViewModel = getAssistantChatViewModel,
                        getAssistantProviderSettingsViewModel = getAssistantProviderSettingsViewModel,
                        onOpenProviderSettings = { mcpSettingsOpen = false; settingsOpen = true },
                        getKnowledgeViewModel = getKnowledgeViewModel,
                        getDocumentViewModel = getDocumentViewModel,
                        getVaultViewModel = getVaultViewModel,
                        getProjectViewModel = getProjectViewModel,
                        getAgentViewModel = getAgentViewModel,
                        getAutomationViewModel = getAutomationViewModel,
                        pendingLibraryDocumentId = pendingLibraryDocumentId,
                        pendingLibraryPassageOrdinal = pendingLibraryPassageOrdinal,
                        onOpenLibrarySource = { documentId, passageOrdinal ->
                            pendingLibraryDocumentId = documentId
                            pendingLibraryPassageOrdinal = passageOrdinal
                            selectedDestination = IrminsulDestination.LIBRARY.name
                            settingsOpen = false
                            mcpSettingsOpen = false
                        },
                        onLibrarySourceOpened = { documentId ->
                            if (pendingLibraryDocumentId == documentId) {
                                pendingLibraryDocumentId = null
                                pendingLibraryPassageOrdinal = null
                            }
                        }
                    )
                }
            }
        }
        }
    }

    if (wallpaperOpen) {
        WallpaperPickerDialog(
            selected = draftWallpaper,
            onSelect = { draftWallpaperName = it.name },
            onDismiss = { wallpaperOpen = false },
            onApply = {
                selectedWallpaperName = draftWallpaperName
                saveWallpaper(selectedWallpaperName)
                wallpaperOpen = false
            }
        )
    }

    if (optionsOpen) {
        Dialog(
            onDismissRequest = { optionsOpen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        ) {
            Box(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.38f))
                    .clickable { optionsOpen = false }
            ) {
                Surface(
                    Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.88f)
                        .widthIn(max = 360.dp).clickable { },
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 6.dp,
                    shape = MaterialTheme.shapes.large
                ) {
                    Column(
                        Modifier.fillMaxSize().navigationBarsPadding().padding(IrminsulSpacing.lg),
                        verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.md)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Screen options", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                                Text(destination.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = { optionsOpen = false }) { Text("Close") }
                        }
                        HorizontalDivider()
                        Text("Workspace settings", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text("Manage the AI provider and connection used by the assistant.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = { optionsOpen = false; settingsOpen = true }) { Text("AI provider settings") }
                        Spacer(Modifier.weight(1f))
                        Text(
                            "Screen-specific filters, sorting, and view controls will appear here when supported by this screen.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DestinationContent(
    destination: IrminsulDestination,
    padding: PaddingValues,
    onNavigate: (IrminsulDestination) -> Unit,
    getMemoryViewModel: () -> MemoryViewModel,
    getAssistantChatViewModel: () -> AssistantChatViewModel,
    getAssistantProviderSettingsViewModel: () -> AssistantProviderSettingsViewModel,
    onOpenProviderSettings: () -> Unit,
    getKnowledgeViewModel: () -> KnowledgeViewModel,
    getDocumentViewModel: () -> DocumentViewModel,
    getVaultViewModel: () -> VaultViewModel,
    getProjectViewModel: () -> ProjectViewModel,
    getAgentViewModel: () -> AgentViewModel,
    getAutomationViewModel: () -> AutomationViewModel,
    pendingLibraryDocumentId: String?,
    pendingLibraryPassageOrdinal: Int?,
    onOpenLibrarySource: (String, Int) -> Unit,
    onLibrarySourceOpened: (String) -> Unit
) {
    when (destination) {
        IrminsulDestination.ASSISTANT -> AssistantScreen(
            viewModel = remember { getAssistantChatViewModel() },
            modifier = Modifier.fillMaxSize().padding(padding),
            providerViewModel = remember { getAssistantProviderSettingsViewModel() },
            onOpenProviderSettings = onOpenProviderSettings,
            onOpenLibrarySource = onOpenLibrarySource
        )
        IrminsulDestination.LIBRARY -> LibraryScreen(
            getMemoryViewModel, getKnowledgeViewModel, getDocumentViewModel, getVaultViewModel,
            Modifier.fillMaxSize().padding(padding), DEFAULT_LIBRARY_SECTION,
            openDocumentId = pendingLibraryDocumentId,
            openPassageOrdinal = pendingLibraryPassageOrdinal,
            onSourceOpened = onLibrarySourceOpened,
            onOpenLibrarySource = onOpenLibrarySource
        )
        IrminsulDestination.PROJECTS -> ProjectScreen(remember { getProjectViewModel() }, Modifier.fillMaxSize().padding(padding))
        else -> Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding)
                .padding(horizontal = IrminsulSpacing.lg, vertical = IrminsulSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.lg)
        ) {
            when (destination) {
                IrminsulDestination.HOME -> {
                    Text("Your personal workspace, connected.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Card(
                        Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                    ) {
                        Column(Modifier.fillMaxWidth().padding(IrminsulSpacing.lg), verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)) {
                            Text("Start with a thought", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            Text("Ask a question, explore an idea, or work through something with context you choose to share.", color = MaterialTheme.colorScheme.onPrimaryContainer)
                            Button(onClick = { onNavigate(IrminsulDestination.ASSISTANT) }) { Text("Open assistant") }
                        }
                    }
                    HomeKnowledgeGraph(remember { getVaultViewModel() })
                    Column(verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                        Text("Your workspace", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("Memory, knowledge, projects, and focused agent runs are available in your workspace.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                IrminsulDestination.AGENTS -> AgentScreen(remember { getAgentViewModel() }, remember { getAutomationViewModel() }, Modifier.fillMaxWidth())
                else -> Unit
            }
        }
    }
}

@Composable
private fun LibraryScreen(
    getMemoryViewModel: () -> MemoryViewModel,
    getKnowledgeViewModel: () -> KnowledgeViewModel,
    getDocumentViewModel: () -> DocumentViewModel,
    getVaultViewModel: () -> VaultViewModel,
    modifier: Modifier = Modifier,
    initialSection: LibrarySection = DEFAULT_LIBRARY_SECTION,
    openDocumentId: String? = null,
    openPassageOrdinal: Int? = null,
    onSourceOpened: (String) -> Unit = {},
    onOpenLibrarySource: (String, Int) -> Unit = { _, _ -> }
) {
    var sectionName by rememberSaveable { mutableStateOf(initialSection.name) }
    LaunchedEffect(openDocumentId, openPassageOrdinal) {
        if (openDocumentId != null) sectionName = LibrarySection.DOCUMENTS.name
    }
    val section = LibrarySection.valueOf(sectionName)
    val stateHolder = rememberSaveableStateHolder()
    Column(modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = section.ordinal) {
            LibrarySection.entries.forEach { item ->
                Tab(selected = section == item, onClick = { sectionName = item.name }, text = { Text(item.label) })
            }
        }
        stateHolder.SaveableStateProvider(section.name) {
            when (section) {
                LibrarySection.MEMORY -> MemoryScreen(remember { getMemoryViewModel() }, Modifier.fillMaxSize().padding(horizontal = IrminsulSpacing.lg, vertical = IrminsulSpacing.md))
                LibrarySection.KNOWLEDGE -> KnowledgeScreen(remember { getKnowledgeViewModel() }, Modifier.fillMaxSize())
                LibrarySection.DOCUMENTS -> DocumentScreen(
                    remember { getDocumentViewModel() }, Modifier.fillMaxSize(),
                    initialDocumentId = openDocumentId,
                    initialPassageOrdinal = openPassageOrdinal,
                    onInitialDocumentOpened = onSourceOpened
                )
                LibrarySection.VAULT -> VaultScreen(
                    remember { getVaultViewModel() },
                    Modifier.fillMaxSize(),
                    onOpenLibrarySource = onOpenLibrarySource
                )
            }
        }
    }
}



@Composable
private fun Modifier.liquidGlass(shape: androidx.compose.ui.graphics.Shape): Modifier =
    this
        .border(
            width = 1.dp,
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.30f),
                    Color.White.copy(alpha = 0.08f),
                    Color(0xFFC99A7A).copy(alpha = 0.16f)
                )
            ),
            shape = shape
        )

@Composable
private fun ScrollReactiveNavigationDock(
    expanded: Boolean,
    selectedDestination: IrminsulDestination,
    onSelect: (IrminsulDestination) -> Unit
) {
    val dockColor = Color(0xB8171B25)
    val inactiveColor = Color(0xFFE4D7CE)
    val activeColor = Color(0xFF3F2B22)
    val activeFill = Color(0xFFC99A7A)
    Box(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(
            start = IrminsulSpacing.md,
            end = IrminsulSpacing.md,
            bottom = IrminsulSpacing.sm,
            top = IrminsulSpacing.xs
        ),
        contentAlignment = if (expanded) Alignment.BottomCenter else Alignment.BottomEnd
    ) {
        AnimatedContent(
            targetState = expanded,
            transitionSpec = {
                (fadeIn() + slideInVertically { it / 2 }) togetherWith
                    (fadeOut() + slideOutVertically { it / 2 })
            },
            label = "navigation-dock-transition"
        ) { showExpanded ->
            if (showExpanded) {
                Surface(
                    color = Color(0xB8171B25),
                    contentColor = inactiveColor,
                    shape = RoundedCornerShape(40.dp),
                    shadowElevation = 12.dp,
                    modifier = Modifier.widthIn(min = 300.dp, max = 440.dp).fillMaxWidth()
                        .liquidGlass(RoundedCornerShape(40.dp))
                ) {
                    Row(Modifier.padding(5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        DockItem("Home", R.drawable.lucide_ic_house, selectedDestination == IrminsulDestination.HOME, activeFill, activeColor, inactiveColor, Modifier.weight(1f)) {
                            onSelect(IrminsulDestination.HOME)
                        }
                        DockItem("Knowledge", R.drawable.lucide_ic_book_open, selectedDestination == IrminsulDestination.LIBRARY, activeFill, activeColor, inactiveColor, Modifier.weight(1f)) {
                            onSelect(IrminsulDestination.LIBRARY)
                        }
                        DockItem("Workspace", R.drawable.lucide_ic_folder, selectedDestination == IrminsulDestination.PROJECTS, activeFill, activeColor, inactiveColor, Modifier.weight(1f)) {
                            onSelect(IrminsulDestination.PROJECTS)
                        }
                    }
                }
            } else {
                Surface(
                    color = dockColor,
                    contentColor = inactiveColor,
                    shape = RoundedCornerShape(32.dp),
                    shadowElevation = 12.dp,
                    modifier = Modifier.liquidGlass(RoundedCornerShape(32.dp))
                ) {
                    Row(
                        Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        IconButton(onClick = { onSelect(IrminsulDestination.ASSISTANT) }) {
                            Icon(painterResource(R.drawable.lucide_ic_bot), contentDescription = "Open assistant")
                        }
                        Box(Modifier.size(11.dp).clip(CircleShape).background(Color(0xFF8BC6A0)))
                    }
                }
            }
        }
    }
}

@Composable
private fun DockItem(
    label: String,
    iconRes: Int,
    selected: Boolean,
    activeFill: Color,
    activeColor: Color,
    inactiveColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(36.dp),
        color = if (selected) activeFill else Color.Transparent,
        contentColor = if (selected) activeColor else inactiveColor
    ) {
        Column(
            Modifier.padding(horizontal = 7.dp, vertical = 9.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(painterResource(iconRes), contentDescription = null, modifier = Modifier.size(21.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
        }
    }
}

@Composable
fun IrminsulStartupScreen(error: String?) {
    Column(
        Modifier.fillMaxSize().padding(IrminsulSpacing.xl),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Irminsul", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
        Text(error ?: "Preparing your personal AI workspace…", Modifier.padding(top = IrminsulSpacing.sm), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
