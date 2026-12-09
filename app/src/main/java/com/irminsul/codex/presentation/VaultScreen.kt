package com.irminsul.codex.presentation

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.irminsul.codex.domain.vault.VaultLinkIndex
import com.irminsul.codex.domain.vault.VaultGraphIndex
import com.irminsul.codex.domain.vault.VaultFile
import com.irminsul.codex.presentation.viewmodel.VaultViewModel
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private enum class VaultPane { NOTES, GRAPH }

@Composable
fun VaultScreen(viewModel: VaultViewModel, modifier: Modifier = Modifier) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showCreate by remember { mutableStateOf(false) }
    var noteName by remember { mutableStateOf("") }
    var selectedPane by rememberSaveable { mutableStateOf(VaultPane.NOTES) }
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
    if (note != null) {
        var isEditing by remember(note.file.documentId, note.revision) { mutableStateOf(false) }
        var draft by remember(note.file.documentId, note.revision) { mutableStateOf(note.content) }
        Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(IrminsulSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)) {
            androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = viewModel::closeNote) { Text("Back to vault") }
                if (note.file.isWritable && state.vault?.isWritable == true) {
                    TextButton(onClick = { isEditing = !isEditing; draft = note.content }) { Text(if (isEditing) "Cancel editing" else "Edit note") }
                }
            }
            Text(note.file.relativePath, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            NoteMetadata(state.selectedDocument, state.linkIndex, viewModel::openNote)
            Text(if (isEditing) "Editing the original Markdown file · Changes are checked against the version you opened"
                else if (note.file.isWritable && state.vault?.isWritable == true) "Original Markdown · Select Edit note to make changes"
                else "Read-only preview · Original Markdown is preserved",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (isEditing) {
                OutlinedTextField(value = draft, onValueChange = { draft = it }, modifier = Modifier.fillMaxWidth(),
                    label = { Text("Markdown") }, minLines = 12, maxLines = 30, enabled = !state.isSaving)
                androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)) {
                    Button(enabled = !state.isSaving && draft != note.content, onClick = { viewModel.saveNote(draft) }) {
                        Text(if (state.isSaving) "Saving…" else "Save changes")
                    }
                    TextButton(enabled = !state.isSaving, onClick = { isEditing = false; draft = note.content }) { Text("Discard") }
                }
                Text("If the file changes in another app before saving, Irminsul refuses the save and asks you to reload it.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else Text(note.content, style = MaterialTheme.typography.bodyMedium)
            state.error?.let { error ->
                Text(error, color = MaterialTheme.colorScheme.error)
                if (error.contains("changed outside Irminsul", ignoreCase = true)) TextButton(onClick = viewModel::reloadSelectedNote) { Text("Reload latest version") }
            }
            state.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        }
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
        if (state.vault?.isAvailable == true) {
            item {
                androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                    FilterChip(selected = selectedPane == VaultPane.NOTES, onClick = { selectedPane = VaultPane.NOTES }, label = { Text("Notes") })
                    FilterChip(selected = selectedPane == VaultPane.GRAPH, onClick = { selectedPane = VaultPane.GRAPH; viewModel.buildGraph() }, label = { Text("Graph") })
                }
            }
        }
        state.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
        state.message?.let { item { Text(it, color = MaterialTheme.colorScheme.primary) } }
        if (state.isLoading) item { Text("Reading vault…") }
        else if (selectedPane == VaultPane.NOTES && state.vault?.isAvailable == true && state.files.isEmpty()) item {
            Text("No Markdown notes found yet. You can create your first note.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        if (selectedPane == VaultPane.GRAPH) {
            item {
                when {
                    state.isBuildingGraph -> Text("Building graph from a bounded read-only scan…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    state.graphError != null -> Text(state.graphError, color = MaterialTheme.colorScheme.error)
                    state.graph == null -> Text("Open Graph to build a view of the connected notes.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    state.graph.nodes.isEmpty() -> Text("No notes could be included in the graph scan.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> {
                        state.graph?.let { graph ->
                            Text("Vault graph", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            VaultGraphCanvas(graph)
                            Text("${graph.indexedNoteCount} notes · ${graph.edges.size} connections · ${graph.unresolvedLinkCount} unresolved or ambiguous links · ${graph.skippedNoteCount} skipped",
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            items(state.graph?.nodes.orEmpty(), key = { "graph:" + it.documentId }) { file ->
                val connections = state.graph?.edges?.count { it.source.documentId == file.documentId || it.target?.documentId == file.documentId } ?: 0
                Card(modifier = Modifier.fillMaxWidth().clickable { viewModel.openNote(file) },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(file.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(file.relativePath + " · " + connections + " connections", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        } else {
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

        if (state.attachments.isNotEmpty()) {
            item {
                Text("Attachments (${state.attachments.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("Files stay in the selected storage provider. Opening uses an installed external viewer; Irminsul does not copy or execute them.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(state.attachments, key = { "attachment:" + it.documentId }) { attachment ->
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
        items(state.files, key = { it.documentId }) { file ->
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
private fun VaultGraphCanvas(graph: VaultGraphIndex, modifier: Modifier = Modifier) {
    val nodeColor = MaterialTheme.colorScheme.primary
    val edgeColor = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier.fillMaxWidth().height(280.dp)) {
        val nodes = graph.nodes
        if (nodes.isEmpty()) return@Canvas
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = minOf(size.width, size.height) * 0.36f
        val positions = nodes.mapIndexed { index, _ ->
            val angle = -PI / 2.0 + (2.0 * PI * index / nodes.size)
            Offset(
                center.x + cos(angle).toFloat() * radius,
                center.y + sin(angle).toFloat() * radius
            )
        }
        val positionById = nodes.mapIndexed { index, file -> file.documentId to index }.toMap()
        graph.edges.forEach { edge ->
            val from = positionById[edge.source.documentId]
            val to = edge.target?.documentId?.let(positionById::get)
            if (from != null && to != null) {
                drawLine(edgeColor, positions[from], positions[to], strokeWidth = 1.5.dp.toPx())
            }
        }
        positions.forEach { position -> drawCircle(nodeColor, radius = 7.dp.toPx(), center = position) }
    }
}

private const val MAX_ATTACHMENT_OPEN_BYTES = 25L * 1024 * 1024

@Composable
private fun NoteMetadata(
    document: com.irminsul.codex.domain.vault.VaultMarkdownDocument?,
    index: VaultLinkIndex?,
    onOpenNote: (VaultFile) -> Unit
) {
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
                val status = when {
                    resolved.target != null -> "Resolved · " + resolved.target.relativePath
                    resolved.isAmbiguous -> "Ambiguous · " + resolved.candidates.joinToString { it.relativePath }
                    else -> "Unresolved"
                }
                val label = status + " · " + (resolved.link.label ?: resolved.link.target) +
                    (resolved.link.heading?.let { "#" + it } ?: "")
                if (resolved.target != null) {
                    TextButton(onClick = { onOpenNote(resolved.target) }) {
                        Text(label, style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (index != null) {
            Text("Backlinks (" + index.backlinks.size + ")", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            if (index.backlinks.isEmpty()) Text("No backlinks found in the indexed notes.", style = MaterialTheme.typography.bodySmall)
            index.backlinks.forEach { backlink ->
                TextButton(onClick = { onOpenNote(backlink.source) }) {
                    Text(backlink.source.relativePath, style = MaterialTheme.typography.bodySmall)
                }
            }
            Text("Indexed " + index.indexedNoteCount + " notes · " + index.skippedNoteCount + " outside the scan",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
