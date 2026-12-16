package com.irminsul.codex.integration.vault

import android.content.Context
import com.irminsul.codex.domain.vault.VaultExtractedBlock
import com.irminsul.codex.domain.vault.VaultExtractionBudget
import com.irminsul.codex.domain.vault.VaultExtractionState
import com.irminsul.codex.domain.vault.VaultSourceLocation
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.io.Writer

internal data class PdfTextLayerResult(
    val blocks: List<VaultExtractedBlock>,
    val pagesWithText: Set<Int>,
    val state: VaultExtractionState,
    val warnings: List<String>
)

/**
 * Extracts selectable PDF text locally, one page at a time. PDFBox uses a private temp directory
 * for scratch storage; output is capped before it is retained. It does not render pages or fetch
 * external resources. Empty pages are left for the existing OCR fallback.
 */
internal class AndroidPdfTextLayerExtractor(context: Context) {
    private val temporaryDirectory = File(context.cacheDir, "vault-pdfbox").apply {
        mkdirs()
        require(isDirectory && canWrite()) { "PDF processing storage is unavailable." }
    }

    init {
        PDFBoxResourceLoader.init(context.applicationContext)
    }

    suspend fun extract(
        file: File,
        budget: VaultExtractionBudget,
        alreadyUsedOutputCharacters: Long = 0
    ): PdfTextLayerResult {
        val blocks = mutableListOf<VaultExtractedBlock>()
        val pagesWithText = mutableSetOf<Int>()
        val warnings = mutableListOf<String>()
        var state = VaultExtractionState.COMPLETE
        var remainingCharacters =
            (budget.maxOutputCharacters - alreadyUsedOutputCharacters).coerceAtLeast(0)
        val started = System.nanoTime()

        val memory = MemoryUsageSetting.setupTempFileOnly().setTempDir(temporaryDirectory)
        try {
            PDDocument.load(file, memory).use { document ->
                val pageLimit = minOf(document.numberOfPages, budget.maxPages)
                for (pageIndex in 0 until pageLimit) {
                    currentCoroutineContext().ensureActive()
                    if (elapsedMillis(started) >= budget.maxElapsedMillis) {
                        state = VaultExtractionState.RESOURCE_LIMITED
                        warnings += "PDF text extraction reached the elapsed-time budget."
                        break
                    }
                    if (blocks.size.toLong() >= budget.maxRecords || remainingCharacters <= 0) {
                        state = VaultExtractionState.RESOURCE_LIMITED
                        warnings += "PDF text extraction reached the output or record budget."
                        break
                    }

                    val writer = BoundedTextWriter(remainingCharacters)
                    val stripper = PDFTextStripper().apply {
                        startPage = pageIndex + 1
                        endPage = pageIndex + 1
                        sortByPosition = true
                        suppressDuplicateOverlappingText = true
                    }
                    var pageOverflow = false
                    try {
                        stripper.writeText(document, writer)
                    } catch (_: PdfTextOutputLimitException) {
                        pageOverflow = true
                    }

                    val text = writer.content().trim()
                    if (text.isNotEmpty()) {
                        blocks += VaultExtractedBlock(
                            type = "pdf-text",
                            text = text,
                            location = VaultSourceLocation(page = pageIndex + 1),
                            readingOrder = pageIndex,
                            semanticRole = "text",
                            recognitionMethod = "pdfbox-text-layer"
                        )
                        pagesWithText += pageIndex + 1
                        remainingCharacters -= text.length.toLong()
                    }
                    if (pageOverflow || elapsedMillis(started) >= budget.maxElapsedMillis) {
                        state = VaultExtractionState.RESOURCE_LIMITED
                        warnings += if (pageOverflow) {
                            "PDF text extraction stopped at the remaining output-character budget."
                        } else {
                            "PDF text extraction exceeded the elapsed-time budget."
                        }
                        break
                    }
                }
                if (state == VaultExtractionState.COMPLETE && document.numberOfPages > budget.maxPages) {
                    state = VaultExtractionState.RESOURCE_LIMITED
                    warnings += "PDF page count exceeded the configured page budget."
                }
            }
        } catch (error: com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException) {
            state = VaultExtractionState.PASSWORD_PROTECTED
            warnings += "This PDF is password-protected and cannot be extracted without a supported password flow."
        } catch (error: IOException) {
            throw error
        }

        return PdfTextLayerResult(blocks, pagesWithText, state, warnings)
    }

    private class BoundedTextWriter(private val limit: Long) : Writer() {
        private val value = StringBuilder()
        private var written = 0L

        override fun write(buffer: CharArray, offset: Int, length: Int) {
            require(offset >= 0 && length >= 0 && offset + length <= buffer.size)
            val allowed = minOf(length.toLong(), (limit - written).coerceAtLeast(0)).toInt()
            if (allowed > 0) {
                value.append(buffer, offset, allowed)
                written += allowed
            }
            if (allowed < length) throw PdfTextOutputLimitException()
        }

        override fun flush() = Unit
        override fun close() = Unit
        fun content(): String = value.toString()
    }

    private class PdfTextOutputLimitException : IOException()

    private fun elapsedMillis(startedNanos: Long): Long =
        (System.nanoTime() - startedNanos) / 1_000_000L
}
