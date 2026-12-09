package com.irminsul.codex.presentation

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.graphics.Paint as AndroidPaint
import android.graphics.Typeface
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.irminsul.codex.domain.vault.VaultFile
import com.irminsul.codex.domain.vault.VaultFolderTree
import com.irminsul.codex.domain.vault.VaultGraphSimulation
import com.irminsul.codex.domain.vault.VaultGraphPosition
import com.irminsul.codex.domain.vault.VaultLinkIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.irminsul.codex.presentation.viewmodel.VaultViewModel

@Composable
internal fun VaultScreen(
    viewModel: VaultViewModel,
    modifier: Modifier = Modifier,
    onNavigate: ((IrminsulDestination) -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showCreate by remember { mutableStateOf(false) }
    var noteName by remember { mutableStateOf("") }
    var showBrowser by remember { mutableStateOf(false) }
    var showNavigationMenu by remember { mutableStateOf(false) }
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

    LaunchedEffect(state.vault?.isAvailable, state.files, state.graph, state.isBuildingGraph, state.isLoading, state.isSaving, state.isCreating, state.isMutating, state.selectedNote) {
        if (state.vault?.isAvailable == true && state.graph == null && !state.isBuildingGraph &&
            !state.isLoading && !state.isSaving && !state.isCreating && !state.isMutating && state.selectedNote == null) {
            viewModel.buildGraph()
        }
    }

    val note = state.selectedNote
    BackHandler(enabled = showBrowser && note == null) { showBrowser = false }
    val browser = VaultFolderTree.browse(state.files, state.currentFolderPath, state.folders)
    val visibleAttachments = state.attachments.filter {
        it.relativePath.substringBeforeLast('/', "") == state.currentFolderPath
    }
    if (note != null) {
        var isEditing by remember(note.file.documentId, note.revision) { mutableStateOf(false) }
        var draft by remember(note.file.documentId, note.revision) { mutableStateOf(note.content) }
        var showSource by remember(note.file.documentId, note.revision) { mutableStateOf(false) }
        var showDiscardDialog by remember(note.file.documentId, note.revision) { mutableStateOf(false) }
        var closeAfterDiscard by remember(note.file.documentId, note.revision) { mutableStateOf(false) }
        var showRenameDialog by remember(note.file.documentId, note.revision) { mutableStateOf(false) }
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
                    if (!isEditing && note.file.isWritable && state.vault?.isWritable == true) {
                        TextButton(enabled = !state.isMutating, onClick = { renameValue = note.file.displayName; showRenameDialog = true }) { Text("Rename") }
                        TextButton(enabled = !state.isMutating, onClick = { showDeleteDialog = true }) { Text("Delete") }
                    }
                    if (note.file.isWritable && state.vault?.isWritable == true) {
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
            Text(
                when {
                    isEditing -> "Editing the original Markdown file. Saves check the version you opened."
                    note.file.isWritable && state.vault?.isWritable == true -> "Original Markdown. Use Edit to change this file."
                    else -> "Read-only note. Original Markdown is preserved."
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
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

    if (!showBrowser) {
        Box(modifier.fillMaxSize()) {
            if (state.vault?.isAvailable == true && state.graph != null) {
                VaultGraphCanvas(
                    graph = state.graph!!,
                    modifier = Modifier.fillMaxSize().padding(top = 68.dp, bottom = 54.dp),
                    onOpenNode = viewModel::openNote
                )
            }
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                androidx.compose.foundation.layout.Row(
                    Modifier.fillMaxWidth().padding(horizontal = IrminsulSpacing.md, vertical = IrminsulSpacing.sm),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Irminsul", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Text(
                            state.vault?.displayName ?: "Your knowledge graph",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Box {
                        TextButton(onClick = { showNavigationMenu = true }) { Text("Menu") }
                        androidx.compose.material3.DropdownMenu(
                            expanded = showNavigationMenu,
                            onDismissRequest = { showNavigationMenu = false }
                        ) {
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text("Browse vault") },
                                onClick = { showNavigationMenu = false; showBrowser = true }
                            )
                            if (state.vault?.isAvailable == true && state.vault?.isWritable == true) {
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text("New note") },
                                    onClick = { showNavigationMenu = false; showCreate = true }
                                )
                            }
                            if (onNavigate != null) {
                                listOf(
                                    IrminsulDestination.ASSISTANT,
                                    IrminsulDestination.LIBRARY,
                                    IrminsulDestination.PROJECTS,
                                    IrminsulDestination.AGENTS
                                ).forEach { destination ->
                                    androidx.compose.material3.DropdownMenuItem(
                                        text = { Text(destination.label) },
                                        onClick = {
                                            showNavigationMenu = false
                                            onNavigate(destination)
                                        }
                                    )
                                }
                            }
                            if (onOpenSettings != null) {
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text("Settings") },
                                    onClick = {
                                        showNavigationMenu = false
                                        onOpenSettings()
                                    }
                                )
                            }
                        }
                    }
                }
                when {
                    state.isLoading -> Text("Opening vault…", Modifier.padding(IrminsulSpacing.md),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    state.vault == null -> Column(
                        Modifier.fillMaxSize().padding(IrminsulSpacing.xl),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally
                    ) {
                        Text("Your knowledge starts here", style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold)
                        Text("Connect an existing Markdown folder to see your notes and their links as a graph.",
                            modifier = Modifier.padding(top = IrminsulSpacing.sm),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(onClick = { folderPicker.launch(null) },
                            modifier = Modifier.padding(top = IrminsulSpacing.md)) { Text("Connect vault") }
                    }
                    state.vault?.isAvailable != true -> Column(
                        Modifier.fillMaxSize().padding(IrminsulSpacing.xl),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally
                    ) {
                        Text("Vault unavailable", style = MaterialTheme.typography.titleLarge)
                        Text("Reconnect the selected folder to continue.",
                            modifier = Modifier.padding(top = IrminsulSpacing.xs),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(onClick = { folderPicker.launch(null) },
                            modifier = Modifier.padding(top = IrminsulSpacing.md)) { Text("Reconnect vault") }
                    }
                    state.isBuildingGraph -> Text("Mapping links between notes…",
                        Modifier.padding(IrminsulSpacing.md), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    state.graphError != null -> Text(state.graphError!!,
                        Modifier.padding(IrminsulSpacing.md), color = MaterialTheme.colorScheme.error)
                    state.graph?.nodes?.isEmpty() == true -> Column(
                        Modifier.fillMaxSize().padding(IrminsulSpacing.xl),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally
                    ) {
                        Text("No Markdown notes yet", style = MaterialTheme.typography.titleLarge)
                        Text("Create a note or browse the selected folder.",
                            modifier = Modifier.padding(top = IrminsulSpacing.xs),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(onClick = { showCreate = true },
                            modifier = Modifier.padding(top = IrminsulSpacing.md)) { Text("Create first note") }
                    }
                    else -> {
                        val graph = state.graph
                        if (graph != null) {
                            val coverage = buildString {
                                append("${graph.indexedNoteCount} notes  ·  ${graph.edges.size} links")
                                if (graph.skippedNoteCount > 0) append("  ·  ${graph.skippedNoteCount} skipped")
                                if (graph.unresolvedLinkCount > 0) append("  ·  ${graph.unresolvedLinkCount} unresolved")
                            }
                            Text(
                                coverage,
                                Modifier.padding(IrminsulSpacing.md),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            state.error?.let { Text(it, Modifier.align(androidx.compose.ui.Alignment.BottomCenter)
                .padding(IrminsulSpacing.md), color = MaterialTheme.colorScheme.error) }
        }
    } else {
        LazyColumn(modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(IrminsulSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)) {
            item {
                androidx.compose.foundation.layout.Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Vault", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                        Text("Browse original Markdown files and folders.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { showBrowser = false }) { Text("Graph") }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                        Text(state.vault?.displayName ?: "No vault connected", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(when {
                            state.vault?.isAvailable == true -> if (state.vault?.isWritable == true) "Folder access is available. Original files remain in place." else "Folder is readable, but this provider has not granted write access."
                            state.vault != null -> "Folder access is unavailable. Reconnect the folder to continue."
                            else -> "Choose an existing folder. Irminsul will not move or copy its contents."
                        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)) {
                            Button(onClick = { folderPicker.launch(null) }) { Text(if (state.vault == null) "Choose vault folder" else "Change folder") }
                            if (state.vault?.isAvailable == true) {
                                if (state.vault?.isWritable == true) TextButton(onClick = { showCreate = true }) { Text("New note") }
                                TextButton(onClick = viewModel::refresh) { Text("Refresh") }
                            }
                        }
                    }
                }
            }
            state.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
            state.message?.let { item { Text(it, color = MaterialTheme.colorScheme.primary) } }
    
            if (state.isLoading) item { Text("Reading vault…") }
            else if (state.vault?.isAvailable == true && browser.files.isEmpty() && browser.folders.isEmpty()) item {
                Text(if (state.currentFolderPath.isEmpty()) "No Markdown notes found yet. You can create your first note."
                    else "This folder has no Markdown notes or subfolders.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
    
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                        Text("Search vault", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        OutlinedTextField(value = state.searchQuery, onValueChange = viewModel::updateSearchQuery,
                            modifier = Modifier.fillMaxWidth(), label = { Text("Find notes, tags, headings, or text") }, singleLine = true)
                        Button(enabled = state.searchQuery.isNotBlank() && !state.isSearching,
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
                            if (attachment.sizeBytes == null || attachment.sizeBytes > MAX_ATTACHMENT_OPEN_BYTES) {
                                Text("Opening is disabled because the size is unknown or exceeds 25 MiB.",
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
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
    
    
    }

    if (showCreate) AlertDialog(
        onDismissRequest = { showCreate = false; noteName = "" }, title = { Text("Create Markdown note") },
        text = { OutlinedTextField(value = noteName, onValueChange = { noteName = it }, label = { Text("Note name") }, placeholder = { Text("My note") }, singleLine = true) },
        confirmButton = {
            TextButton(enabled = noteName.isNotBlank() && !state.isCreating,
                onClick = { showCreate = false; viewModel.createNote(noteName); noteName = "" }) {
                Text(if (state.isCreating) "Creating…" else "Create")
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


@Composable
private fun VaultGraphCanvas(
    graph: com.irminsul.codex.domain.vault.VaultGraphIndex,
    modifier: Modifier = Modifier,
    onOpenNode: (VaultFile) -> Unit
) {
    var zoom by remember(graph) { mutableStateOf(0.72f) }
    var pan by remember(graph) { mutableStateOf(Offset.Zero) }
    var positions by remember(graph) { mutableStateOf<Map<String, VaultGraphPosition>>(emptyMap()) }
    val currentPositions = rememberUpdatedState(positions)
    val nodeColor = MaterialTheme.colorScheme.primary
    val edgeColor = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurface

    // Build and advance the graph away from the UI thread. Only the resulting
    // lightweight position snapshot is published to Compose on each frame.
    LaunchedEffect(graph) {
        val simulation = withContext(Dispatchers.Default) { VaultGraphSimulation(graph) }
        positions = withContext(Dispatchers.Default) { simulation.positions() }
        var previousFrameNanos = 0L
        while (true) {
            val frameNanos = withFrameNanos { it }
            val deltaSeconds = if (previousFrameNanos == 0L) {
                1f / 60f
            } else {
                ((frameNanos - previousFrameNanos) / 1_000_000_000f).coerceIn(1f / 120f, 1f / 30f)
            }
            previousFrameNanos = frameNanos
            positions = withContext(Dispatchers.Default) { simulation.step(deltaSeconds) }
        }
    }

    Canvas(
        modifier = modifier
            .semantics {
                contentDescription = "Knowledge graph with ${graph.nodes.size} notes and ${graph.edges.size} links. Use Browse to select notes from a list."
            }
            .pointerInput(graph, zoom, pan) {
                detectTapGestures { tap ->
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val graphPoint = Offset(
                        (tap.x - center.x) / zoom + center.x - pan.x,
                        (tap.y - center.y) / zoom + center.y - pan.y
                    )
                    val pointById = currentPositions.value
                    val nearest = graph.nodes.mapNotNull { file ->
                        val point = pointById[file.documentId] ?: return@mapNotNull null
                        val screenPoint = graphPointOnCanvas(point, size.width.toFloat(), size.height.toFloat())
                        val distance = (screenPoint - graphPoint).getDistance()
                        if (distance <= 26.dp.toPx()) file to distance else null
                    }.minByOrNull { it.second }
                    nearest?.first?.let(onOpenNode)
                }
            }
            .pointerInput(graph) {
                detectTransformGestures { _, delta, scaleChange, _ ->
                    zoom = (zoom * scaleChange).coerceIn(0.42f, 4f)
                    pan += delta / zoom
                }
            }
    ) {
        if (graph.nodes.isEmpty()) return@Canvas
        val points = graph.nodes.associate { file ->
            val normalized = positions[file.documentId]
                ?: com.irminsul.codex.domain.vault.VaultGraphPosition(0.5f, 0.5f)
            file.documentId to graphPointOnCanvas(normalized, size.width, size.height)
        }
        val center = Offset(size.width / 2f, size.height / 2f)
        scale(zoom, pivot = center) {
            translate(pan.x, pan.y) {
                graph.edges.forEach { edge ->
                    val from = points[edge.source.documentId]
                    val to = edge.target?.documentId?.let(points::get)
                    if (from != null && to != null) {
                        drawLine(edgeColor.copy(alpha = 0.72f), from, to, strokeWidth = 1.2.dp.toPx())
                    }
                }
                val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                    color = labelColor.toArgb()
                    textSize = 11.dp.toPx()
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
                }
                graph.nodes.forEach { file ->
                    val point = points[file.documentId] ?: return@forEach
                    val degree = graph.edges.count {
                        it.source.documentId == file.documentId || it.target?.documentId == file.documentId
                    }
                    val radius = (if (degree >= 4) 7.5f else 5.5f).dp.toPx()
                    drawCircle(nodeColor, radius, point)
                    if (zoom >= 1.05f || graph.nodes.size <= 28 || degree >= 3) {
                        val label = file.displayName.removeSuffix(".md").take(22)
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.drawText(label, point.x + radius + 4.dp.toPx(),
                                point.y + 4.dp.toPx(), paint)
                        }
                    }
                }
            }
        }
    }
}

private fun graphPointOnCanvas(point: VaultGraphPosition, width: Float, height: Float): Offset {
    val aspectRatio = width / height.coerceAtLeast(1f)
    val xScale = if (aspectRatio > 1f) 1f / aspectRatio else 1f
    val yScale = if (aspectRatio < 1f) aspectRatio else 1f
    return Offset(
        (0.5f + (point.x - 0.5f) * xScale) * width,
        (0.5f + (point.y - 0.5f) * yScale) * height
    )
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
