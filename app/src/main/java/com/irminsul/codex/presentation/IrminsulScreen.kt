package com.irminsul.codex.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.irminsul.codex.presentation.viewmodel.AssistantChatViewModel
import com.irminsul.codex.presentation.viewmodel.AssistantProviderSettingsViewModel
import com.irminsul.codex.presentation.viewmodel.MemoryViewModel

private enum class IrminsulDestination(val label: String, val glyph: String) {
    HOME("Home", "⌂"),
    ASSISTANT("Assistant", "✦"),
    MEMORY("Memory", "◈"),
    KNOWLEDGE("Knowledge", "◎"),
    WORKSPACE("Workspace", "▤")
}

@Composable
fun IrminsulScreen(
    assistantProviderSettingsViewModel: AssistantProviderSettingsViewModel,
    memoryViewModel: MemoryViewModel,
    assistantChatViewModel: AssistantChatViewModel
) {
    var selectedDestination by rememberSaveable { mutableStateOf(IrminsulDestination.HOME.name) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    val destination = IrminsulDestination.valueOf(selectedDestination)

    Scaffold(
        bottomBar = {
            if (!settingsOpen) {
                NavigationBar(
                    modifier = Modifier
                        .navigationBarsPadding()
                        .height(64.dp),
                    windowInsets = WindowInsets(0.dp)
                ) {
                    IrminsulDestination.entries.forEach { item ->
                        NavigationBarItem(
                            selected = destination == item,
                            onClick = { selectedDestination = item.name },
                            icon = { Text(item.glyph, fontSize = 18.sp) },
                            label = { Text(item.label, fontSize = 10.sp, maxLines = 1) }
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
                TextButton(onClick = { settingsOpen = false }) { Text("Back") }
                Text(
                    "AI provider configuration",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                AssistantProviderSettingsSection(assistantProviderSettingsViewModel)
            }
        } else {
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

@Composable
private fun DestinationContent(
    destination: IrminsulDestination,
    padding: PaddingValues,
    onOpenSettings: () -> Unit,
    memoryViewModel: MemoryViewModel,
    assistantChatViewModel: AssistantChatViewModel
) {
    if (destination == IrminsulDestination.ASSISTANT) {
        AssistantScreen(
            viewModel = assistantChatViewModel,
            modifier = Modifier.fillMaxSize().padding(padding)
        )
        return
    }

    if (destination == IrminsulDestination.MEMORY) {
        MemoryScreen(
            viewModel = memoryViewModel,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 18.dp, vertical = 16.dp)
        )
        return
    }

    Column(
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
                TextButton(onClick = onOpenSettings) { Text("AI provider settings") }
            }
            IrminsulDestination.ASSISTANT -> Unit
            IrminsulDestination.MEMORY -> Unit
            IrminsulDestination.KNOWLEDGE -> {
                DestinationHeading("Knowledge", "Connect people, concepts, projects, files, decisions, and experiences.")
                StatusCard("Knowledge graph", "Not implemented yet. Verified facts and AI-inferred relationships will remain distinct.")
            }
            IrminsulDestination.WORKSPACE -> {
                DestinationHeading("Workspace", "Manage projects and delegated work from one place.")
                StatusCard("Projects", "Organize goals, tasks, plans, documents, and progress. The project workspace is not implemented yet.")
                StatusCard("Agents and automations", "Delegate scoped work and manage automations with visible execution history. Consequential actions will require explicit approval or a narrow standing authorization. This workspace is not implemented yet.")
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
