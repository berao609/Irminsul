package com.irminsul.codex.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.irminsul.codex.presentation.viewmodel.AssistantProviderSettingsViewModel

@Composable
fun AssistantProviderSettingsSection(viewModel: AssistantProviderSettingsViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var apiKey by remember { mutableStateOf("") }
    var consentAccepted by remember { mutableStateOf(false) }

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
                "Configure a supported AI provider. The API key is encrypted with Android Keystore and is never included in assistant context.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = state.endpoint,
                onValueChange = viewModel::updateEndpoint,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("HTTPS endpoint") },
                singleLine = true,
                enabled = !state.isSaving
            )
            OutlinedTextField(
                value = state.model,
                onValueChange = viewModel::updateModel,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Model identifier") },
                singleLine = true,
                enabled = !state.isSaving
            )
            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(if (state.hasApiKey) "Replace API key (optional)" else "API key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                enabled = !state.isSaving
            )
            Text(
                if (state.hasApiKey) "An API key is stored securely on this device." else "No provider API key is stored.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                if (state.consentGranted) {
                    "Consent is currently saved for the stored provider endpoint and model. Saving changed settings requires fresh consent."
                } else {
                    "No current data-use consent is saved for this provider."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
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
                Checkbox(
                    checked = consentAccepted,
                    onCheckedChange = null,
                    enabled = !state.isSaving
                )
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
                ) { Text("Clear saved API key") }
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
