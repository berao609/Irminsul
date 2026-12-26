package com.irminsul.codex.presentation

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.irminsul.codex.domain.vault.VaultFile
import com.irminsul.codex.domain.vault.VaultFolderTree
import com.irminsul.codex.domain.vault.VaultLinkIndex
import com.irminsul.codex.domain.vault.VaultVisualAnalysisState
import com.irminsul.codex.domain.vault.DEFAULT_VAULT_VISUAL_ANALYSIS_TASK
import com.irminsul.codex.presentation.viewmodel.VaultViewModel
import com.irminsul.codex.presentation.viewmodel.VaultProviderStatus
import com.irminsul.codex.presentation.viewmodel.VaultIndexFreshness
import com.irminsul.codex.domain.assistant.SavedAnswerCitationStatus

@Composable
fun VaultScreen(
    viewModel: VaultViewModel,
    modifier: Modifier = Modifier,
    onOpenLibrarySource: (String, Int) -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showCreate by remember { mutableStateOf(false) }
    var showCreateFolder by remember { mutableStateOf(false) }
    var folderName by remember { mutableStateOf("") }
    var noteName by remember { mutableStateOf("") }
    var noteContent by remember { mutableStateOf("") }
    var confirmClearOfflineCopies by remember { mutableStateOf(false) }
    var offlineBudgetMb by remember { mutableStateOf("20") }
    var derivedBudgetMb by remember { mutableStateOf("16") }
    LaunchedEffect(state.vault?.treeUri) { if (state.vault != null) viewModel.loadCacheUsage() }
    LaunchedEffect(state.cacheUsage.offlineCacheBudgetBytes) {
        offlineBudgetMb = (state.cacheUsage.offlineCacheBudgetBytes / (1024 * 1024)).toString()
    }
    LaunchedEffect(state.cacheUsage.derivedMetadataBudgetBytes) {
        derivedBudgetMb = (state.cacheUsage.derivedMetadataBudgetBytes / (1024 * 1024)).toString()
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            viewModel.selectVault(uri.toString())
        }
    }

    fun openAttachment(attachment: com.irminsul.codex.domain.vault.VaultAttachment) {
        val size = attachment.sizeBytes ?: return
        if (size < 0 || size > MAX_ATTACHMENT_OPEN_BYTES) return
        val uri = Uri.parse(attachment.contentUri)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, attachment.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            context.startActivity(Intent.createChooser(intent, "Open attachment"))
        } catch (_: android.content.ActivityNotFoundException) {
            android.widget.Toast.makeText(context, "No installed app can open this attachment type.", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    val note = state.selectedNote
    val browser = VaultFolderTree.browse(state.files, state.currentFolderPath, state.folders)
    val visibleAttachments = state.attachments.filter {
        it.relativePath.substringBeforeLast('/', "") == state.currentFolderPath
    }
    val streamedNote = state.streamedNote
    if (streamedNote != null) {
        BackHandler { viewModel.closeNote() }
        LazyColumn(
            modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(IrminsulSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)
        ) {
            item {
                TextButton(onClick = viewModel::closeNote) { Text("Back to vault") }
                Text(streamedNote.file.relativePath, style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold)
                Text("Large note · streamed read-only preview",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("This note is read incrementally and displayed in a lazy list. Editing is disabled to avoid loading the full file into memory.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(streamedNote.linePages) { page ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    page.forEach { line ->
                        when {
                            line.matches(Regex("^#{1,6}\\s+.*")) -> {
                                val level = line.takeWhile { it == '#' }.length
                                Text(line.drop(level).trimStart(), style = when (level) {
                                    1 -> MaterialTheme.typography.headlineSmall
                                    2 -> MaterialTheme.typography.titleLarge
                                    3 -> MaterialTheme.typography.titleMedium
                                    else -> MaterialTheme.typography.titleSmall
                                }, fontWeight = FontWeight.SemiBold)
                            }
                            line.startsWith("- ") || line.startsWith("* ") || line.startsWith("+ ") ->
                                Text("• " + line.drop(2), style = MaterialTheme.typography.bodyMedium)
                            line.startsWith(">") ->
                                Text("│ " + line.removePrefix(">").trim(), style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            line.trim() == "---" || line.trim() == "***" ->
                                Text("────────────────", color = MaterialTheme.colorScheme.outline)
                            else -> Text(line, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            if (streamedNote.isLoading) item {
                Text("Reading note…", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            streamedNote.error?.let { message ->
                item {
                    Text(message, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { viewModel.openNote(streamedNote.file) }) { Text("Retry") }
                }
            }
            if (!streamedNote.isLoading && streamedNote.error == null) item {
                Text("Verified source revision: " + (streamedNote.revision ?: "Unavailable"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            state.message?.let { item { Text(it, color = MaterialTheme.colorScheme.primary) } }
        }
        return
    }
    if (note != null) {
        var isEditing by remember(note.file.documentId, note.revision) { mutableStateOf(false) }
        var draft by remember(note.file.documentId, note.revision) { mutableStateOf(note.content) }
        var showSource by remember(note.file.documentId, note.revision) { mutableStateOf(false) }
        var showDiscardDialog by remember(note.file.documentId, note.revision) { mutableStateOf(false) }
        var closeAfterDiscard by remember(note.file.documentId, note.revision) { mutableStateOf(false) }
        var showRenameDialog by remember(note.file.documentId, note.revision) { mutableStateOf(false) }
        var showMoveDialog by remember(note.file.documentId, note.revision) { mutableStateOf(false) }
        var showDeleteDialog by remember(note.file.documentId, note.revision) { mutableStateOf(false) }
        var renameValue by remember(note.file.documentId, note.revision) {
            mutableStateOf(note.file.displayName)
        }
        BackHandler(enabled = !state.isMutating) {
            closeAfterDiscard = false
            when {
                isEditing && draft != note.content -> showDiscardDialog = true
                isEditing -> isEditing = false
                else -> viewModel.closeNote()
            }
        }
        Column(
            modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(IrminsulSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)
        ) {
            androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(enabled = !state.isMutating, onClick = {
                    if (isEditing && draft != note.content) {
                        closeAfterDiscard = true
                        showDiscardDialog = true
                    } else {
                        viewModel.closeNote()
                    }
                }) { Text("Back to vault") }
                androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                    if (!state.selectedNoteIsOfflineCopy && !isEditing && state.providerStatus == VaultProviderStatus.AVAILABLE && note.file.isWritable && state.vault?.isWritable == true) {
                        TextButton(enabled = !state.isMutating, onClick = { renameValue = note.file.displayName; showRenameDialog = true }) { Text("Rename") }
                        TextButton(enabled = !state.isMutating && !isEditing, onClick = { showMoveDialog = true }) { Text("Move") }
                        TextButton(enabled = !state.isMutating, onClick = { showDeleteDialog = true }) { Text("Delete") }
                    }
                    if (!state.selectedNoteIsOfflineCopy && state.providerStatus == VaultProviderStatus.AVAILABLE && note.file.isWritable && state.vault?.isWritable == true) {
                        TextButton(enabled = !state.isMutating && !state.isSaving, onClick = {
                            if (isEditing && draft != note.content) { closeAfterDiscard = false; showDiscardDialog = true }
                            else {
                                isEditing = !isEditing
                                draft = note.content
                                showSource = false
                            }
                        }) { Text(if (isEditing) "Cancel edit" else "Edit") }
                    }
                }
            }
            Text(note.file.relativePath, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            NoteMetadata(state.selectedDocument, state.linkIndex, if (isEditing || state.isMutating) null else viewModel::openNote)
            if (note.content.lineSequence().take(8).any { it.trim() == "type: assistant-generated-answer" }) {
                Column(
                    Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)
                ) {
                    Text("Saved Assistant answer", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "AI-generated synthesis, not a verified source record. Citation locations are rechecked when this note is reopened.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (state.savedAnswerCitations.isEmpty()) {
                        Text(
                            "No recognized verified-document citations are available in this note.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        state.savedAnswerCitations.forEach { citation ->
                            val title = citation.documentTitle ?: citation.documentId
                            val statusText = when (citation.status) {
                                SavedAnswerCitationStatus.AVAILABLE_BUT_UNVERIFIED ->
                                    "Passage exists now. The source revision at answer-generation time was not captured; verify the original before relying on it."
                                SavedAnswerCitationStatus.DOCUMENT_MISSING ->
                                    "Original Library document is missing. This reference is stale."
                                SavedAnswerCitationStatus.PASSAGE_MISSING ->
                                    "The referenced passage no longer exists in this document. This reference is stale."
                                SavedAnswerCitationStatus.LOOKUP_UNAVAILABLE ->
                                    "Could not check this reference. It is not being treated as valid."
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("$" + "{title} · passage $" + "{citation.passageOrdinal + 1}", style = MaterialTheme.typography.labelLarge)
                                Text(statusText, style = MaterialTheme.typography.bodySmall,
                                    color = if (citation.status == SavedAnswerCitationStatus.AVAILABLE_BUT_UNVERIFIED)
                                        MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
                                if (citation.status == SavedAnswerCitationStatus.AVAILABLE_BUT_UNVERIFIED) {
                                    TextButton(
                                        enabled = !isEditing && !state.isMutating,
                                        onClick = { onOpenLibrarySource(citation.documentId, citation.passageOrdinal) }
                                    ) { Text("Open current source passage") }
                                }
                            }
                        }
                    }
                }
            }
            Text(
                when {
                    state.selectedNoteIsOfflineCopy -> "Encrypted offline copy · read-only · may be out of date. Reconnect the original vault before editing."
                    isEditing -> "Editing the original Markdown file. Saves check the version you opened."
                    note.file.isWritable && state.vault?.isWritable == true -> "Original Markdown. Use Edit to change this file."
                    else -> "Read-only note. Original Markdown is preserved."
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!isEditing) {
                if (state.selectedNoteIsOfflineCopy) {
                    TextButton(onClick = viewModel::removeSelectedOfflineCopy) { Text("Remove encrypted offline copy") }
                } else {
                    TextButton(enabled = state.selectedNoteHasOfflineCopy || state.providerStatus == VaultProviderStatus.AVAILABLE,
                        onClick = if (state.selectedNoteHasOfflineCopy) viewModel::removeSelectedOfflineCopy else viewModel::cacheSelectedNoteOffline) {
                        Text(if (state.selectedNoteHasOfflineCopy) "Remove encrypted offline copy" else "Save encrypted offline copy")
                    }
                }
                Text("Offline copies stay on this device, are encrypted, and are only used for read-only access when the original provider cannot be reached.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (isEditing) {
                androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)) {
                    TextButton(onClick = { showSource = false }) { Text("Preview") }
                    TextButton(onClick = { showSource = true }) { Text("Source") }
                }
                if (showSource) {
                    OutlinedTextField(
                        value = draft, onValueChange = { draft = it }, modifier = Modifier.fillMaxWidth(),
                        label = { Text("Markdown source") }, minLines = 12, maxLines = 30, enabled = !state.isSaving
                    )
                } else {
                    MarkdownPreview(draft)
                    Text("Basic preview. Switch to Source to edit or inspect unsupported Markdown syntax.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)) {
                    Button(enabled = !state.isSaving && !state.isMutating && draft != note.content,
                        onClick = { viewModel.saveNote(draft) }) {
                        Text(if (state.isSaving) "Saving…" else "Save changes")
                    }
                    TextButton(enabled = !state.isSaving && !state.isMutating, onClick = {
                        if (draft != note.content) { closeAfterDiscard = false; showDiscardDialog = true } else isEditing = false
                    }) { Text("Discard") }
                }
                Text("If another app changes this file before saving, Irminsul refuses the save and asks you to reload it.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                MarkdownPreview(note.content)
                Text("Basic Markdown preview. The original source remains unchanged.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            state.error?.let { error ->
                Text(error, color = MaterialTheme.colorScheme.error)
                if (error.contains("changed outside Irminsul", ignoreCase = true)) {
                    TextButton(onClick = viewModel::reloadSelectedNote) { Text("Reload latest version") }
                }
            }
            state.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            if (state.isMutating) Text("Updating note…", style = MaterialTheme.typography.bodySmall)
        }
        if (showDiscardDialog) AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text("Discard unsaved changes?") },
            text = { Text("Your edits have not been saved. Discard them and leave the editor?") },
            confirmButton = { TextButton(onClick = {
                showDiscardDialog = false; draft = note.content; isEditing = false; showSource = false
                if (closeAfterDiscard) viewModel.closeNote()
                closeAfterDiscard = false
            }) { Text("Discard changes") } },
            dismissButton = { TextButton(onClick = { showDiscardDialog = false }) { Text("Keep editing") } }
        )
        if (showRenameDialog) AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Rename note") },
            text = { OutlinedTextField(value = renameValue, onValueChange = { renameValue = it },
                label = { Text("New note name") }, singleLine = true) },
            confirmButton = { TextButton(enabled = renameValue.isNotBlank() && !state.isMutating, onClick = {
                showRenameDialog = false; viewModel.renameSelectedNote(renameValue)
            }) { Text("Rename") } },
            dismissButton = { TextButton(onClick = { showRenameDialog = false }) { Text("Cancel") } }
        )
        if (showMoveDialog) AlertDialog(
            onDismissRequest = { showMoveDialog = false },
            title = { Text("Move note") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                    Text("Choose a destination folder. The original note is moved only if the storage provider explicitly supports it.")
                    TextButton(enabled = !state.isMutating, onClick = {
                        showMoveDialog = false
                        viewModel.moveSelectedNote("")
                    }) { Text("Vault root") }
                    state.folders
                        .filter { it.relativePath != note.file.relativePath.substringBeforeLast('/', "") }
                        .sortedBy { it.relativePath }
                        .forEach { folder ->
                            TextButton(enabled = !state.isMutating, onClick = {
                                showMoveDialog = false
                                viewModel.moveSelectedNote(folder.relativePath)
                            }) { Text(folder.relativePath) }
                        }
                }
            },
            confirmButton = { TextButton(onClick = { showMoveDialog = false }) { Text("Close") } }
        )
        if (showDeleteDialog) AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Delete this note?") },
            text = { Text("Irminsul will ask the selected storage provider to delete ${note.file.relativePath}. The content revision is checked first. This action cannot be undone here.") },
            confirmButton = { TextButton(enabled = !state.isMutating, onClick = {
                showDeleteDialog = false; viewModel.deleteSelectedNote()
            }) { Text("Delete note") } },
            dismissButton = { TextButton(onClick = { showDeleteDialog = false }) { Text("Cancel") } }
        )
        return
    }

    LazyColumn(modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(IrminsulSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)) {
        item {
            Text("Vault", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text("Connect a folder of Markdown notes and browse its original files without importing or moving them.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                    Text(state.vault?.displayName ?: "No vault connected", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(when (state.providerStatus) {
                        VaultProviderStatus.NOT_CONNECTED -> "No folder is connected. Choose an existing folder; Irminsul will not move its contents."
                        VaultProviderStatus.CHECKING -> "Checking the selected storage provider…"
                        VaultProviderStatus.AVAILABLE -> if (state.vault?.isWritable == true) "Provider is responding. Original files remain in place." else "Provider is responding, but write access is not available."
                        VaultProviderStatus.ACCESS_REQUIRED -> "Folder permission is missing. Cached listings may still be shown; reconnect to verify or edit."
                        VaultProviderStatus.UNAVAILABLE -> "Storage provider did not respond. Any visible listing is cached and may be out of date."
                    }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(when (state.indexFreshness) {
                        VaultIndexFreshness.NONE -> "Index: no cached snapshot available."
                        VaultIndexFreshness.STALE -> "Index: cached snapshot · not verified against the provider."
                        VaultIndexFreshness.CURRENT -> "Index: matched to the latest successful provider scan."
                    }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)) {
                        Button(onClick = { folderPicker.launch(null) }) { Text(if (state.vault == null || state.providerStatus == VaultProviderStatus.ACCESS_REQUIRED) "Reconnect folder" else "Change folder") }
                        if (state.vault != null) TextButton(onClick = viewModel::rebuildIndex) { Text("Refresh") }
                        if (state.providerStatus == VaultProviderStatus.AVAILABLE && state.vault?.isWritable == true) {
                            TextButton(onClick = { showCreateFolder = true; folderName = "" }) { Text("New folder") }
                            TextButton(onClick = { noteName = ""; noteContent = ""; showCreate = true }) { Text("Quick note") }
                        }
                    }
                }
            }
        }
        state.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
        state.message?.let { item { Text(it, color = MaterialTheme.colorScheme.primary) } }

        if (state.vault != null) item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                    Text("Cache & offline storage", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("Encrypted, disposable data for this vault only. The selected folder and its original files are never changed by these controls.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Derived metadata: ${formatCacheBytes(state.cacheUsage.derivedMetadataBytes)}")
                    Text(
                        "Last successful metadata snapshot: " + (state.cacheUsage.derivedMetadataCachedAtMillis
                            ?.let(::formatCacheTimestamp) ?: "Not cached"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text("Derived metadata budget: ${formatCacheBytes(state.cacheUsage.derivedMetadataBudgetBytes)}",
                        style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = derivedBudgetMb,
                        onValueChange = { derivedBudgetMb = it.filter(Char::isDigit).take(3) },
                        label = { Text("Derived metadata budget (MiB)") },
                        supportingText = { Text("1–64 MiB. Oversized snapshots are skipped, never used to limit source reads.") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        enabled = !state.isManagingCache
                    )
                    TextButton(
                        enabled = !state.isManagingCache && (derivedBudgetMb.toIntOrNull()?.let { it in 1..64 } == true),
                        onClick = { viewModel.setDerivedCacheBudget(derivedBudgetMb.toInt()) }
                    ) { Text("Apply metadata budget") }
                    Text("Offline copies: ${state.cacheUsage.offlineContentItems} notes · ${formatCacheBytes(state.cacheUsage.offlineContentBytes)}")
                    Text("Offline cache budget: ${formatCacheBytes(state.cacheUsage.offlineCacheBudgetBytes)}",
                        style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = offlineBudgetMb,
                        onValueChange = { offlineBudgetMb = it.filter(Char::isDigit).take(3) },
                        label = { Text("Offline cache budget (MiB)") },
                        supportingText = { Text("1–64 MiB. Oldest saved copies are removed only when needed.") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        enabled = !state.isManagingCache
                    )
                    TextButton(
                        enabled = !state.isManagingCache && (offlineBudgetMb.toIntOrNull()?.let { it in 1..64 } == true),
                        onClick = { viewModel.setOfflineCacheBudget(offlineBudgetMb.toInt()) }
                    ) { Text("Apply offline budget") }
                    androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)) {
                        TextButton(enabled = !state.isManagingCache, onClick = viewModel::clearDerivedCache) { Text("Clear & rebuild metadata") }
                        TextButton(enabled = !state.isManagingCache && state.cacheUsage.offlineContentItems > 0,
                            onClick = { confirmClearOfflineCopies = true }) { Text("Clear offline copies") }
                    }
                    if (state.isManagingCache) Text("Updating cache…", style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        if (state.isLoading) item { Text("Reading vault…") }
        else if (state.isRefreshing) item {
            Text("Checking for external changes…", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        else if (state.providerStatus == VaultProviderStatus.AVAILABLE && browser.files.isEmpty() && browser.folders.isEmpty()) item {
            Text(if (state.currentFolderPath.isEmpty()) "No Markdown notes found yet. You can create your first note."
                else "This folder has no Markdown notes or subfolders.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                    Text("Search vault", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (state.providerStatus != VaultProviderStatus.AVAILABLE) Text("Search needs the live provider. Cached listings do not include note text.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(value = state.searchQuery, onValueChange = viewModel::updateSearchQuery,
                        modifier = Modifier.fillMaxWidth(), label = { Text("Find notes, tags, headings, or text") }, singleLine = true)
                    Button(enabled = state.searchQuery.isNotBlank() && !state.isSearching && state.providerStatus == VaultProviderStatus.AVAILABLE,
                        onClick = { viewModel.searchVault(state.searchQuery) }) {
                        Text(if (state.isSearching) "Searching…" else "Search notes")
                    }
                    state.searchError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    state.searchCoverage?.let { coverage ->
                        Text("Scanned " + coverage.indexedNotes + " notes · " + coverage.skippedNotes + " skipped · " + coverage.scannedBytes + " bytes" +
                            if (coverage.truncated) " · scan limit reached" else "",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (state.searchCoverage != null && state.searchResults.isEmpty()) {
                        Text("No matches in the scanned notes.", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        items(state.searchResults, key = { "search:" + it.file.documentId }) { result ->
            Card(modifier = Modifier.fillMaxWidth().clickable { viewModel.openNote(result.file) },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(result.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(result.file.relativePath, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(result.snippet, style = MaterialTheme.typography.bodySmall)
                    Text("Matched: " + result.matchedFields.joinToString() + " · source revision " + result.sourceRevision.take(12),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        item {
            androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(if (state.currentFolderPath.isEmpty()) "Vault root" else "Vault / " + state.currentFolderPath.replace("/", " / "),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (state.currentFolderPath.isNotEmpty()) TextButton(onClick = viewModel::openParentFolder) { Text("Up") }
            }
        }
        items(browser.folders, key = { "folder:" + it.relativePath }) { folder ->
            Card(modifier = Modifier.fillMaxWidth().clickable { viewModel.openFolder(folder.relativePath) },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().padding(IrminsulSpacing.md),
                    horizontalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)) {
                    Text("📁", style = MaterialTheme.typography.titleMedium)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(folder.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                        Text(folder.relativePath, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        if (visibleAttachments.isNotEmpty()) {
            item {
                Text("Attachments (${visibleAttachments.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("Files stay in the selected storage provider. Opening uses an installed external viewer; Irminsul does not copy or execute them.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(visibleAttachments, key = { "attachment:" + it.documentId }) { attachment ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(attachment.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                        Text(attachment.relativePath + " · " + attachment.mimeType,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(attachment.sizeBytes?.let { "$it bytes" } ?: "Size unavailable",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(
                            enabled = attachment.sizeBytes != null && attachment.sizeBytes in 0..MAX_ATTACHMENT_OPEN_BYTES,
                            onClick = { openAttachment(attachment) }
                        ) { Text("Open with installed app") }
                        if (viewModel.canExtract(attachment)) {
                            TextButton(
                                enabled = state.providerStatus == VaultProviderStatus.AVAILABLE &&
                                    !state.isExtracting &&
                                    (attachment.sizeBytes == null || attachment.sizeBytes <= 32L * 1024 * 1024),
                                onClick = { viewModel.extractAttachment(attachment) }
                            ) { Text(if (state.extractionAttachmentId == attachment.documentId) "Extracting…" else "Analyze locally") }
                            Text("Local extraction only. The original file stays in the selected provider; no AI provider receives it.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (viewModel.canAnalyzeVisually(attachment)) {
                            val isPdf = attachment.mimeType.equals("application/pdf", true) || attachment.displayName.endsWith(".pdf", true)
                            var visualPageSelection by remember(attachment.documentId) { mutableStateOf("1") }
                            if (isPdf) {
                                OutlinedTextField(
                                    value = visualPageSelection,
                                    onValueChange = { visualPageSelection = it.filter { char -> char.isDigit() || char == ',' || char == '-' }.take(12) },
                                    label = { Text("PDF pages or ranges (max 3)") },
                                    supportingText = { Text("Examples: 1-3 or 1,3,5. Only these rendered pages are sent.") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            TextButton(
                                enabled = state.providerStatus == VaultProviderStatus.AVAILABLE &&
                                    !state.isPreparingVisualAnalysis && !state.isRunningVisualAnalysis,
                                onClick = { viewModel.prepareVisualAnalysis(attachment, if (isPdf) visualPageSelection else "1") }
                            ) {
                                Text(
                                    if (state.visualAnalysisAttachmentId == attachment.documentId &&
                                        (state.isPreparingVisualAnalysis || state.isRunningVisualAnalysis)
                                    ) "Preparing visual analysis…" else "Analyze visually with selected model"
                                )
                            }
                            Text(
                                if (isPdf) "Prepares the selected pages locally (maximum 3). Rendered images are sent through OpenRouter only after you review and confirm." else "Prepares this image locally. It is sent through OpenRouter only after you review and confirm.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (attachment.sizeBytes == null || attachment.sizeBytes > MAX_ATTACHMENT_OPEN_BYTES) {
                            Text("Opening is disabled because the size is unknown or exceeds 25 MiB.",
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        if (state.isExtracting) item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                    Text("Analyzing attachment locally…", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("The operation is bounded and cancellable. No source file is changed or uploaded.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = viewModel::cancelExtraction) { Text("Cancel extraction") }
                }
            }
        }
        state.extractionResult?.let { result ->
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                        androidx.compose.foundation.layout.Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Local extraction · " + result.source.displayName,
                                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            TextButton(onClick = viewModel::clearExtraction) { Text("Dismiss") }
                        }
                        Text(result.state.name.replace('_', ' ') + " · " + result.blocks.size + " blocks · " +
                            result.inputBytesRead + " bytes read",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (result.state == com.irminsul.codex.domain.vault.VaultExtractionState.COMPLETE)
                                MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            if (result.source.revision.isNotBlank())
                                "Verified source revision: " + result.source.revision
                            else "Source revision not verified. Do not treat this output as a complete current snapshot.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        result.warnings.forEach { warning ->
                            Text(warning, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (result.format in setOf(
                                com.irminsul.codex.domain.vault.VaultExtractionFormat.PDF,
                                com.irminsul.codex.domain.vault.VaultExtractionFormat.DOCX
                            ) && result.state in setOf(
                                com.irminsul.codex.domain.vault.VaultExtractionState.COMPLETE,
                                com.irminsul.codex.domain.vault.VaultExtractionState.PARTIAL
                            )
                        ) {
                            TextButton(
                                enabled = !state.isSavingExtractionToLibrary,
                                onClick = viewModel::saveExtractionToLibrary
                            ) {
                                Text(if (state.isSavingExtractionToLibrary) "Saving to Library…" else "Save extracted content to Library")
                            }
                            Text(
                                "Saved passages are encrypted locally, retain page labels and extraction status, and become searchable by Assistant.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        result.blocks.take(60).forEach { block ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                val sourceLocation = block.location
                                val location = listOfNotNull(
                                    sourceLocation?.page?.let { "page $it" },
                                    sourceLocation?.lineStart?.let { line ->
                                        if (sourceLocation.lineEnd != null && sourceLocation.lineEnd != line)
                                            "lines $line–${sourceLocation.lineEnd}" else "line $line"
                                    },
                                    sourceLocation?.selector
                                ).joinToString(" · ")
                                Text(
                                    block.type + if (location.isNotBlank()) " · $location" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                val blockMetadata = listOfNotNull(
                                    block.semanticRole,
                                    block.recognitionMethod,
                                    block.readingOrder?.let { "reading order $it" },
                                    block.confidence?.let { "confidence ${(it * 100).toInt()}%" }
                                ).joinToString(" · ")
                                if (blockMetadata.isNotBlank()) {
                                    Text(blockMetadata, style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(block.text, style = MaterialTheme.typography.bodySmall)
                                block.alternateRepresentations.forEach { (kind, value) ->
                                    Text("$kind: $value", style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                block.warnings.forEach { warning ->
                                    Text(warning, style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        if (result.blocks.size > 60) {
                            Text("Showing the first 60 of ${result.blocks.size} extracted blocks. Save to Library stores all eligible passages, not only this preview.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("Derived output only. Original attachment remains unchanged.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        if (state.visualAnalysisJobs.isNotEmpty()) item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(
                    Modifier.fillMaxWidth().padding(IrminsulSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)
                ) {
                    Text("Visual analysis jobs", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    state.visualAnalysisJobs.take(5).forEach { job ->
                        Text(job.sourceDisplayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            job.status.name.replace('_', ' ') + " · " + job.providerId + " / " + job.modelId,
                            style = MaterialTheme.typography.labelMedium,
                            color = when (job.status) {
                                com.irminsul.codex.domain.vault.VaultVisualAnalysisJobStatus.FAILED,
                                com.irminsul.codex.domain.vault.VaultVisualAnalysisJobStatus.OUTCOME_UNKNOWN ->
                                    MaterialTheme.colorScheme.error
                                com.irminsul.codex.domain.vault.VaultVisualAnalysisJobStatus.SUCCEEDED ->
                                    MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        Text(
                            "Pages " + job.selectedPages.joinToString() + " · source revision " + job.sourceRevision.take(24),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        when (job.status) {
                            com.irminsul.codex.domain.vault.VaultVisualAnalysisJobStatus.OUTCOME_UNKNOWN -> Text(
                                "The provider may have processed this request, but the backend cannot confirm the result. Review the original source before you submit a new request. Irminsul will not retry it automatically.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            com.irminsul.codex.domain.vault.VaultVisualAnalysisJobStatus.PENDING,
                            com.irminsul.codex.domain.vault.VaultVisualAnalysisJobStatus.RUNNING,
                            com.irminsul.codex.domain.vault.VaultVisualAnalysisJobStatus.CANCEL_REQUESTED -> Column(
                                verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)
                            ) {
                                Text(
                                    "Last known server status. Irminsul checks this saved job after app restart. It does not submit a duplicate request.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                TextButton(onClick = { viewModel.checkVisualAnalysisJob(job) }) {
                                    Text("Check server status")
                                }
                            }
                            com.irminsul.codex.domain.vault.VaultVisualAnalysisJobStatus.FAILED -> Text(
                                "The backend reported a failure" + (job.errorCode?.let { " (" + it + ")." } ?: "."),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            com.irminsul.codex.domain.vault.VaultVisualAnalysisJobStatus.SUCCEEDED -> TextButton(
                                onClick = { viewModel.checkVisualAnalysisJob(job) }
                            ) { Text("Restore result") }
                            else -> Unit
                        }
                    }
                }
            }
        }

        if (state.isPreparingVisualAnalysis || state.isRunningVisualAnalysis) item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                    Text(
                        if (state.isPreparingVisualAnalysis) "Preparing selected pages locally…" else "Analyzing the confirmed pages with the selected model…",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        if (state.isPreparingVisualAnalysis)
                            "The source is being staged and rendered on this device. No provider receives data during preparation."
                        else
                            "Only the confirmed rendered page images are being sent. The original attachment is not uploaded or changed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(onClick = viewModel::cancelVisualAnalysis) { Text("Cancel") }
                }
            }
        }
        state.visualAnalysisResult?.let { result ->
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                        androidx.compose.foundation.layout.Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Visual analysis · " + result.source.displayName,
                                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            TextButton(onClick = viewModel::clearVisualAnalysisResult) { Text("Dismiss") }
                        }
                        Text(
                            result.state.name.replace('_', ' ') + " · " + result.providerId + " / " +
                                result.modelId + (result.modelVersion?.let { " · $it" } ?: ""),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (result.state == VaultVisualAnalysisState.COMPLETE)
                                MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        result.warnings.forEach { warning ->
                            Text(warning, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        result.blocks.forEach { block ->
                            Text(
                                block.location?.page?.let { "Page $it" } ?: "Visual interpretation",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(block.text, style = MaterialTheme.typography.bodySmall)
                        }
                        Text(
                            "Provider-generated interpretation. Verify important details against the original source; uncertain content may be incomplete.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        items(browser.files, key = { it.documentId }) { file ->
            Card(modifier = Modifier.fillMaxWidth().clickable { viewModel.openNote(file) },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(file.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                    Text(file.relativePath, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text((file.sizeBytes?.toString() ?: "Size unavailable") + " bytes", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }


    state.visualAnalysisPreparation?.let { preparation ->
        AlertDialog(
            onDismissRequest = viewModel::cancelVisualAnalysis,
            title = { Text("Confirm visual analysis") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                    Text("Source: ${preparation.displayName}")
                    Text("Path: ${preparation.sourceRelativePath}")
                    Text("Source revision (SHA-256): ${preparation.sourceRevision.removePrefix("sha256:")}")
                    Text("Pages: ${preparation.pages.joinToString { it.page.toString() }.ifBlank { preparation.page.toString() }}")
                    Text("Destination: ${preparation.providerId} · ${preparation.modelId}")
                    Text("Endpoint: ${preparation.destinationEndpoint}")
                    Text("Payload: ${preparation.pages.size.coerceAtLeast(1)} rendered image(s) · ${preparation.pages.sumOf { it.encodedImageBytes }.takeIf { it > 0 } ?: preparation.encodedImageBytes} bytes total")
                    Text("Task: ${DEFAULT_VAULT_VISUAL_ANALYSIS_TASK}")
                    Text(
                        "Only locally rendered images of the selected pages will be sent; the original PDF or image is not uploaded. If needed, the OpenRouter credential is provisioned over HTTPS to this paired Irminsul backend and stored encrypted there; it is not included in the page-analysis request. Backend operators with access to the service encryption key can access stored credentials. Review the original attachment before confirming if needed. This is a separate, one-time visual-analysis approval; Assistant chat consent does not authorize this upload.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (preparation.warnings.isNotEmpty()) {
                        preparation.warnings.forEach { warning ->
                            Text(warning, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !state.isRunningVisualAnalysis,
                    onClick = viewModel::confirmVisualAnalysis
                ) { Text("Send selected pages to model") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelVisualAnalysis) { Text("Cancel") }
            }
        )
    }

    if (confirmClearOfflineCopies) AlertDialog(
        onDismissRequest = { confirmClearOfflineCopies = false },
        title = { Text("Remove offline copies?") },
        text = { Text("This removes the encrypted read-only copies saved on this device for the selected vault. It does not delete or modify any original files.") },
        confirmButton = { TextButton(onClick = { confirmClearOfflineCopies = false; viewModel.clearOfflineCopies() }) { Text("Remove copies") } },
        dismissButton = { TextButton(onClick = { confirmClearOfflineCopies = false }) { Text("Cancel") } }
    )

    if (showCreateFolder) AlertDialog(
        onDismissRequest = { if (!state.isCreatingFolder) showCreateFolder = false },
        title = { Text("Create folder") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)) {
                Text(
                    if (state.currentFolderPath.isEmpty()) "Create a folder in the vault root."
                    else "Create a folder inside ${state.currentFolderPath}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it },
                    label = { Text("Folder name") },
                    singleLine = true,
                    enabled = !state.isCreatingFolder
                )
            }
        },
        confirmButton = {
            TextButton(enabled = folderName.isNotBlank() && !state.isCreatingFolder, onClick = {
                val name = folderName
                showCreateFolder = false
                viewModel.createFolder(name)
                folderName = ""
            }) { Text(if (state.isCreatingFolder) "Creating…" else "Create folder") }
        },
        dismissButton = {
            TextButton(enabled = !state.isCreatingFolder, onClick = { showCreateFolder = false }) { Text("Cancel") }
        }
    )

    if (showCreate) AlertDialog(
        onDismissRequest = { showCreate = false; noteName = ""; noteContent = "" }, title = { Text("Quick note") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)) {
                Text("Capture freely. You can organize and link this note later.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(value = noteName, onValueChange = { noteName = it }, label = { Text("Title") }, placeholder = { Text("Untitled note") }, singleLine = true)
                OutlinedTextField(value = noteContent, onValueChange = { noteContent = it },
                    modifier = Modifier.fillMaxWidth(), label = { Text("Your notes") },
                    placeholder = { Text("Write anything. It does not need to be organized yet.") },
                    minLines = 8, maxLines = 16)
            }
        },
        confirmButton = {
            TextButton(enabled = noteContent.isNotBlank() && !state.isCreating,
                onClick = {
                    val title = noteName.ifBlank { "Quick note ${System.currentTimeMillis()}" }
                    showCreate = false
                    viewModel.createNote(title, noteContent)
                    noteName = ""; noteContent = ""
                }) {
                Text(if (state.isCreating) "Saving…" else "Save note")
            }
        },
        dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancel") } }
    )
}

@Composable
private fun MarkdownPreview(source: String) {
    val codeLines = mutableListOf<String>()
    var inCodeBlock = false
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        source.lineSequence().forEach { line ->
            if (line.trimStart().startsWith("```")) {
                if (inCodeBlock) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                        Text(codeLines.joinToString("\n"), modifier = Modifier.fillMaxWidth().padding(IrminsulSpacing.md),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    codeLines.clear()
                }
                inCodeBlock = !inCodeBlock
            } else if (inCodeBlock) {
                codeLines += line
            } else {
                val heading = Regex("^(#{1,6})\\s+(.+)$").matchEntire(line)
                when {
                    line.isBlank() -> androidx.compose.foundation.layout.Spacer(Modifier.height(2.dp))
                    heading != null -> {
                        val style = when (heading.groupValues[1].length) {
                            1 -> MaterialTheme.typography.headlineSmall
                            2 -> MaterialTheme.typography.titleLarge
                            3 -> MaterialTheme.typography.titleMedium
                            else -> MaterialTheme.typography.titleSmall
                        }
                        Text(heading.groupValues[2], style = style, fontWeight = FontWeight.SemiBold)
                    }
                    line.startsWith(">") -> Text("│ " + line.removePrefix(">").trim(),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    line.startsWith("- ") || line.startsWith("* ") || line.startsWith("+ ") ->
                        Text("• " + line.drop(2), style = MaterialTheme.typography.bodyMedium)
                    Regex("^\\d+[.)]\\s+").containsMatchIn(line) ->
                        Text(line, style = MaterialTheme.typography.bodyMedium)
                    line.trim() == "---" || line.trim() == "***" ->
                        Text("────────────────", color = MaterialTheme.colorScheme.outline)
                    else -> Text(line, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (inCodeBlock) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Text(codeLines.joinToString("\n"), modifier = Modifier.fillMaxWidth().padding(IrminsulSpacing.md),
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}


private const val MAX_ATTACHMENT_OPEN_BYTES = 25L * 1024 * 1024

@Composable
private fun NoteMetadata(document: com.irminsul.codex.domain.vault.VaultMarkdownDocument?, index: VaultLinkIndex?, onOpenNote: ((VaultFile) -> Unit)?) {
    if (document == null) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(document.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        if (document.aliases.isNotEmpty()) Text("Aliases: " + document.aliases.joinToString(), style = MaterialTheme.typography.bodySmall)
        if (document.tags.isNotEmpty()) Text("Tags: " + document.tags.joinToString { "#" + it }, style = MaterialTheme.typography.bodySmall)
        if (document.headings.isNotEmpty()) Text("Sections: " + document.headings.joinToString(" · "),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (document.attachments.isNotEmpty()) {
            Text("Referenced attachments", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            document.attachments.forEach { attachment ->
                Text(attachment.target, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (document.links.isNotEmpty()) {
            Text("Linked references", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            if (index == null) Text("Resolving links…", style = MaterialTheme.typography.bodySmall)
            index?.links?.forEach { resolved ->
                val label = (resolved.link.label ?: resolved.link.target) +
                    (resolved.link.heading?.let { "#" + it } ?: "")
                if (resolved.target != null && onOpenNote != null) {
                    TextButton(onClick = { onOpenNote(resolved.target) }) {
                        Text("Open " + resolved.target.displayName + " · " + label)
                    }
                } else if (resolved.target != null) {
                    Text("Resolved · " + resolved.target.relativePath + " · " + label,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    val status = if (resolved.isAmbiguous) "Ambiguous · " +
                        resolved.candidates.joinToString { it.relativePath } else "Unresolved"
                    Text(status + " · " + label, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (index != null) {
            Text("Backlinks (" + index.backlinks.size + ")", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            if (index.backlinks.isEmpty()) Text("No backlinks found in the indexed notes.", style = MaterialTheme.typography.bodySmall)
            index.backlinks.forEach { source ->
                if (onOpenNote != null) TextButton(onClick = { onOpenNote(source.source) }) { Text(source.source.relativePath) }
                else Text(source.source.relativePath, style = MaterialTheme.typography.bodySmall)
            }
            Text("Indexed " + index.indexedNoteCount + " notes · " + index.skippedNoteCount + " outside the scan",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}


private fun formatCacheBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kib = bytes / 1024.0
    if (kib < 1024) return String.format(java.util.Locale.ROOT, "%.1f KiB", kib)
    return String.format(java.util.Locale.ROOT, "%.1f MiB", kib / 1024.0)
}


private fun formatCacheTimestamp(timestampMillis: Long): String =
    java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
        .format(java.util.Date(timestampMillis))
