package com.irminsul.codex.presentation

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.irminsul.codex.domain.memory.MemoryCategory
import com.irminsul.codex.domain.memory.MemoryRecord
import com.irminsul.codex.presentation.viewmodel.MemoryViewModel
import java.text.DateFormat
import java.util.Date

@Composable
fun MemoryScreen(
    viewModel: MemoryViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var draft by rememberSaveable { mutableStateOf("") }
    var recoveryKey by remember { mutableStateOf("") }
    var pendingExportKey by remember { mutableStateOf<CharArray?>(null) }
    var pendingRestoreKey by remember { mutableStateOf<CharArray?>(null) }
    var isChoosingExportLocation by remember { mutableStateOf(false) }
    var isChoosingRestoreFile by remember { mutableStateOf(false) }

    val createBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        val key = pendingExportKey
        pendingExportKey = null
        isChoosingExportLocation = false
        if (uri == null || key == null) {
            key?.fill('\\u0000')
            viewModel.cancelArchiveExport()
        } else {
            viewModel.exportArchive(uri.toString(), key)
        }
    }

    val openBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        val key = pendingRestoreKey
        pendingRestoreKey = null
        isChoosingRestoreFile = false
        if (uri == null || key == null) {
            key?.fill('\\u0000')
        } else {
            viewModel.restoreArchive(uri.toString(), key)
        }
    }

    LaunchedEffect(state.message) {
        if (state.message == "Memory saved on this device.") draft = ""
    }
    var categoryName by rememberSaveable { mutableStateOf(MemoryCategory.PROFILE.name) }
    var categoryMenuExpanded by rememberSaveable { mutableStateOf(false) }
    var backupExpanded by rememberSaveable { mutableStateOf(false) }
    val category = MemoryCategory.valueOf(categoryName)
    val backupBusy = state.isExportingArchive || state.isRestoringArchive ||
        isChoosingExportLocation || isChoosingRestoreFile
    val visibleRecords = if (state.searchQuery.isBlank()) state.records else state.searchResults.orEmpty()

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = IrminsulSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)
    ) {
        item {
            Text("Capture a memory", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(
                "Saved locally with encrypted content and a record of its source. New entries remain candidates until reviewed.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        item {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("What should Irminsul remember?") },
                minLines = 3,
                maxLines = 6
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                Column {
                    TextButton(onClick = { categoryMenuExpanded = true }) {
                        Text("Category: " + category.name.lowercase().replace('_', ' '))
                    }
                    DropdownMenu(
                        expanded = categoryMenuExpanded,
                        onDismissRequest = { categoryMenuExpanded = false }
                    ) {
                        MemoryCategory.entries.forEach { item ->
                            DropdownMenuItem(
                                text = { Text(item.name.lowercase().replace('_', ' ')) },
                                onClick = {
                                    categoryName = item.name
                                    categoryMenuExpanded = false
                                }
                            )
                        }
                    }
                }
                Button(
                    onClick = { viewModel.capture(draft, category) },
                    enabled = draft.isNotBlank() && !state.isSaving
                ) {
                    Text(if (state.isSaving) "Saving…" else "Save memory")
                }
            }
        }
        state.error?.let { error ->
            item {
                Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
        state.message?.let { message ->
            item {
                Text(message, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = viewModel::search,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Search saved memories") },
                singleLine = true
            )
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    if (state.searchQuery.isBlank()) "Recent memories" else "Search results",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                TextButton(onClick = viewModel::refresh, enabled = !state.isLoading) {
                    Text("Refresh")
                }
            }
        }
        when {
            state.isSearching -> item { Text("Searching your encrypted memories…") }
            state.searchFailed -> item {
                Text("Search is unavailable. Refresh or try again.", color = MaterialTheme.colorScheme.error)
            }
            state.searchResults != null && visibleRecords.isEmpty() -> item {
                Text(
                    "No matching memories in the recent local search window.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            state.isLoading && visibleRecords.isEmpty() -> item { Text("Loading your encrypted memories…") }
            visibleRecords.isEmpty() -> item {
                Text(
                    "No memories yet. Capture a preference, decision, useful fact, or experience above.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            else -> items(visibleRecords, key = { it.id }) { record ->
                MemoryRecordCard(record = record, onClick = { viewModel.selectRecord(record.id) })
            }
        }

        state.selectedRecord?.let { record ->
            item {
                MemoryReviewCard(
                    record = record,
                    isSaving = state.isSaving,
                    onClose = viewModel::closeRecord,
                    onRevise = viewModel::reviseSelected
                )
            }
        }

        item {
            TextButton(onClick = { backupExpanded = !backupExpanded }) {
                Text(if (backupExpanded) "Hide backup tools" else "Backup and restore")
            }
        }
        if (backupExpanded) {
            item {
                BackupSection(
                    recoveryKey = recoveryKey,
                    onRecoveryKeyChange = { recoveryKey = it.take(256) },
                    isBusy = backupBusy,
                    onExport = {
                        val key = recoveryKey.toCharArray()
                        recoveryKey = ""
                        pendingExportKey?.fill('\\u0000')
                        pendingExportKey = key
                        isChoosingExportLocation = true
                        try {
                            createBackupLauncher.launch("irminsul-memory-backup.irmem")
                        } catch (_: Exception) {
                            pendingExportKey?.fill('\\u0000')
                            pendingExportKey = null
                            isChoosingExportLocation = false
                            viewModel.failArchiveExport()
                        }
                    },
                    onImport = {
                        val key = recoveryKey.toCharArray()
                        recoveryKey = ""
                        pendingRestoreKey?.fill('\\u0000')
                        pendingRestoreKey = key
                        isChoosingRestoreFile = true
                        try {
                            openBackupLauncher.launch(arrayOf("application/octet-stream", "application/json"))
                        } catch (_: Exception) {
                            pendingRestoreKey?.fill('\\u0000')
                            pendingRestoreKey = null
                            isChoosingRestoreFile = false
                            viewModel.failArchiveRestore()
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun BackupSection(
    recoveryKey: String,
    onRecoveryKeyChange: (String) -> Unit,
    isBusy: Boolean,
    onExport: () -> Unit,
    onImport: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(IrminsulSpacing.md),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Encrypted backup", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Export all saved memories, sources, and revision history to an encrypted file. The recovery key is not saved by Irminsul.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = recoveryKey,
                onValueChange = onRecoveryKeyChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Backup recovery key") },
                supportingText = { Text("Use 12–256 characters. Keep this key separate from the backup file.") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                singleLine = true
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onExport,
                    enabled = recoveryKey.length in 12..256 && !isBusy
                ) {
                    Text(if (isBusy) "Working…" else "Export backup")
                }
                TextButton(
                    onClick = onImport,
                    enabled = recoveryKey.length in 12..256 && !isBusy
                ) {
                    Text("Restore backup")
                }
            }
            Text(
                "Restore only adds records. If any memory ID already exists, the entire restore is rejected; nothing is overwritten.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MemoryRecordCard(record: MemoryRecord, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    record.category.name.lowercase().replace('_', ' '),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    record.status.name.lowercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(record.content, style = MaterialTheme.typography.bodyLarge, maxLines = 3)
            Text(
                record.revisions.size.toString() + " revision(s) · Updated " + formatTimestamp(record.updatedAtEpochMillis),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MemoryReviewCard(
    record: MemoryRecord,
    isSaving: Boolean,
    onClose: () -> Unit,
    onRevise: (String) -> Unit
) {
    var revisionDraft by rememberSaveable(record.id, record.revisions.last().revision) {
        mutableStateOf(record.content)
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Review memory", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = onClose) { Text("Close") }
            }
            Text(
                "Source: " + record.provenance.sourceType + " · Captured " + formatTimestamp(record.provenance.capturedAtEpochMillis),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text("Revision history", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            record.revisions.asReversed().forEach { revision ->
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        "Revision " + revision.revision + " · " + formatTimestamp(revision.recordedAtEpochMillis),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(revision.content, style = MaterialTheme.typography.bodyMedium)
                }
            }
            OutlinedTextField(
                value = revisionDraft,
                onValueChange = { revisionDraft = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Revise current memory") },
                minLines = 2,
                maxLines = 5
            )
            Button(
                onClick = { onRevise(revisionDraft) },
                enabled = revisionDraft.isNotBlank() && revisionDraft.trim() != record.content && !isSaving
            ) {
                Text(if (isSaving) "Saving…" else "Append revision")
            }
        }
    }
}

private fun formatTimestamp(epochMillis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(epochMillis))
