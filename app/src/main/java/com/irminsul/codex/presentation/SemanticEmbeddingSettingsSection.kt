package com.irminsul.codex.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.irminsul.codex.domain.retrieval.EmbeddingSettingsRepository
import com.irminsul.codex.domain.retrieval.SemanticIndexUsage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun SemanticEmbeddingSettingsSection(store: EmbeddingSettingsRepository) {
    val scope = rememberCoroutineScope()
    var endpoint by remember { mutableStateOf("https://api.openai.com/v1") }
    var modelId by remember { mutableStateOf("text-embedding-3-small") }
    var apiKey by remember { mutableStateOf("") }
    var consented by remember { mutableStateOf(false) }
    var hasApiKey by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf<String?>(null) }
    var indexUsage by remember { mutableStateOf(SemanticIndexUsage()) }
    var confirmClearIndex by remember { mutableStateOf(false) }

    LaunchedEffect(store) {
        try {
            val settings = store.load()
            endpoint = settings.endpoint
            modelId = settings.modelId
            consented = settings.consented
            hasApiKey = settings.hasApiKey
            indexUsage = store.semanticIndexUsage()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            status = "Embedding settings could not be loaded."
        } finally {
            busy = false
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        HorizontalDivider()
        Text("Semantic memory (Hybrid Graph RAG)", style = MaterialTheme.typography.titleMedium)
        Text(
            "Optional semantic retrieval creates encrypted local vectors from the source families you explicitly select in an assistant turn. When enabled, selected text is sent to this embedding endpoint. The original records remain in their canonical encrypted stores.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text("Encrypted semantic index: " + formatIndexBytes(indexUsage.encryptedBytes) +
            " · " + indexUsage.activeSnapshots + " active snapshots",
            style = MaterialTheme.typography.bodySmall)
        if (indexUsage.stagedSnapshots > 0) {
            Text(indexUsage.stagedSnapshots.toString() + " staged generation(s) await completion or cleanup.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OutlinedButton(onClick = { confirmClearIndex = true },
            enabled = !busy && indexUsage.encryptedBytes > 0) { Text("Clear semantic index") }
        OutlinedTextField(
            value = endpoint,
            onValueChange = { endpoint = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Embedding API base URL") },
            supportingText = { Text("Example: https://api.openai.com/v1") },
            singleLine = true,
            enabled = !busy
        )
        OutlinedTextField(
            value = modelId,
            onValueChange = { modelId = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Embedding model ID") },
            singleLine = true,
            enabled = !busy
        )
        OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(if (hasApiKey) "Replace API key (leave blank to keep)" else "Embedding API key") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            enabled = !busy
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = consented, onCheckedChange = { consented = it }, enabled = !busy)
            Column(Modifier.weight(1f)) {
                Text("Allow semantic embedding")
                Text(
                    "Only selected sources are indexed. You can revoke this consent at any time.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    busy = true
                    status = null
                    scope.launch {
                        try {
                            val saved = store.save(endpoint, modelId, apiKey, consented)
                            endpoint = saved.endpoint
                            modelId = saved.modelId
                            hasApiKey = saved.hasApiKey
                            indexUsage = store.semanticIndexUsage()
                            apiKey = ""
                            status = if (saved.consented) {
                                "Semantic embedding is enabled for explicitly selected sources."
                            } else {
                                "Settings saved. Semantic embedding is disabled."
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            status = error.message?.take(180) ?: "Embedding settings could not be saved."
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy && endpoint.isNotBlank() && modelId.isNotBlank()
            ) { Text("Save settings") }
            OutlinedButton(
                onClick = {
                    busy = true
                    scope.launch {
                        try {
                            store.revokeConsent()
                            consented = false
                            indexUsage = store.semanticIndexUsage()
                            status = "Semantic embedding consent revoked."
                        } catch (_: Exception) {
                            status = "Consent could not be revoked."
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy && consented
            ) { Text("Revoke consent") }
        }
        if (hasApiKey) {
            OutlinedButton(
                onClick = {
                    busy = true
                    scope.launch {
                        try {
                            store.clearApiKey()
                            hasApiKey = false
                            apiKey = ""
                            consented = false
                            indexUsage = store.semanticIndexUsage()
                            status = "Encrypted embedding API key cleared."
                        } catch (_: Exception) {
                            status = "The embedding API key could not be cleared."
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy
            ) { Text("Clear stored API key") }
        }
        status?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (busy) {
            Text("Loading or saving embedding settings…", style = MaterialTheme.typography.bodySmall)
        }
    }
    if (confirmClearIndex) AlertDialog(
        onDismissRequest = { confirmClearIndex = false },
        title = { Text("Clear semantic index?") },
        text = { Text("This removes only encrypted, rebuildable semantic vectors. Canonical memories, documents, tasks, and vault files are not changed. Vectors may be rebuilt later if consent remains enabled.") },
        confirmButton = {
            TextButton(onClick = {
                confirmClearIndex = false
                busy = true
                scope.launch {
                    try {
                        store.clearSemanticIndex()
                        indexUsage = store.semanticIndexUsage()
                        status = "Encrypted semantic index cleared. Canonical records were not changed."
                    } catch (_: Exception) {
                        status = "Semantic index could not be fully cleared."
                    } finally {
                        busy = false
                    }
                }
            }) { Text("Clear index") }
        },
        dismissButton = { TextButton(onClick = { confirmClearIndex = false }) { Text("Cancel") } }
    )
}


private fun formatIndexBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(java.util.Locale.ROOT, "%.1f KiB", bytes / 1024.0)
    else -> String.format(java.util.Locale.ROOT, "%.1f MiB", bytes / (1024.0 * 1024.0))
}
