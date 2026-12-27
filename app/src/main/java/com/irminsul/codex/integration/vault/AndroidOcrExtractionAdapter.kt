package com.irminsul.codex.integration.vault

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.irminsul.codex.domain.vault.VaultExtractedBlock
import com.irminsul.codex.domain.vault.VaultExtractionBudget
import com.irminsul.codex.domain.vault.VaultExtractionFormat
import com.irminsul.codex.domain.vault.VaultExtractionResult
import com.irminsul.codex.domain.vault.VaultExtractionSource
import com.irminsul.codex.domain.vault.VaultExtractionState
import com.irminsul.codex.domain.vault.VaultSourceLocation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Local OCR adapter for images and scanned PDFs. It copies only within the caller's byte budget
 * to a private temporary file, renders bounded pages/pixels, and never uploads source content.
 *
 * Text recognition uses the Google Play services model. The first use may require model download;
 * callers must expose that as an availability failure rather than claiming OCR is always offline.
 */
class AndroidOcrExtractionAdapter(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val pdfTextLayerExtractor = AndroidPdfTextLayerExtractor(context.applicationContext)
    private val temporaryDirectory = File(context.cacheDir, "vault-ocr").apply {
        mkdirs()
        val staleBefore = System.currentTimeMillis() - TEMP_FILE_RETENTION_MILLIS
        listFiles()?.filter { it.isFile && it.lastModified() < staleBefore }?.forEach { it.delete() }
    }

    suspend fun extract(
        source: VaultExtractionSource,
        input: InputStream,
        budget: VaultExtractionBudget,
        handlerId: String = "android.mlkit.ocr"
    ): VaultExtractionResult = withContext(ioDispatcher) {
        val isPdf = source.displayName.endsWith(".pdf", ignoreCase = true) ||
            source.mimeType == "application/pdf"
        val format = if (isPdf) VaultExtractionFormat.PDF else VaultExtractionFormat.IMAGE
        if (budget.visualProfile != com.irminsul.codex.domain.vault.VaultVisualAnalysisProfile.GENERAL_DOCUMENT) {
            return@withContext VaultExtractionResult(
                source = source,
                format = format,
                handlerId = handlerId,
                handlerVersion = if (isPdf) "5" else "2",
                state = VaultExtractionState.UNSUPPORTED,
                blocks = emptyList(),
                inputBytesRead = 0,
                warnings = listOf(
                    "The local Latin printed-text OCR engine does not support ${budget.visualProfile}. " +
                        "Use a separately capability-verified visual-analysis path; no source bytes were consumed."
                )
            )
        }
        val started = System.nanoTime()
        val temp = File.createTempFile("source-", if (isPdf) ".pdf" else ".image", temporaryDirectory)
        var bytesCopied = 0L
        val blocks = mutableListOf<VaultExtractedBlock>()
        var outputCharacters = 0L
        var state = VaultExtractionState.COMPLETE
        val warnings = mutableListOf<String>()
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            FileOutputStream(temp).use { output ->
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    if (elapsedMillis(started) >= budget.maxElapsedMillis) {
                        state = VaultExtractionState.RESOURCE_LIMITED
                        warnings += "OCR reached the elapsed-time budget while staging its source."
                        break
                    }
                    val remaining = budget.maxInputBytes - bytesCopied
                    val readLimit = minOf(buffer.size.toLong(), if (remaining == Long.MAX_VALUE) buffer.size.toLong() else (remaining + 1).coerceAtLeast(1)).toInt()
                    val count = input.read(buffer, 0, readLimit)
                    if (count < 0) break
                    if (count == 0) continue
                    if (count.toLong() > remaining) {
                        if (remaining > 0) {
                            output.write(buffer, 0, remaining.toInt())
                            bytesCopied += remaining
                        }
                        state = VaultExtractionState.RESOURCE_LIMITED
                        warnings += "OCR source exceeded the input-byte budget."
                        break
                    }
                    output.write(buffer, 0, count)
                    bytesCopied += count
                }
            }

            var pdfPagesWithSelectableText = emptySet<Int>()
            if (state == VaultExtractionState.COMPLETE && isPdf) {
                try {
                    val textLayer = pdfTextLayerExtractor.extract(temp, budget)
                    blocks += textLayer.blocks
                    outputCharacters += textLayer.outputCharactersUsed
                    pdfPagesWithSelectableText = textLayer.pagesWithText
                    warnings += textLayer.warnings
                    if (textLayer.state != VaultExtractionState.COMPLETE) {
                        state = textLayer.state
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    warnings += "Selectable PDF text could not be read; scanned-page OCR will be attempted."
                }
            }

            // A page-count limit is a partial result, not a reason to discard scanned-page
            // OCR for pages already inside the allowed range. Continue only when the text-layer
            // pass left output, record, and time capacity; exhausted budgets remain fail-closed.
            val canContinueBoundedPdfOcr = isPdf &&
                state == VaultExtractionState.RESOURCE_LIMITED &&
                outputCharacters < budget.maxOutputCharacters &&
                blocks.size.toLong() < budget.maxRecords &&
                elapsedMillis(started) < budget.maxElapsedMillis
            if (state == VaultExtractionState.COMPLETE || canContinueBoundedPdfOcr) {
                if (isPdf) {
                    ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                        PdfRenderer(descriptor).use { renderer ->
                            val pageLimit = minOf(renderer.pageCount, budget.maxPages)
                            var ocrBudgetExhausted = false
                            for (pageIndex in 0 until pageLimit) {
                                if (pageIndex + 1 in pdfPagesWithSelectableText) continue
                                currentCoroutineContext().ensureActive()
                                if (elapsedMillis(started) >= budget.maxElapsedMillis) {
                                    state = VaultExtractionState.RESOURCE_LIMITED
                                    warnings += "OCR reached the elapsed-time budget."
                                    ocrBudgetExhausted = true
                                    break
                                }
                                renderer.openPage(pageIndex).use { page ->
                                    val bitmap = renderPage(page.width, page.height, minOf(budget.maxImagePixels, MAX_RENDER_PIXELS))
                                    try {
                                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                        val recognized = awaitRecognition(recognizer.process(InputImage.fromBitmap(bitmap, 0)))
                                        for (block in recognized.textBlocks) {
                                            val text = block.text.trim()
                                            if (text.isEmpty()) continue
                                            if (blocks.size.toLong() >= budget.maxRecords ||
                                                text.length.toLong() > budget.maxOutputCharacters - outputCharacters
                                            ) {
                                                state = VaultExtractionState.RESOURCE_LIMITED
                                                warnings += "OCR reached the output-character or record budget."
                                                ocrBudgetExhausted = true
                                                break
                                            }
                                            outputCharacters += text.length
                                            blocks += VaultExtractedBlock(
                                                type = "ocr-text",
                                                text = text,
                                                location = block.boundingBox.toSourceLocation(pageIndex + 1, bitmap.width, bitmap.height),
                                                semanticRole = "text",
                                                confidence = weightedOcrConfidence(block.lines.map { it.text.length to it.confidence }),
                                                recognitionMethod = "mlkit-latin-text-v2",
                                                warnings = listOf(UNVERIFIED_OCR_WARNING)
                                            )
                                        }
                                        if (elapsedMillis(started) >= budget.maxElapsedMillis) {
                                            state = VaultExtractionState.RESOURCE_LIMITED
                                            warnings += "OCR recognition exceeded the elapsed-time budget; the page result is partial."
                                            ocrBudgetExhausted = true
                                        }
                                    } finally {
                                        bitmap.recycle()
                                    }
                                }
                                if (ocrBudgetExhausted) break
                            }
                            if (state == VaultExtractionState.COMPLETE && renderer.pageCount > budget.maxPages) {
                                state = VaultExtractionState.RESOURCE_LIMITED
                                warnings += "PDF page count exceeded the configured page budget."
                            }
                        }
                    }
                } else {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(temp.absolutePath, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                        state = VaultExtractionState.INVALID
                        warnings += "The image format or dimensions could not be decoded."
                    } else {
                        val bitmap = BitmapFactory.decodeFile(
                            temp.absolutePath,
                            BitmapFactory.Options().apply {
                                inSampleSize = calculateSampleSize(bounds.outWidth, bounds.outHeight, minOf(budget.maxImagePixels, MAX_RENDER_PIXELS))
                                inPreferredConfig = Bitmap.Config.ARGB_8888
                            }
                        )
                        if (bitmap == null) {
                            state = VaultExtractionState.INVALID
                            warnings += "The image could not be decoded."
                        } else {
                            try {
                                val recognized = awaitRecognition(recognizer.process(InputImage.fromBitmap(bitmap, 0)))
                                for (block in recognized.textBlocks) {
                                    val text = block.text.trim()
                                    if (text.isEmpty()) continue
                                    if (blocks.size.toLong() >= budget.maxRecords ||
                                        text.length.toLong() > budget.maxOutputCharacters - outputCharacters
                                    ) {
                                        state = VaultExtractionState.RESOURCE_LIMITED
                                        warnings += "OCR reached the output-character or record budget."
                                        break
                                    }
                                    outputCharacters += text.length
                                    blocks += VaultExtractedBlock(
                                        type = "ocr-text",
                                        text = text,
                                        location = block.boundingBox.toSourceLocation(1, bitmap.width, bitmap.height),
                                        semanticRole = "text",
                                        confidence = weightedOcrConfidence(block.lines.map { it.text.length to it.confidence }),
                                        recognitionMethod = "mlkit-latin-text-v2",
                                        warnings = listOf(UNVERIFIED_OCR_WARNING)
                                    )
                                }
                                if (elapsedMillis(started) >= budget.maxElapsedMillis) {
                                    state = VaultExtractionState.RESOURCE_LIMITED
                                    warnings += "OCR recognition exceeded the elapsed-time budget; the image result is partial."
                                }
                            } finally {
                                bitmap.recycle()
                            }
                        }
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // Preserve a valid selectable-text result and its page-budget state when the
            // optional on-device OCR model is unavailable. OCR failure must not erase
            // extracted content or misreport a bounded partial PDF as wholly FAILED.
            if (isPdf && state == VaultExtractionState.RESOURCE_LIMITED && blocks.isNotEmpty()) {
                warnings += "Scanned-page OCR was unavailable or failed; selectable PDF text was preserved. " +
                    (error.message ?: error.javaClass.simpleName)
            } else {
                state = if (error is java.io.IOException) VaultExtractionState.INVALID else VaultExtractionState.FAILED
                warnings += (error.message ?: "Local OCR could not process this source.")
            }
        } finally {
            recognizer.close()
            temp.delete()
        }

        if (budget.visualProfile != com.irminsul.codex.domain.vault.VaultVisualAnalysisProfile.GENERAL_DOCUMENT) {
            warnings += when (budget.visualProfile) {
                com.irminsul.codex.domain.vault.VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS ->
                    "This OCR pass extracts ordinary text only; equation symbols and LaTeX structure require a math-aware recognizer."
                com.irminsul.codex.domain.vault.VaultVisualAnalysisProfile.ENGINEERING_DRAWING ->
                    "This OCR pass does not interpret geometry, dimensions, symbols, scale, or drawing relationships."
                com.irminsul.codex.domain.vault.VaultVisualAnalysisProfile.HANDWRITTEN_NOTES ->
                    "This Latin print-text recognizer is not handwriting-specialized; verify transcription manually."
                com.irminsul.codex.domain.vault.VaultVisualAnalysisProfile.VISUALLY_RICH_SCREENSHOT ->
                    "This OCR pass extracts text only; it does not describe charts, controls, visual hierarchy, or spatial relationships."
                com.irminsul.codex.domain.vault.VaultVisualAnalysisProfile.GENERAL_DOCUMENT -> ""
            }
        }

        VaultExtractionResult(
            source = source,
            format = format,
            handlerId = handlerId,
            handlerVersion = if (isPdf) "5" else "2",
            state = state,
            blocks = blocks,
            inputBytesRead = bytesCopied,
            warnings = warnings
        )
    }

    private fun renderPage(width: Int, height: Int, maxPixels: Long): Bitmap {
        val sample = calculateSampleSize(width, height, maxPixels)
        return Bitmap.createBitmap(
            (width / sample).coerceAtLeast(1),
            (height / sample).coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
    }

    private fun calculateSampleSize(width: Int, height: Int, maxPixels: Long): Int {
        var sample = 1
        while ((width.toLong() / sample) * (height.toLong() / sample) > maxPixels && sample < 32768) {
            sample *= 2
        }
        return sample
    }

    private fun android.graphics.Rect?.toSourceLocation(page: Int, width: Int, height: Int): VaultSourceLocation =
        VaultSourceLocation(
            page = page,
            regionLeft = this?.left,
            regionTop = this?.top,
            regionRight = this?.right,
            regionBottom = this?.bottom,
            coordinateSpace = "rendered-pixel",
            coordinateWidth = width,
            coordinateHeight = height
        )

    /**
     * ML Kit Task has no cancellation handle. Keep its bitmap and recognizer alive until the
     * native task completes, then observe coroutine cancellation before consuming the result.
     * This trades immediate cancellation for memory/resource safety during an in-flight OCR call.
     */
    private suspend fun <T> awaitRecognition(task: com.google.android.gms.tasks.Task<T>): T {
        val result = withContext(NonCancellable) { task.awaitResult() }
        currentCoroutineContext().ensureActive()
        return result
    }

    private suspend fun <T> com.google.android.gms.tasks.Task<T>.awaitResult(): T =
        suspendCancellableCoroutine { continuation ->
            addOnSuccessListener { value ->
                if (continuation.isActive) continuation.resume(value)
            }
            addOnFailureListener { error ->
                if (continuation.isActive) continuation.resumeWithException(error)
            }
            addOnCanceledListener {
                if (continuation.isActive) continuation.cancel()
            }
        }

    private fun elapsedMillis(startedNanos: Long): Long =
        (System.nanoTime() - startedNanos) / 1_000_000L

    private companion object {
        const val TEMP_FILE_RETENTION_MILLIS = 24L * 60 * 60 * 1000
        const val MAX_RENDER_PIXELS = 12_000_000L
        const val UNVERIFIED_OCR_WARNING =
            "Printed-text OCR is an unverified transcription; compare with the original image or page before relying on it."
    }
}


/**
 * ML Kit reports line confidence in [0, 1]. Older unbundled Play services return 0 when
 * confidence is unavailable, so one unavailable non-empty line makes the aggregate unknown.
 */
internal fun weightedOcrConfidence(lines: List<Pair<Int, Float>>): Double? {
    val nonEmpty = lines.filter { it.first > 0 }
    if (nonEmpty.isEmpty() || nonEmpty.any { !it.second.isFinite() || it.second <= 0f || it.second > 1f }) {
        return null
    }
    val totalCharacters = nonEmpty.sumOf { it.first.toLong() }
    if (totalCharacters <= 0L) return null
    return nonEmpty.sumOf { it.first.toDouble() * it.second.toDouble() } / totalCharacters.toDouble()
}
