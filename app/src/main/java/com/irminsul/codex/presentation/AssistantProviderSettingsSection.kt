package com.irminsul.codex.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.irminsul.codex.domain.assistant.AssistantProviderRegistry
import com.irminsul.codex.presentation.viewmodel.AssistantProviderSettingsViewModel

private val IntegrationAccent = Color(0xFFF4B99C)
private val IntegrationSurface = Color(0xC91B202A)
private val IntegrationBorder = Color.White.copy(alpha = 0.12f)

@Composable
fun AssistantProviderSettingsSection(viewModel: AssistantProviderSettingsViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var apiKey by remember { mutableStateOf("") }
    var consentAccepted by remember { mutableStateOf(false) }
    var providerMenuExpanded by remember { mutableStateOf(false) }
    var modelMenuExpanded by remember { mutableStateOf(false) }
    var showApiKey by remember { mutableStateOf(false) }

    val selectedProvider = AssistantProviderRegistry.get(state.providerId)
    val ready = state.hasApiKey && state.consentGranted && state.model.isNotBlank()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Text(
            "Connect an AI provider to power Irminsul Assistant. Your provider, model, and data-use permission are managed independently.",
            style = MaterialTheme.typography.bodyMedium,
            color = muted
        )

        IntegrationSectionTitle("AI Features")
        IntegrationCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Assistant availability", style = MaterialTheme.typography.titleMedium)
                    Text(
                        when {
                            ready -> "AI is configured and current data-use consent is active."
                            !state.hasApiKey -> "Add and save an API key to configure AI."
                            !state.consentGranted -> "Provider is configured; data-use consent is still required."
                            else -> "Choose and save a model to finish setup."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = muted
                    )
                }
                Text(
                    if (ready) "READY" else "SETUP",
                    color = if (ready) Color(0xFF9AD8B4) else IntegrationAccent,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }

        IntegrationSectionTitle("Provider")
        IntegrationCard {
            Text("AI Provider", style = MaterialTheme.typography.labelLarge, color = muted)
            Box {
                OutlinedButton(
                    onClick = { providerMenuExpanded = true },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.isSaving
                ) {
                    Text(selectedProvider?.displayName ?: "Choose provider", modifier = Modifier.weight(1f))
                    Text("⌄", color = IntegrationAccent)
                }
                DropdownMenu(
                    expanded = providerMenuExpanded,
                    onDismissRequest = { providerMenuExpanded = false }
                ) {
                    state.providers.forEach { provider ->
                        DropdownMenuItem(
                            text = { Text(provider.displayName) },
                            onClick = {
                                providerMenuExpanded = false
                                apiKey = ""
                                showApiKey = false
                                viewModel.selectProvider(provider.id)
                            }
                        )
                    }
                }
            }
            Text(
                "Choose the service that will process Assistant requests. Provider API billing is separate from consumer chat subscriptions.",
                style = MaterialTheme.typography.bodySmall,
                color = muted
            )
        }

        IntegrationSectionTitle("API Configuration")
        IntegrationCard {
            Text(
                "${selectedProvider?.displayName ?: "Provider"} API Key",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                if (state.hasApiKey) "A key is encrypted and saved on this device. Enter a new key only to replace it."
                else "Enter an API key from your provider. Irminsul stores it encrypted on this device.",
                style = MaterialTheme.typography.bodySmall,
                color = muted
            )
            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(if (state.hasApiKey) "New API key (optional)" else "API key") },
                singleLine = true,
                visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                enabled = !state.isSaving
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { showApiKey = !showApiKey },
                    modifier = Modifier.weight(1f),
                    enabled = apiKey.isNotBlank()
                ) { Text(if (showApiKey) "Hide key" else "Show key") }
                Button(
                    onClick = { viewModel.loadModels(apiKey) },
                    modifier = Modifier.weight(1f),
                    enabled = !state.isSaving && !state.isLoadingModels && (apiKey.isNotBlank() || state.hasApiKey)
                ) {
                    Text(if (state.isLoadingModels) "Verifying..." else "Verify key")
                }
            }
            Text(
                "Verification authenticates with the provider's model catalogue. It does not save a newly entered key; use Save settings below after verification.",
                style = MaterialTheme.typography.bodySmall,
                color = muted
            )
        }

        IntegrationSectionTitle("Model")
        IntegrationCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Available Models", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (state.models.isEmpty()) "Verify the API key to retrieve models available to this account."
                        else "${state.models.size} models available for this provider.",
                        style = MaterialTheme.typography.bodySmall,
                        color = muted
                    )
                }
                OutlinedButton(
                    onClick = { viewModel.loadModels(apiKey) },
                    enabled = !state.isSaving && !state.isLoadingModels && (apiKey.isNotBlank() || state.hasApiKey)
                ) {
                    Text(if (state.isLoadingModels) "Loading…" else "↻ Fetch")
                }
            }
            if (state.models.isNotEmpty()) {
                Box {
                    OutlinedButton(
                        onClick = { modelMenuExpanded = true },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !state.isSaving
                    ) {
                        Text(
                            state.models.firstOrNull { it.id == state.model }?.displayName
                                ?: state.model.ifBlank { "Choose a model" },
                            modifier = Modifier.weight(1f)
                        )
                        Text("⌄", color = IntegrationAccent)
                    }
                    DropdownMenu(
                        expanded = modelMenuExpanded,
                        onDismissRequest = { modelMenuExpanded = false }
                    ) {
                        state.models.forEach { model ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(model.displayName)
                                        if (model.displayName != model.id) {
                                            Text(model.id, style = MaterialTheme.typography.labelSmall, color = muted)
                                        }
                                    }
                                },
                                onClick = {
                                    modelMenuExpanded = false
                                    viewModel.updateModel(model.id)
                                }
                            )
                        }
                    }
                }
                TextButton(onClick = { viewModel.updateModel("") }) {
                    Text("Enter model ID manually")
                }
            } else {
                OutlinedTextField(
                    value = state.model,
                    onValueChange = viewModel::updateModel,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Model ID") },
                    placeholder = { Text("Fetch models or enter an ID") },
                    singleLine = true,
                    enabled = !state.isSaving
                )
            }
            TextButton(onClick = viewModel::toggleAdvancedEndpoint) {
                Text(if (state.showAdvancedEndpoint) "Hide advanced endpoint" else "Advanced endpoint settings")
            }
            if (state.showAdvancedEndpoint) {
                OutlinedTextField(
                    value = state.endpoint,
                    onValueChange = viewModel::updateEndpoint,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("HTTPS API endpoint") },
                    singleLine = true,
                    enabled = !state.isSaving
                )
                Text(
                    "Only change this for a compatible proxy or self-hosted provider.",
                    style = MaterialTheme.typography.bodySmall,
                    color = muted
                )
            }
        }

        IntegrationSectionTitle("Permissions & Connection")
        IntegrationCard {
            Text("Data-use permission", style = MaterialTheme.typography.titleMedium)
            Text(
                "When you invoke Assistant, your message and selected context may be sent to the configured provider. API keys are never included in prompt context. The provider applies its own privacy and retention terms.",
                style = MaterialTheme.typography.bodySmall,
                color = muted
            )
            Row(
                modifier = Modifier.fillMaxWidth()
                    .toggleable(
                        value = consentAccepted,
                        enabled = !state.isSaving,
                        role = Role.Checkbox,
                        onValueChange = { consentAccepted = it }
                    )
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(checked = consentAccepted, onCheckedChange = null, enabled = !state.isSaving)
                Text(
                    "I understand and consent to sending relevant Assistant context to this provider.",
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            Button(
                onClick = {
                    viewModel.save(apiKey, consentAccepted)
                    apiKey = ""
                    consentAccepted = false
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !state.isSaving
            ) { Text(if (state.isSaving) "Saving..." else "Save provider, key & consent") }
            if (state.consentGranted) {
                OutlinedButton(
                    onClick = viewModel::revokeConsent,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.isSaving
                ) { Text("Revoke data-use consent") }
            }
            if (state.hasApiKey) {
                OutlinedButton(
                    onClick = viewModel::clearApiKey,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.isSaving
                ) { Text("Clear saved API key") }
            }
            Text(
                "A connection test sends one short request directly to the provider. It does not retrieve local memories, documents, or tools, and may incur API charges (maximum 32 response tokens).",
                style = MaterialTheme.typography.bodySmall,
                color = muted
            )
            OutlinedButton(
                onClick = viewModel::testConnection,
                modifier = Modifier.fillMaxWidth(),
                enabled = !state.isSaving && !state.isLoadingModels && !state.isTestingConnection &&
                    state.consentGranted && state.hasApiKey && state.model.isNotBlank()
            ) {
                Text(if (state.isTestingConnection) "Testing connection..." else "Test provider connection")
            }
            if (state.connectionTestResponse.isNotBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Provider response", style = MaterialTheme.typography.labelMedium, color = muted)
                    Text(state.connectionTestResponse, style = MaterialTheme.typography.bodySmall)
                }
            }
            state.message?.let {
                Text(
                    it,
                    color = if (state.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
private fun IntegrationSectionTitle(title: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            modifier = Modifier.padding(vertical = 2.dp),
            color = IntegrationAccent,
            shape = RoundedCornerShape(4.dp)
        ) {
            Box(Modifier.padding(horizontal = 2.dp, vertical = 10.dp))
        }
        Text(title, style = MaterialTheme.typography.titleMedium, color = IntegrationAccent)
    }
}

@Composable
private fun IntegrationCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, IntegrationBorder),
        colors = CardDefaults.cardColors(containerColor = IntegrationSurface)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}
