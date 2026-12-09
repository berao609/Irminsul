package com.irminsul.codex.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.irminsul.codex.presentation.viewmodel.AssistantChatViewModel
import com.irminsul.codex.presentation.viewmodel.AssistantProviderSettingsViewModel
import com.irminsul.codex.presentation.viewmodel.MemoryViewModel
import com.irminsul.codex.presentation.viewmodel.DocumentViewModel
import com.irminsul.codex.presentation.viewmodel.KnowledgeViewModel
import com.irminsul.codex.presentation.viewmodel.ProjectViewModel
import com.irminsul.codex.presentation.viewmodel.AgentViewModel
import com.irminsul.codex.presentation.viewmodel.AutomationViewModel
import com.irminsul.codex.presentation.viewmodel.VaultViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IrminsulScreen(
    assistantProviderSettingsViewModel: AssistantProviderSettingsViewModel,
    memoryViewModel: MemoryViewModel,
    assistantChatViewModel: AssistantChatViewModel,
    knowledgeViewModel: KnowledgeViewModel,
    documentViewModel: DocumentViewModel,
    vaultViewModel: VaultViewModel,
    projectViewModel: ProjectViewModel,
    agentViewModel: AgentViewModel,
    automationViewModel: AutomationViewModel
) {
    var selectedDestination by remember { mutableStateOf(IrminsulDestination.HOME.name) }
    var settingsOpen by remember { mutableStateOf(false) }
    val destination = IrminsulDestination.valueOf(selectedDestination)
    val destinationStateHolder = rememberSaveableStateHolder()

    Scaffold(
        bottomBar = {
            if (!settingsOpen) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .height(64.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IrminsulDestination.entries.forEach { item ->
                            NavigationBarItem(
                                selected = destination == item,
                                onClick = { selectedDestination = item.name },
                                icon = {
                                    androidx.compose.material3.Icon(
                                        painter = painterResource(item.iconRes),
                                        contentDescription = null
                                    )
                                },
                                label = { Text(item.label, maxLines = 1) }
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        if (settingsOpen) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(padding)
                    .padding(horizontal = IrminsulSpacing.md, vertical = IrminsulSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.md)
            ) {
                TextButton(onClick = { settingsOpen = false }) { Text("Back") }
                Text(
                    "AI provider configuration",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                AssistantProviderSettingsSection(assistantProviderSettingsViewModel)
            }
        } else {
            destinationStateHolder.SaveableStateProvider(destination.name) {
                DestinationContent(
                    destination = destination,
                    padding = padding,
                    onOpenSettings = { settingsOpen = true },
                    onNavigate = { selectedDestination = it.name },
                    memoryViewModel = memoryViewModel,
                    assistantChatViewModel = assistantChatViewModel,
                    knowledgeViewModel = knowledgeViewModel,
                    documentViewModel = documentViewModel,
                    vaultViewModel = vaultViewModel,
                    projectViewModel = projectViewModel,
                    agentViewModel = agentViewModel,
                    automationViewModel = automationViewModel
                )
            }
        }
    }
}

@Composable
private fun DestinationContent(
    destination: IrminsulDestination,
    padding: PaddingValues,
    onOpenSettings: () -> Unit,
    onNavigate: (IrminsulDestination) -> Unit,
    memoryViewModel: MemoryViewModel,
    assistantChatViewModel: AssistantChatViewModel,
    knowledgeViewModel: KnowledgeViewModel,
    documentViewModel: DocumentViewModel,
    vaultViewModel: VaultViewModel,
    projectViewModel: ProjectViewModel,
    agentViewModel: AgentViewModel,
    automationViewModel: AutomationViewModel
) {
    when (destination) {
        IrminsulDestination.ASSISTANT -> AssistantScreen(
            viewModel = assistantChatViewModel,
            modifier = Modifier.fillMaxSize().padding(padding)
        )

        IrminsulDestination.LIBRARY -> LibraryScreen(
            memoryViewModel = memoryViewModel,
            knowledgeViewModel = knowledgeViewModel,
            documentViewModel = documentViewModel,
            vaultViewModel = vaultViewModel,
            modifier = Modifier.fillMaxSize().padding(padding)
        )

        // ProjectScreen owns a LazyColumn. Keep it out of the vertically scrollable agents container.
        IrminsulDestination.PROJECTS -> ProjectScreen(
            viewModel = projectViewModel,
            modifier = Modifier.fillMaxSize().padding(padding)
        )

        else -> Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = IrminsulSpacing.lg, vertical = IrminsulSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.lg)
        ) {
            when (destination) {
                IrminsulDestination.HOME -> {
                    Column(verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.lg)) {
                        Column(verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                            Text(
                                "Irminsul",
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "Your personal workspace, connected.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(IrminsulSpacing.lg),
                                verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)
                            ) {
                                Text(
                                    "Start with a thought",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    "Ask a question, explore an idea, or work through something with context you choose to share.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Button(onClick = { onNavigate(IrminsulDestination.ASSISTANT) }) {
                                    Text("Open assistant")
                                }
                            }
                        }

                        HomeKnowledgeGraph(viewModel = vaultViewModel)

                        Column(verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                            Text("Your workspace", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Memory, knowledge, projects, and focused agent runs are available in your workspace.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = onOpenSettings) { Text("Configure AI provider") }
                    }
                }

                IrminsulDestination.AGENTS -> AgentScreen(
                    viewModel = agentViewModel,
                    automationViewModel = automationViewModel,
                    modifier = Modifier.fillMaxWidth()
                )

                IrminsulDestination.ASSISTANT,
                IrminsulDestination.LIBRARY,
                IrminsulDestination.PROJECTS -> Unit
            }
        }
    }
}

@Composable
private fun LibraryScreen(
    memoryViewModel: MemoryViewModel,
    knowledgeViewModel: KnowledgeViewModel,
    documentViewModel: DocumentViewModel,
    vaultViewModel: VaultViewModel,
    modifier: Modifier = Modifier
) {
    var selectedSectionName by rememberSaveable {
        mutableStateOf(LibrarySection.VAULT.name)
    }
    val selectedSection = LibrarySection.valueOf(selectedSectionName)
    val sectionStateHolder = rememberSaveableStateHolder()

    Column(modifier = modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = selectedSection.ordinal) {
            LibrarySection.entries.forEach { section ->
                Tab(
                    selected = selectedSection == section,
                    onClick = { selectedSectionName = section.name },
                    text = { Text(section.label) }
                )
            }
        }

        sectionStateHolder.SaveableStateProvider(selectedSection.name) {
            when (selectedSection) {
                LibrarySection.MEMORY -> MemoryScreen(
                    viewModel = memoryViewModel,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = IrminsulSpacing.lg, vertical = IrminsulSpacing.md)
                )

                LibrarySection.KNOWLEDGE -> KnowledgeScreen(
                    viewModel = knowledgeViewModel,
                    modifier = Modifier.fillMaxSize()
                )

                LibrarySection.DOCUMENTS -> DocumentScreen(
                    viewModel = documentViewModel,
                    modifier = Modifier.fillMaxSize()
                )

                LibrarySection.VAULT -> VaultScreen(
                    viewModel = vaultViewModel,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
private fun DestinationHeading(title: String, description: String) {
    Column(verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun StatusCard(title: String, body: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(IrminsulSpacing.md),
            verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun IrminsulStartupScreen(error: String?) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = IrminsulSpacing.xl, vertical = IrminsulSpacing.xl),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally
    ) {
        Text("Irminsul", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
        Text(
            error ?: "Preparing your personal AI workspace…",
            modifier = Modifier.padding(top = IrminsulSpacing.sm),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
