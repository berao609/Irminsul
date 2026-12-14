package com.irminsul.codex.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.irminsul.codex.presentation.viewmodel.AssistantChatViewModel

@Composable
fun AssistantMcpServersSettingsScreen(viewModel: AssistantChatViewModel, modifier: Modifier = Modifier) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var mcpDraftId by remember { mutableStateOf("") }
    var mcpDraftName by remember { mutableStateOf("") }
    var mcpDraftEndpoint by remember { mutableStateOf("") }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = IrminsulSpacing.md, vertical = IrminsulSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.md)
    ) {
        Text("MCP servers", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Manage remote MCP endpoints, network grants, and protected credentials. New servers remain disabled until you explicitly grant access. Each external tool call still requires its own confirmation.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text("MCP servers", style = MaterialTheme.typography.titleSmall)
        Text(
            "Add a remote MCP endpoint. Servers stay disabled until you explicitly grant network access and external actions. Every tool call still requires its own confirmation.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = mcpDraftId,
            onValueChange = { mcpDraftId = it.lowercase().take(48) },
            label = { Text("Server ID") },
            singleLine = true,
            enabled = !state.isUpdatingMcpServers,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = mcpDraftName,
            onValueChange = { mcpDraftName = it.take(120) },
            label = { Text("Display name") },
            singleLine = true,
            enabled = !state.isUpdatingMcpServers,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = mcpDraftEndpoint,
            onValueChange = { mcpDraftEndpoint = it.take(2048) },
            label = { Text("HTTPS endpoint") },
            singleLine = true,
            enabled = !state.isUpdatingMcpServers,
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            onClick = {
                viewModel.addMcpServer(mcpDraftId.trim(), mcpDraftName.trim(), mcpDraftEndpoint.trim())
                mcpDraftId = ""
                mcpDraftName = ""
                mcpDraftEndpoint = ""
            },
            enabled = !state.isUpdatingMcpServers &&
                mcpDraftId.isNotBlank() && mcpDraftName.isNotBlank() && mcpDraftEndpoint.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) { Text("Add disabled server") }
        state.mcpServers.forEach { server ->
            var bearerTokenDraft by remember(server.serverId) { mutableStateOf("") }
            Column(modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = server.serverId in state.mcpEnabledServerIds,
                    onCheckedChange = { viewModel.setMcpServerEnabled(server.serverId, it) },
                    enabled = !state.isUpdatingMcpServers
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(server.displayName, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        state.mcpConnectionStates[server.serverId] ?: if (server.serverId in state.mcpEnabledServerIds) "Enabled · not connected" else "Disabled",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        server.endpoint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(
                    onClick = { viewModel.removeMcpServer(server.serverId) },
                    enabled = !state.isUpdatingMcpServers
                ) { Text("Remove", color = MaterialTheme.colorScheme.error) }
            }
            if (server.serverId in state.mcpEnabledServerIds) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = { viewModel.testMcpConnection(server.serverId) },
                        enabled = !state.isUpdatingMcpServers
                    ) { Text("Test / reconnect") }
                    TextButton(
                        onClick = { viewModel.disconnectMcpServer(server.serverId) },
                        enabled = !state.isUpdatingMcpServers
                    ) { Text("Disconnect") }
                }
            }
            OutlinedTextField(
                value = bearerTokenDraft,
                onValueChange = { bearerTokenDraft = it.take(8192) },
                label = { Text(if (server.credentialReference == null) "Bearer token (optional)" else "Replace bearer token") },
                singleLine = true,
                enabled = !state.isUpdatingMcpServers,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = {
                        viewModel.saveMcpCredential(server.serverId, bearerTokenDraft)
                        bearerTokenDraft = ""
                    },
                    enabled = !state.isUpdatingMcpServers && bearerTokenDraft.isNotBlank()
                ) { Text("Save credential securely") }
                if (server.credentialReference != null) {
                    TextButton(
                        onClick = { viewModel.clearMcpCredential(server.serverId) },
                        enabled = !state.isUpdatingMcpServers
                    ) { Text("Clear credential") }
                }
            }
            Text(
                if (server.credentialReference != null) "A protected credential is configured on this device."
                else "No credential is stored. The token is never shown again after saving.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            }
        }

    }
}
