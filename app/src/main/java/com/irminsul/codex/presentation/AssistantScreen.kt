package com.irminsul.codex.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.irminsul.codex.domain.assistant.AssistantConversationMessage
import com.irminsul.codex.domain.assistant.AssistantProviderRegistry
import com.irminsul.codex.domain.assistant.StoredAssistantConversation
import com.irminsul.codex.domain.assistant.StoredAssistantMessageState
import com.irminsul.codex.presentation.viewmodel.AssistantChatViewModel
import com.irminsul.codex.presentation.viewmodel.AssistantProviderSettingsViewModel
import com.irminsul.codex.presentation.viewmodel.AssistantProviderSettingsUiState
import kotlinx.coroutines.flow.MutableStateFlow

@Composable
fun AssistantScreen(
    viewModel: AssistantChatViewModel,
    modifier: Modifier = Modifier,
    providerViewModel: AssistantProviderSettingsViewModel? = null,
    onOpenProviderSettings: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val providerStateFlow = providerViewModel?.uiState
        ?: remember { MutableStateFlow<AssistantProviderSettingsUiState?>(null) }
    val providerState by providerStateFlow.collectAsStateWithLifecycle()
    val providerDescriptor = providerState?.let { AssistantProviderRegistry.get(it.providerId) }
    val providerReady = providerState?.isReadyForChat ?: true
    val listState = rememberLazyListState()
    var conversationPendingDeletion by remember { mutableStateOf<StoredAssistantConversation?>(null) }
    var showContextSettings by remember { mutableStateOf(false) }
    var mcpDraftId by remember { mutableStateOf("") }
    var mcpDraftName by remember { mutableStateOf("") }
    var mcpDraftEndpoint by remember { mutableStateOf("") }

    LaunchedEffect(state.messages.size, state.streamingText) {
        if (state.messages.isNotEmpty()) {
            val lastIndex = state.messages.size + if (state.streamingText.isNotBlank() || state.isSending) 0 else -1
            listState.animateScrollToItem(lastIndex.coerceAtLeast(0))
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = IrminsulSpacing.md, vertical = IrminsulSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    when {
                        providerState == null -> "Provider status unavailable"
                        providerReady -> "Connected"
                        else -> "Provider setup required"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = if (providerState != null && providerReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.SemiBold
                )
                if (providerState != null) {
                    Text(
                        "${providerDescriptor?.displayName ?: "Selected provider"} · ${providerState?.model}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            TextButton(onClick = onOpenProviderSettings) { Text("Settings") }
            TextButton(onClick = { showContextSettings = true }) { Text("Context") }
        }
        if (state.isHistoryEnabled && state.conversations.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Chats", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                TextButton(
                    onClick = viewModel::startNewConversation,
                    enabled = !state.isSending && !state.isLoadingHistory
                ) { Text("New chat") }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.conversations, key = { it.id }) { conversation ->
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (conversation.id == state.conversationId) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else MaterialTheme.colorScheme.surfaceContainer
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 8.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = { viewModel.openConversation(conversation.id) },
                                modifier = Modifier.widthIn(max = 180.dp),
                                enabled = !state.isSending && !state.isLoadingHistory
                            ) {
                                Text(conversation.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            TextButton(
                                onClick = { conversationPendingDeletion = conversation },
                                enabled = !state.isSending && !state.isLoadingHistory
                            ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        } else if (state.isHistoryEnabled && state.isLoadingHistory) {
            Text("Loading chats…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (showContextSettings) {
            AlertDialog(
                onDismissRequest = { showContextSettings = false },
                title = { Text("Turn context") },
                text = {
                    Column(
                        modifier = Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "Choose what Irminsul may retrieve and share with your selected provider for this turn. All options are off by default.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = state.coreCapabilitiesEnabled,
                                onCheckedChange = viewModel::setCoreCapabilitiesEnabled,
                                enabled = !state.isUpdatingCapabilities
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Local workspace tools", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "Allow the assistant to read or modify Irminsul memories, projects, knowledge graph, and vault notes. Changes apply to the next tool dispatch.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (state.isUpdatingCapabilities) {
                            Text("Updating capability permissions…", style = MaterialTheme.typography.bodySmall)
                        }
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
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(
                    value = state.includeRelevantLocalMemory,
                    enabled = !state.isSending,
                    role = Role.Checkbox,
                    onValueChange = viewModel::setIncludeRelevantLocalMemory
                )
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = state.includeRelevantLocalMemory,
                onCheckedChange = null,
                enabled = !state.isSending
            )
            Column(modifier = Modifier.weight(1f)) {
                Text("Allow local memory access for this turn", style = MaterialTheme.typography.labelLarge)
                Text(
                    "Shares up to five relevant memories and allows up to three additional searches. Matching content is sent to your selected provider for this turn only.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(
                    value = state.includeRelevantKnowledge,
                    enabled = !state.isSending,
                    role = Role.Checkbox,
                    onValueChange = viewModel::setIncludeRelevantKnowledge
                )
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = state.includeRelevantKnowledge,
                onCheckedChange = null,
                enabled = !state.isSending
            )
            Column(modifier = Modifier.weight(1f)) {
                Text("Allow knowledge graph access for this turn", style = MaterialTheme.typography.labelLarge)
                Text(
                    "Shares up to five matching local knowledge entries and related relationships, with provenance and status labels, with your selected provider for this turn only. This is separate from local memory access.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(
                    value = state.includeRelevantProjects,
                    enabled = !state.isSending,
                    role = Role.Checkbox,
                    onValueChange = viewModel::setIncludeRelevantProjects
                )
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = state.includeRelevantProjects,
                onCheckedChange = null,
                enabled = !state.isSending
            )
            Column(modifier = Modifier.weight(1f)) {
                Text("Allow project and task access for this turn", style = MaterialTheme.typography.labelLarge)
                Text(
                    "Shares up to five matching project and task records, including status and provenance, with your selected provider for this turn only. This is separate from memory and knowledge access.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(
                    value = state.includeRelevantDocuments,
                    enabled = !state.isSending,
                    role = Role.Checkbox,
                    onValueChange = viewModel::setIncludeRelevantDocuments
                )
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = state.includeRelevantDocuments,
                onCheckedChange = null,
                enabled = !state.isSending
            )
            Column(modifier = Modifier.weight(1f)) {
                Text("Allow imported document access for this turn", style = MaterialTheme.typography.labelLarge)
                Text(
                    "Shares up to five relevant passages from your encrypted Library documents with your selected provider for this turn only. This is separate from memory, knowledge, project, and conversation-history access.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(
                    value = state.includeRelevantConversations,
                    enabled = !state.isSending,
                    role = Role.Checkbox,
                    onValueChange = viewModel::setIncludeRelevantConversations
                )
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = state.includeRelevantConversations,
                onCheckedChange = null,
                enabled = !state.isSending
            )
            Column(modifier = Modifier.weight(1f)) {
                Text("Allow conversation history access for this turn", style = MaterialTheme.typography.labelLarge)
                Text(
                    "Searches a bounded page of up to 200 newest stored messages. Only completed user messages are eligible by default; assistant-generated replies remain inferred, while tool activity and pending or failed turns are excluded. Shared with your selected provider for this turn only.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().toggleable(
                value = state.includeRelevantVault,
                enabled = !state.isSending,
                role = Role.Checkbox,
                onValueChange = viewModel::setIncludeRelevantVault
            ).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = state.includeRelevantVault, onCheckedChange = null, enabled = !state.isSending)
            Column(modifier = Modifier.weight(1f)) {
                Text("Allow selected Markdown vault access for this turn", style = MaterialTheme.typography.labelLarge)
                Text(
                    "Searches up to 100 notes and 8 MiB of source text. Shares matching excerpts, relative paths, and source revisions with your selected provider for this turn only. This is separate from imported documents.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showContextSettings = false }) { Text("Done") }
                }
            )
        }

        if (state.messages.isEmpty()) {
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("What can I help you with?", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    if (state.isHistoryEnabled) "Your conversations are encrypted and stored on this device."
                    else "Conversation history is not enabled. This chat stays in memory while the screen is open.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().testTag("assistant-message-list"),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)
            ) {
                itemsIndexed(state.messages, key = { index, _ -> index }) { index, message ->
                    val status = when (state.messageStates.getOrNull(index)) {
                        StoredAssistantMessageState.PENDING -> "Sending"
                        StoredAssistantMessageState.FAILED -> "Turn failed"
                        else -> null
                    }
                    when (message) {
                        is AssistantConversationMessage.User -> MessageCard(
                            label = "You",
                            content = message.text,
                            isUser = true,
                            statusLabel = status
                        )
                        is AssistantConversationMessage.Assistant -> MessageCard(
                            label = if (message.toolCalls.isNotEmpty()) "Tool activity" else "Irminsul",
                            content = message.text.ifBlank {
                                if (message.toolCalls.isNotEmpty()) {
                                    "Requested tool: ${message.toolCalls.joinToString { it.toolId }}"
                                } else {
                                    "The provider returned an unsupported action proposal."
                                }
                            },
                            isUser = false,
                            statusLabel = status
                        )
                        is AssistantConversationMessage.ToolResult -> MessageCard(
                            label = "Tool result",
                            content = message.outcome.message,
                            isUser = false
                        )
                        is AssistantConversationMessage.ToolActivity -> MessageCard(
                            label = "Tool activity",
                            content = message.text,
                            isUser = false
                        )
                    }
                }
                if (state.streamingText.isNotBlank()) {
                    item(key = "assistant-streaming") {
                        MessageCard(
                            label = "Irminsul",
                            content = state.streamingText,
                            isUser = false,
                            statusLabel = "Streaming"
                        )
                    }
                } else if (state.isSending) {
                    item(key = "assistant-thinking") {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(IrminsulSpacing.xs),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator()
                            Text("Thinking…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        state.error?.let { error ->
            Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        OutlinedTextField(
            value = state.draft,
            onValueChange = viewModel::updateDraft,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Message") },
            placeholder = { Text("Ask Irminsul…") },
            enabled = !state.isSending && !state.isLoadingHistory,
            minLines = 1,
            maxLines = 5
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            if (state.isSending) {
                OutlinedButton(onClick = viewModel::cancelSend) {
                    Text("Stop")
                }
            } else {
                Button(
                    onClick = viewModel::send,
                    enabled = providerReady && !state.isLoadingHistory && state.draft.isNotBlank()
                ) {
                    Text(if (!providerReady) "Set up provider" else "Send")
                }
            }
        }
    }

    state.pendingToolConfirmation?.let { pending ->
        AlertDialog(
            onDismissRequest = { viewModel.respondToToolConfirmation(approved = false) },
            title = { Text("Approve assistant action?") },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(pending.toolId, style = MaterialTheme.typography.labelLarge)
                    Text(pending.summary, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "This approval applies only to this exact action. Irminsul will revalidate the current state before execution.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.respondToToolConfirmation(approved = true) }) {
                    Text("Approve once")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.respondToToolConfirmation(approved = false) }) {
                    Text("Deny")
                }
            }
        )
    }

    conversationPendingDeletion?.let { conversation ->
        AlertDialog(
            onDismissRequest = { conversationPendingDeletion = null },
            title = { Text("Delete conversation?") },
            text = { Text("This removes the conversation and its messages from Irminsul on this device. This cannot be undone from the app.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteConversation(conversation.id)
                        conversationPendingDeletion = null
                    }
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { conversationPendingDeletion = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun MessageCard(
    label: String,
    content: String,
    isUser: Boolean,
    statusLabel: String? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Card(
            modifier = Modifier.widthIn(max = 560.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (isUser) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainer
            )
        ) {
            Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .padding(IrminsulSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            Text(content, style = MaterialTheme.typography.bodyMedium)
            statusLabel?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            }
        }
    }
}
