package com.irminsul.codex.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.irminsul.codex.presentation.viewmodel.AssistantChatViewModel
import com.irminsul.codex.presentation.viewmodel.AssistantProviderSettingsViewModel
import com.irminsul.codex.presentation.viewmodel.MemoryViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IrminsulScreen(
    assistantProviderSettingsViewModel: AssistantProviderSettingsViewModel,
    memoryViewModel: MemoryViewModel,
    assistantChatViewModel: AssistantChatViewModel
) {
    var selectedDestination by rememberSaveable { mutableStateOf(IrminsulDestination.HOME.name) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    val destination = IrminsulDestination.valueOf(selectedDestination)
    val destinationStateHolder = rememberSaveableStateHolder()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                        Text(if (settingsOpen) "Settings" else "Irminsul")
                        if (!settingsOpen) {
                            Text(
                                "Personal AI system",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    TextButton(
                        onClick = { settingsOpen = !settingsOpen },
                        enabled = true
                    ) {
                        Text(if (settingsOpen) "Close" else "Settings")
                    }
                }
            )
        },
        bottomBar = {
            if (!settingsOpen) {
                NavigationBar {
                    IrminsulDestination.entries.forEach { item ->
                        NavigationBarItem(
                            selected = destination == item,
                            onClick = { selectedDestination = item.name },
                            icon = { Icon(painter = painterResource(item.iconRes), contentDescription = null) },
                            label = { Text(item.label, maxLines = 1) }
                        )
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
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    "AI provider configuration",
                    style = MaterialTheme.typography.titleMedium,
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
                    memoryViewModel = memoryViewModel,
                    assistantChatViewModel = assistantChatViewModel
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
    memoryViewModel: MemoryViewModel,
    assistantChatViewModel: AssistantChatViewModel
) {
    when (destination) {
        IrminsulDestination.ASSISTANT -> AssistantScreen(
            viewModel = assistantChatViewModel,
            modifier = Modifier.fillMaxSize().padding(padding)
        )

        IrminsulDestination.LIBRARY -> LibraryScreen(
            memoryViewModel = memoryViewModel,
            modifier = Modifier.fillMaxSize().padding(padding)
        )

        else -> Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            when (destination) {
                IrminsulDestination.HOME -> {
                    Text(
                        "Your personal knowledge and work, connected.",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    StatusCard(
                        title = "Foundation reset",
                        body = "Irminsul is transitioning to a personal AI system. The previous product has been retired; the new system is being built."
                    )
                    StatusCard(
                        title = "What is being built",
                        body = "Durable memory, connected knowledge, project management, AI assistance, agents, and automations."
                    )
                    TextButton(onClick = onOpenSettings) { Text("Configure AI provider") }
                }

                IrminsulDestination.PROJECTS -> {
                    DestinationHeading("Projects", "Organize goals, tasks, plans, documents, and progress.")
                    StatusCard("Project workspace", "Not implemented yet.")
                }

                IrminsulDestination.AGENTS -> {
                    DestinationHeading("Agents", "Delegate scoped work and manage automations with visible execution history.")
                    StatusCard("Agent workspace", "Not implemented yet. Consequential actions will require explicit approval or a narrow standing authorization.")
                }

                IrminsulDestination.ASSISTANT,
                IrminsulDestination.LIBRARY -> Unit
            }
        }
    }
}

@Composable
private fun LibraryScreen(
    memoryViewModel: MemoryViewModel,
    modifier: Modifier = Modifier
) {
    var selectedSectionName by rememberSaveable {
        mutableStateOf(LibrarySection.MEMORY.name)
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
                        .padding(horizontal = 18.dp, vertical = 16.dp)
                )

                LibrarySection.KNOWLEDGE -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    DestinationHeading(
                        "Knowledge",
                        "Connect people, concepts, projects, files, decisions, and experiences."
                    )
                    StatusCard(
                        "Knowledge graph",
                        "Not implemented yet. Verified facts and AI-inferred relationships will remain distinct."
                    )
                }
            }
        }
    }
}

@Composable
private fun DestinationHeading(title: String, description: String) {
    Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
    Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun StatusCard(title: String, body: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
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
            .padding(horizontal = 24.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally
    ) {
        Text("Irminsul", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
        Text(
            error ?: "Preparing your personal AI workspace…",
            modifier = Modifier.padding(top = 12.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
