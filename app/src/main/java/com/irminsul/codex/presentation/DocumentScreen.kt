package com.irminsul.codex.presentation

import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.content.Intent
import android.net.Uri
import android.text.SpannableStringBuilder
import android.text.Spanned
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.widget.TextView
import androidx.compose.ui.viewinterop.AndroidView
import io.noties.markwon.Markwon
import io.noties.markwon.core.CorePlugin
import io.ratex.RaTeXSpan
import kotlinx.coroutines.CancellationException
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.irminsul.codex.domain.document.DocumentRecord
import com.irminsul.codex.presentation.viewmodel.DocumentViewModel
import com.irminsul.codex.presentation.viewmodel.MAX_LIBRARY_ASSISTANT_SELECTIONS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

@Composable
fun DocumentScreen(
    viewModel: DocumentViewModel,
    modifier: Modifier = Modifier,
    initialDocumentId: String? = null,
    initialPassageOrdinal: Int? = null,
    onInitialDocumentOpened: (String) -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var pendingDelete by remember { mutableStateOf<DocumentRecord?>(null) }
    var previewDocumentId by remember { mutableStateOf<String?>(null) }
    var unavailableInitialMessage by remember { mutableStateOf<String?>(null) }
    var openOriginalError by remember { mutableStateOf<String?>(null) }
    var highlightedPassageOrdinal by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(initialDocumentId, initialPassageOrdinal) {
        val requestedId = initialDocumentId ?: return@LaunchedEffect
        viewModel.refresh()
        viewModel.uiState.first { it.isLoading }
        val loadedState = viewModel.uiState.first { !it.isLoading }
        val requestedDocument = loadedState.documents.firstOrNull { it.id == requestedId }
        if (requestedDocument != null) {
            previewDocumentId = requestedId
            highlightedPassageOrdinal = initialPassageOrdinal?.takeIf { ordinal ->
                requestedDocument.passages.any { it.ordinal == ordinal }
            }
            unavailableInitialMessage = if (initialPassageOrdinal != null && highlightedPassageOrdinal == null) {
                "The cited passage is not present in the current extracted record. The document is available, but this passage cannot be highlighted."
            } else null
        } else {
            unavailableInitialMessage = "This cited Library document is no longer available. Refresh the Library or check whether it was deleted."
        }
        onInitialDocumentOpened(requestedId)
    }
    val markdownRenderer = remember(context) {
        Markwon.builder(context).usePlugin(CorePlugin.create()).build()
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
            Text("Imported documents", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(
                "Import text and Markdown, or extract PDF, DOCX, and printed text from images locally into searchable Library documents.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                Button(
                    onClick = { importLauncher.launch(arrayOf(
                        "text/plain",
                        "text/markdown",
                        "text/x-markdown",
                        "application/pdf",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                        "image/png",
                        "image/jpeg",
                        "image/webp",
                        "image/bmp",
                        "image/gif"
                    )) },
                    enabled = !state.isImporting
                ) {
                    Text(if (state.isImporting) "Importing…" else "Import document")
                }
                TextButton(
                    onClick = viewModel::refresh,
                    enabled = !state.isLoading && !state.isImporting
                ) {
                    Text(if (state.isLoading) "Refreshing…" else "Refresh")
                }
            }
        }
        state.error?.let { error ->
            item { Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
        unavailableInitialMessage?.let { message ->
            item {
                Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
        openOriginalError?.let { message ->
            item {
                Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
        state.message?.let { message ->
            item { Text(message, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
        }
        if (state.isLoading && state.documents.isEmpty()) {
            item { Text("Loading encrypted documents…") }
        } else if (state.isLoading) {
            item { Text("Refreshing imported documents…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (state.documents.isNotEmpty()) {
            item {
                Text(
                    "Assistant sources · ${state.selectedDocumentIds.size}/$MAX_LIBRARY_ASSISTANT_SELECTIONS selected",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (state.documents.isEmpty() && !state.isLoading) {
            item {
                Text(
                    "No documents imported yet. Your files are copied into encrypted local storage; the originals are not modified.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else if (state.documents.isNotEmpty()) {
            items(state.documents, key = { it.id }) { document ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(IrminsulSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)
                    ) {
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Checkbox(checked = document.id in state.selectedDocumentIds,
                                onCheckedChange = { viewModel.setSelected(document.id, it) },
                                enabled = !state.isLoading && state.deletingId != document.id)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(document.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(if (document.id in state.selectedDocumentIds) "Selected for Assistant" else "Not shared with Assistant",
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Text(
                            "${document.mediaType} · ${document.passages.size} passages · ${document.originalByteCount / 1024} KiB",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        document.extractionState?.let { extractionState ->
                            Text(
                                "Extraction ${extractionState.lowercase()} · ${document.extractionHandler ?: "local handler"} ${document.extractionVersion.orEmpty()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (extractionState == "COMPLETE") MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                if (document.sourceRevision != null) "Source revision verified"
                                else "Source revision unverified",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                            TextButton(onClick = {
                                previewDocumentId = if (previewDocumentId == document.id) null else document.id
                            }) { Text(if (previewDocumentId == document.id) "Hide preview" else "Preview") }
                            TextButton(onClick = {
                                openOriginalError = null
                                val original = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(Uri.parse(document.sourceUri), document.mediaType)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                try {
                                    context.startActivity(Intent.createChooser(original, "Open original document"))
                                } catch (_: ActivityNotFoundException) {
                                    openOriginalError = "No installed app can open this original document. Its extracted Library copy is still available."
                                } catch (_: SecurityException) {
                                    openOriginalError = "Android could not grant access to the original file. Its extracted Library copy is still available."
                                }
                            }) { Text("Open original") }
                            TextButton(
                                onClick = { pendingDelete = document },
                                enabled = state.deletingId != document.id
                            ) {
                                Text(if (state.deletingId == document.id) "Deleting…" else "Delete")
                            }
                        }
                        Text(
                            "Imported " + java.text.DateFormat.getDateTimeInstance().format(
                                java.util.Date(document.importedAtEpochMillis)
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (previewDocumentId == document.id) {
                            val sourceText = reconstructPreviewText(document)
                            val citedPassage = document.passages.firstOrNull { it.ordinal == highlightedPassageOrdinal }
                            if (document.mediaType == "application/pdf") {
                                OriginalPdfPagePreview(sourceUri = document.sourceUri, initialPage = citedPassage?.page ?: 1)
                            }
                            if (document.mediaType.startsWith("image/")) {
                                OriginalImageRegionPreview(
                                    sourceUri = document.sourceUri,
                                    sourceSelector = citedPassage?.sourceSelector
                                )
                            }
                            if (citedPassage != null) {
                                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                                    Column(Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                                        Text(
                                            listOfNotNull("Cited passage", citedPassage.page?.let { page -> "Page " + page }, "Passage " + (citedPassage.ordinal + 1)).joinToString(" · "),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        citedPassage.sourceSelector?.let { selector ->
                                            Text(
                                                "Source location · " + selector,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                        }
                                        Text(citedPassage.text, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                        citedPassage.latex?.let { latex -> Text("LaTeX: " + latex, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer) }
                                    }
                                }
                            }
                            if (document.mediaType == "text/markdown") {
                                MarkdownPreview(markdownRenderer = markdownRenderer, markdown = sourceText)
                            } else if (document.extractionState != null) {
                                Column(verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)) {
                                    document.extractionWarnings.forEach { warning ->
                                        Text("Extraction warning: " + warning,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    document.passages.forEach { passage ->
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                listOfNotNull(
                                                    passage.page?.let { "Page $it" },
                                                    passage.semanticRole
                                                ).joinToString(" · ").ifBlank { "Extracted passage ${passage.ordinal + 1}" } +
                                                    passage.sourceSelector?.let { " · " + it }.orEmpty(),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            passage.recognitionConfidence?.let { confidence ->
                                                Text(
                                                    "OCR engine confidence estimate: ${(confidence * 100).toInt()}% · not a correctness guarantee",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Text(passage.text, style = MaterialTheme.typography.bodyMedium)
                                            if (document.mediaType.startsWith("image/") && passage.sourceSelector != null) {
                                                TextButton(onClick = { highlightedPassageOrdinal = passage.ordinal }) {
                                                    Text(if (highlightedPassageOrdinal == passage.ordinal) "Showing source region" else "Show source region")
                                                }
                                            }
                                            passage.latex?.let { latex ->
                                                Text("LaTeX: " + latex, style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    }
                                }
                            } else {
                                Text(
                                    sourceText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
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


@Composable
private fun OriginalPdfPagePreview(sourceUri: String, initialPage: Int) {
    val contentResolver = LocalContext.current.contentResolver
    var pageNumber by remember(sourceUri, initialPage) {
        mutableStateOf(initialPage.coerceAtLeast(1))
    }
    val rendered by produceState<PdfPageRenderResult>(
        initialValue = PdfPageRenderResult(),
        key1 = sourceUri,
        key2 = pageNumber
    ) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val descriptor = contentResolver.openFileDescriptor(Uri.parse(sourceUri), "r")
                    ?: error("The original PDF is no longer accessible.")
                descriptor.use { file ->
                    PdfRenderer(file).use { renderer ->
                        require(renderer.pageCount > 0) { "The original PDF has no pages." }
                        require(pageNumber in 1..renderer.pageCount) {
                            "The cited page $pageNumber is outside this PDF's ${renderer.pageCount} pages."
                        }
                        renderer.openPage(pageNumber - 1).use { page ->
                            val scale = minOf(1f, 1600f / page.width, 2200f / page.height)
                            val bitmap = Bitmap.createBitmap(
                                (page.width * scale).toInt().coerceAtLeast(1),
                                (page.height * scale).toInt().coerceAtLeast(1),
                                Bitmap.Config.ARGB_8888
                            )
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            PdfPageRenderResult(bitmap = bitmap, pageCount = renderer.pageCount)
                        }
                    }
                }
            }.getOrElse { failure ->
                if (failure is CancellationException) throw failure
                PdfPageRenderResult(error = failure.message ?: "The original PDF page could not be rendered.")
            }
        }
    }
    val renderedBitmap = rendered.bitmap
    val renderError = rendered.error
    DisposableEffect(renderedBitmap) {
        onDispose { renderedBitmap?.recycle() }
    }
    Column(verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
        Text("Original PDF", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        if (renderedBitmap != null) {
            Text("Page $pageNumber of ${rendered.pageCount}", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Image(
                bitmap = renderedBitmap.asImageBitmap(),
                contentDescription = "Original PDF page $pageNumber",
                modifier = Modifier.fillMaxWidth().heightIn(max = 640.dp)
            )
        } else if (renderError != null) {
            Text(renderError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            Text("The extracted Library passages remain available below.", color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall)
        } else {
            Text("Rendering original page $pageNumber…", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (rendered.pageCount > 1) {
            Row(horizontalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                TextButton(onClick = { pageNumber = (pageNumber - 1).coerceAtLeast(1) }, enabled = pageNumber > 1) {
                    Text("Previous page")
                }
                TextButton(onClick = { pageNumber = (pageNumber + 1).coerceAtMost(rendered.pageCount) },
                    enabled = pageNumber < rendered.pageCount) {
                    Text("Next page")
                }
            }
        }
    }
}

private data class PdfPageRenderResult(
    val bitmap: Bitmap? = null,
    val pageCount: Int = 0,
    val error: String? = null
)

private data class ImageRegionRenderResult(
    val bitmap: Bitmap? = null,
    val error: String? = null
)

internal data class OcrImageRegion(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val width: Int,
    val height: Int
) {
    companion object {
        private val pattern = Regex("""^region:rendered-pixel:(\d+),(\d+),(\d+),(\d+)@(\d+)x(\d+)$""")

        fun parse(selector: String?): OcrImageRegion? {
            val match = selector?.let(pattern::matchEntire) ?: return null
            val values = match.groupValues.drop(1).map { it.toIntOrNull() ?: return null }
            val left = values[0]
            val top = values[1]
            val right = values[2]
            val bottom = values[3]
            val width = values[4]
            val height = values[5]
            if (width <= 0 || height <= 0 || left < 0 || top < 0 ||
                right <= left || bottom <= top || right > width || bottom > height
            ) return null
            return OcrImageRegion(left, top, right, bottom, width, height)
        }
    }
}

@Composable
private fun OriginalImageRegionPreview(sourceUri: String, sourceSelector: String?) {
    val contentResolver = LocalContext.current.contentResolver
    val region = remember(sourceSelector) { OcrImageRegion.parse(sourceSelector) }
    val rendered by produceState<ImageRegionRenderResult>(
        initialValue = ImageRegionRenderResult(),
        key1 = sourceUri
    ) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val uri = Uri.parse(sourceUri)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                val boundsStream = contentResolver.openInputStream(uri)
                    ?: error("The original image is no longer accessible.")
                boundsStream.use { BitmapFactory.decodeStream(it, null, bounds) }
                require(bounds.outWidth > 0 && bounds.outHeight > 0) {
                    "The original image dimensions could not be read."
                }
                var sampleSize = 1
                while ((bounds.outWidth.toLong() / sampleSize) *
                    (bounds.outHeight.toLong() / sampleSize) > MAX_ORIGINAL_IMAGE_PREVIEW_PIXELS &&
                    sampleSize < 32768
                ) sampleSize *= 2
                val bitmap = contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(
                        stream,
                        null,
                        BitmapFactory.Options().apply {
                            inSampleSize = sampleSize
                            inPreferredConfig = Bitmap.Config.ARGB_8888
                        }
                    )
                } ?: error("The original image could not be decoded.")
                ImageRegionRenderResult(bitmap = bitmap)
            }.getOrElse { failure ->
                if (failure is CancellationException) throw failure
                ImageRegionRenderResult(error = failure.message ?: "The original image could not be rendered.")
            }
        }
    }
    val bitmap = rendered.bitmap
    val renderError = rendered.error
    DisposableEffect(bitmap) {
        onDispose { bitmap?.recycle() }
    }
    Column(verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
        Text("Original image", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        if (bitmap != null) {
            Text(
                if (region != null) "Highlighted OCR region · compare the transcription with this original."
                else "Original image preview · no valid OCR region is available for the selected passage.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Box(Modifier.fillMaxWidth()) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "Original imported image",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 640.dp)
                )
                if (region != null) {
                    androidx.compose.foundation.Canvas(Modifier.matchParentSize()) {
                        val scale = minOf(size.width / bitmap.width, size.height / bitmap.height)
                        val imageLeft = (size.width - bitmap.width * scale) / 2f
                        val imageTop = (size.height - bitmap.height * scale) / 2f
                        val left = imageLeft + region.left.toFloat() / region.width * bitmap.width * scale
                        val top = imageTop + region.top.toFloat() / region.height * bitmap.height * scale
                        val right = imageLeft + region.right.toFloat() / region.width * bitmap.width * scale
                        val bottom = imageTop + region.bottom.toFloat() / region.height * bitmap.height * scale
                        drawRect(
                            color = Color(0xFFFFC857),
                            topLeft = Offset(left, top),
                            size = Size(right - left, bottom - top),
                            style = Stroke(width = 3.dp.toPx())
                        )
                    }
                }
            }
        } else if (renderError != null) {
            Text(renderError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            Text("The encrypted extracted Library passages remain available below.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        } else {
            Text("Loading original image…", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private const val MAX_ORIGINAL_IMAGE_PREVIEW_PIXELS = 12_000_000L

/** Retrieval passages overlap by up to 120 characters; remove that overlap in the preview. */
private fun reconstructPreviewText(document: DocumentRecord): String {
    val result = StringBuilder()
    document.passages.forEach { passage ->
        val maximumOverlap = minOf(120, result.length, passage.text.length)
        val overlap = (maximumOverlap downTo 1).firstOrNull { length ->
            (0 until length).all { offset ->
                result[result.length - length + offset] == passage.text[offset]
            }
        } ?: 0
        result.append(passage.text, overlap, passage.text.length)
    }
    return result.toString()
}

@Composable
private fun MarkdownPreview(markdownRenderer: Markwon, markdown: String) {
    val context = LocalContext.current
    val mathColor = MaterialTheme.colorScheme.onSurface.toArgb()
    val renderedMarkdown by produceState<CharSequence>(
        initialValue = markdownRenderer.toMarkdown(markdown),
        key1 = markdown,
        key2 = mathColor,
        key3 = context
    ) {
        val matches = LATEX_FORMULA_PATTERN.findAll(markdown)
            .take(MAX_PREVIEW_LATEX_SCAN)
            .toList()
        val tokens = matches.mapIndexed { index, match ->
            val displayFormula = match.groups[1]?.value ?: match.groups[3]?.value
            val inlineFormula = match.groups[2]?.value ?: match.groups[4]?.value
            var placeholder = "IRMINLATEXPLACEHOLDER" + index + "END"
            while (markdown.contains(placeholder)) placeholder += "X"
            MarkdownLatexToken(
                start = match.range.first,
                endExclusive = match.range.last + 1,
                placeholder = placeholder,
                rawSource = match.value,
                latex = (displayFormula ?: inlineFormula).orEmpty().trim(),
                displayMode = displayFormula != null,
                shouldRender = index < MAX_PREVIEW_LATEX_FORMULAS &&
                    (displayFormula ?: inlineFormula).orEmpty().length <= MAX_PREVIEW_LATEX_CHARACTERS
            )
        }
        val preparedMarkdown = StringBuilder(markdown)
        tokens.asReversed().forEach { token ->
            preparedMarkdown.replace(token.start, token.endExclusive, token.placeholder)
        }
        val output = SpannableStringBuilder(markdownRenderer.toMarkdown(preparedMarkdown.toString()))
        tokens.asReversed().forEach { token ->
            val start = output.indexOf(token.placeholder)
            if (start < 0) return@forEach
            val endExclusive = start + token.placeholder.length
            if (!token.shouldRender || token.latex.isBlank()) {
                output.replace(start, endExclusive, token.rawSource)
                return@forEach
            }
            val span = try {
                RaTeXSpan.create(
                    context = context,
                    latex = token.latex,
                    fontSize = if (token.displayMode) 22f else 16f,
                    color = mathColor,
                    displayMode = token.displayMode
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                output.replace(start, endExclusive, token.rawSource)
                return@forEach
            } catch (_: LinkageError) {
                output.replace(start, endExclusive, token.rawSource)
                return@forEach
            }
            val replacement = if (token.displayMode) "\n\u200B\n" else "\u200B"
            output.replace(start, endExclusive, replacement)
            val spanStart = start + if (token.displayMode) 1 else 0
            output.setSpan(span, spanStart, spanStart + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        value = output
    }

    AndroidView(
        modifier = Modifier.fillMaxWidth(),
        factory = { viewContext ->
            TextView(viewContext).apply {
                textSize = 15f
                setTextColor(mathColor)
                setPadding(0, 8, 0, 8)
            }
        },
        update = { textView ->
            textView.setTextColor(mathColor)
            textView.text = renderedMarkdown
        }
    )
}

private data class MarkdownLatexToken(
    val start: Int,
    val endExclusive: Int,
    val placeholder: String,
    val rawSource: String,
    val latex: String,
    val displayMode: Boolean,
    val shouldRender: Boolean
)

private val LATEX_FORMULA_PATTERN = Regex(
    """\$\$(.+?)\$\$|(?<!\$)\$(?!\$)(.+?)(?<!\$)\$|\\\[(.+?)\\\]|\\\((.+?)\\\)""",
    setOf(RegexOption.DOT_MATCHES_ALL)
)
private const val MAX_PREVIEW_LATEX_FORMULAS = 64
private const val MAX_PREVIEW_LATEX_SCAN = 128
private const val MAX_PREVIEW_LATEX_CHARACTERS = 2048
