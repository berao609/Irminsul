package com.irminsul.codex.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.irminsul.codex.domain.assistant.AssistantProviderRegistry
import com.irminsul.codex.presentation.viewmodel.AssistantProviderSettingsViewModel

@Composable
fun AssistantProviderSettingsSection(viewModel: AssistantProviderSettingsViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var apiKey by remember { mutableStateOf("") }
    var consentAccepted by remember { mutableStateOf(false) }
    var providerMenuExpanded by remember { mutableStateOf(false) }
    var modelMenuExpanded by remember { mutableStateOf(false) }

    val selectedProvider = AssistantProviderRegistry.get(state.providerId)

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("AI provider", style = MaterialTheme.typography.titleMedium)
            Text(
                "Choose an AI service, then load the models available to your API account. ChatGPT, Claude, and Gemini subscriptions are separate from their API services; Irminsul needs an API key and API billing where applicable.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text("Provider", style = MaterialTheme.typography.labelLarge)
            Box {
                OutlinedButton(
                    onClick = { providerMenuExpanded = true },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.isSaving
                ) {
                    Text(selectedProvider?.displayName ?: "Choose provider")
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
                                viewModel.selectProvider(provider.id)
                            }
                        )
                    }
                }
            }

            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(if (state.hasApiKey) "API key (leave blank to keep saved key)" else "API key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                enabled = !state.isSaving
            )
            Text(
                if (state.hasApiKey) "An API key for this provider is already encrypted on this device." else "Your API key is used only for provider requests and is encrypted when saved.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Button(
                onClick = { viewModel.loadModels(apiKey) },
                modifier = Modifier.fillMaxWidth(),
                enabled = !state.isSaving && !state.isLoadingModels && (apiKey.isNotBlank() || state.hasApiKey)
            ) {
                Text(if (state.isLoadingModels) "Loading models..." else "Load available models")
            }

            Text("Model", style = MaterialTheme.typography.labelLarge)
            if (state.models.isNotEmpty()) {
                Box {
                    OutlinedButton(
                        onClick = { modelMenuExpanded = true },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !state.isSaving
                    ) {
                        Text(state.models.firstOrNull { it.id == state.model }?.displayName ?: state.model.ifBlank { "Choose a model" })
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
                                            Text(model.id, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    Text("Clear selection to enter a model ID manually")
                }
            }
            if (state.models.isEmpty() || state.model.isBlank()) {
                OutlinedTextField(
                    value = state.model,
                    onValueChange = viewModel::updateModel,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Model ID") },
                    placeholder = { Text("Load models above, or enter a model ID") },
                    singleLine = true,
                    enabled = !state.isSaving
                )
            }

            TextButton(onClick = viewModel::toggleAdvancedEndpoint) {
                Text(if (state.showAdvancedEndpoint) "Hide advanced endpoint" else "Advanced: custom endpoint")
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
                    "Standard providers use their built-in endpoint. Change this only for a compatible proxy or self-hosted service.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Text(
                if (state.consentGranted) {
                    "Consent is saved for the stored provider, endpoint, and model. Changing these settings requires fresh consent."
                } else {
                    "No current data-use consent is saved for this provider."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "Connection test sends one short prompt directly to the selected provider. It does not use local memories, documents, tools, or save a chat. The provider may charge for this API request; the test limits the response to 32 tokens.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = viewModel::testConnection,
                modifier = Modifier.fillMaxWidth(),
                enabled = !state.isSaving && !state.isLoadingModels && !state.isTestingConnection &&
                    state.consentGranted && state.hasApiKey && state.model.isNotBlank()
            ) {
                Text(if (state.isTestingConnection) "Testing provider connection..." else "Test provider connection")
            }
            Text("Before enabling AI, review what leaves this device:", style = MaterialTheme.typography.labelLarge)
            Text(
                "When you invoke the assistant, your message and selected context may be sent to the configured provider for processing. Irminsul must send only the information required for the active request.",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                "The provider processes this data under its own privacy policy and retention terms. Irminsul does not control provider-side processing or retention. API keys and other credentials are never included in prompt context.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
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
                    "I understand and consent to sending the relevant assistant context to this provider when I invoke AI.",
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
            ) { Text(if (state.isSaving) "Saving..." else "Save provider and consent") }
            if (state.consentGranted) {
                OutlinedButton(
                    onClick = viewModel::revokeConsent,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.isSaving
                ) { Text("Revoke AI data-use consent") }
            }
            if (state.hasApiKey) {
                OutlinedButton(
                    onClick = viewModel::clearApiKey,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.isSaving
                ) { Text("Clear saved API key for this provider") }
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
