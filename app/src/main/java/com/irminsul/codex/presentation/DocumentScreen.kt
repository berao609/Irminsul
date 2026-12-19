package com.irminsul.codex.presentation

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.widget.TextView
import androidx.compose.foundation.clickable
import androidx.compose.ui.viewinterop.AndroidView
import io.noties.markwon.Markwon
import io.noties.markwon.ext.latex.JLatexMathPlugin
import io.noties.markwon.inlineparser.MarkwonInlineParserPlugin
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.irminsul.codex.domain.document.DocumentRecord
import com.irminsul.codex.presentation.viewmodel.DocumentViewModel

@Composable
fun DocumentScreen(
    viewModel: DocumentViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var pendingDelete by remember { mutableStateOf<DocumentRecord?>(null) }
    var previewDocumentId by remember { mutableStateOf<String?>(null) }
    val markdownRenderer = remember(context) {
        Markwon.builder(context)
            .usePlugin(MarkwonInlineParserPlugin.create())
            .usePlugin(JLatexMathPlugin.create(16f, JLatexMathPlugin.BuilderConfigure { builder ->
                builder.inlinesEnabled(true)
                builder.errorHandler(JLatexMathPlugin.ErrorHandler { latex, _ -> LatexFallbackDrawable(latex) })
            }))
            .build()
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            viewModel.importDocument(uri.toString())
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = IrminsulSpacing.lg, vertical = IrminsulSpacing.md),
        verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)
    ) {
        item {
            Text("Documents", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(
                "Import plain-text or Markdown files. Content and source metadata are encrypted on this device.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        item {
            Button(
                onClick = { importLauncher.launch(arrayOf("text/plain", "text/markdown", "text/x-markdown")) },
                enabled = !state.isImporting
            ) {
                Text(if (state.isImporting) "Importing…" else "Import document")
            }
        }
        state.error?.let { error ->
            item { Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
        state.message?.let { message ->
            item { Text(message, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
        }
        if (state.isLoading && state.documents.isEmpty()) {
            item { Text("Loading encrypted documents…") }
        } else if (state.documents.isEmpty()) {
            item {
                Text(
                    "No documents imported yet. Your files are copied into encrypted local storage; the originals are not modified.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(state.documents, key = { it.id }) { document ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(IrminsulSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)
                    ) {
                        Text(document.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${document.mediaType} · ${document.passages.size} passages · ${document.originalByteCount / 1024} KiB",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                            if (document.mediaType == "text/markdown") {
                                TextButton(onClick = {
                                    previewDocumentId = if (previewDocumentId == document.id) null else document.id
                                }) { Text(if (previewDocumentId == document.id) "Hide preview" else "Preview") }
                            }
                            TextButton(
                                onClick = { pendingDelete = document },
                                enabled = state.deletingId != document.id
                            ) {
                                Text(if (state.deletingId == document.id) "Deleting…" else "Delete")
                            }
                        }
                        if (previewDocumentId == document.id) {
                            val markdown = reconstructPreviewText(document)
                            AndroidView(
                                modifier = Modifier.fillMaxWidth(),
                                factory = { viewContext ->
                                    TextView(viewContext).apply {
                                        textSize = 15f
                                        setTextColor(android.graphics.Color.WHITE)
                                        setPadding(0, 8, 0, 8)
                                    }
                                },
                                update = { textView ->
                                    markdownRenderer.setMarkdown(textView, markdown)
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { document ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete document?") },
            text = { Text("Delete ${document.title} and its encrypted passages from this device? This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    viewModel.delete(document)
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
            }
        )
    }
}

/** Keeps the original formula visible when the renderer cannot parse a LaTeX expression. */
private class LatexFallbackDrawable(private val formula: String) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 42f
    }
    private val fallbackText = "\$\$" + formula + "\$\$"

    override fun draw(canvas: Canvas) {
        val metrics = paint.fontMetrics
        canvas.drawText(
            fallbackText,
            bounds.left.toFloat() + 8f,
            bounds.bottom.toFloat() - metrics.bottom - 8f,
            paint
        )
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated by Android Drawable API")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getIntrinsicWidth(): Int = (paint.measureText(fallbackText) + 16f).toInt()
    override fun getIntrinsicHeight(): Int = (paint.fontMetrics.bottom - paint.fontMetrics.top + 16f).toInt()
}

/** Passage segmentation overlaps neighboring chunks for retrieval; remove that overlap in previews. */
private fun reconstructPreviewText(document: DocumentRecord): String {
    val result = StringBuilder()
    document.passages.forEach { passage ->
        val previous = result.toString()
        val maximumOverlap = minOf(120, previous.length, passage.text.length)
        val overlap = (maximumOverlap downTo 1).firstOrNull { length ->
            previous.takeLast(length) == passage.text.take(length)
        } ?: 0
        result.append(passage.text.drop(overlap))
    }
    return result.toString()
}
