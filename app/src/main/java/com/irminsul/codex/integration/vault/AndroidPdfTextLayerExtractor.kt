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
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.io.Writer

internal data class PdfTextLayerResult(
    val blocks: List<VaultExtractedBlock>,
    val pagesWithText: Set<Int>,
    val state: VaultExtractionState,
    val warnings: List<String>,
    val outputCharactersUsed: Long
)

/**
 * Extracts selectable PDF text locally, one page at a time. PDFBox uses a private temp directory
 * for scratch storage; output is capped before it is retained. Selectable text is split into
 * ordinary text and conservative equation candidates with page/line provenance. Candidates are
 * heuristic only and do not claim mathematical recognition or LaTeX conversion. The extractor
 * does not render pages or fetch external resources. Empty pages are left for the existing OCR fallback.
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
        val initialRemainingCharacters =
            (budget.maxOutputCharacters - alreadyUsedOutputCharacters).coerceAtLeast(0)
        var remainingCharacters = initialRemainingCharacters
        val started = System.nanoTime()
        val coroutineJob = currentCoroutineContext()[Job]
        currentCoroutineContext().ensureActive()
        if (file.length() > budget.maxInputBytes) {
            return PdfTextLayerResult(
                blocks = emptyList(),
                pagesWithText = emptySet(),
                state = VaultExtractionState.RESOURCE_LIMITED,
                warnings = listOf("PDF input exceeds the configured byte budget; no pages were opened."),
                outputCharactersUsed = 0
            )
        }

        val scratchLimit = minOf(budget.maxInputBytes.coerceAtMost(32L * 1024 * 1024) * 4, 128L * 1024 * 1024)
        val memory = MemoryUsageSetting.setupTempFileOnly(scratchLimit).setTempDir(temporaryDirectory)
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

                    val writer = BoundedTextWriter(
                        characterLimit = remainingCharacters,
                        startedNanos = started,
                        elapsedLimitMillis = budget.maxElapsedMillis,
                        coroutineJob = coroutineJob
                    )
                    val stripper = PDFTextStripper().apply {
                        startPage = pageIndex + 1
                        endPage = pageIndex + 1
                        sortByPosition = true
                        suppressDuplicateOverlappingText = true
                    }
                    var pageOverflow = false
                    var pageTimeLimit = false
                    try {
                        stripper.writeText(document, writer)
                    } catch (_: PdfTextOutputLimitException) {
                        pageOverflow = true
                    } catch (_: PdfTextElapsedLimitException) {
                        pageTimeLimit = true
                    }

                    val text = writer.content()
                    remainingCharacters -= writer.charactersWritten
                    if (text.isNotBlank()) {
                        val segments = com.irminsul.codex.domain.vault.PdfSelectableMathSegmenter.segment(text)
                        for (segment in segments) {
                            if (blocks.size.toLong() >= budget.maxRecords) {
                                state = VaultExtractionState.RESOURCE_LIMITED
                                warnings += "PDF text segmentation reached the record budget."
                                break
                            }
                            val isEquationCandidate =
                                segment.kind == com.irminsul.codex.domain.vault.PdfSelectableMathSegmenter.Kind.EQUATION_CANDIDATE
                            blocks += VaultExtractedBlock(
                                type = if (isEquationCandidate) "pdf-equation-candidate" else "pdf-text",
                                text = segment.text,
                                location = VaultSourceLocation(
                                    page = pageIndex + 1,
                                    lineStart = segment.lineStart,
                                    lineEnd = segment.lineEnd,
                                    selector = "page-text-utf16:${segment.characterStart}-${segment.characterEnd}"
                                ),
                                readingOrder = blocks.size,
                                semanticRole = if (isEquationCandidate) "equation-candidate" else "text",
                                recognitionMethod = if (isEquationCandidate) {
                                    "pdfbox-selectable-text-candidate-heuristic"
                                } else {
                                    "pdfbox-text-layer"
                                },
                                warnings = if (isEquationCandidate) listOf(
                                    "Extracted from selectable PDF text using notation heuristics. This is not verified mathematical recognition or LaTeX transcription; verify it against the source page."
                                ) else emptyList()
                            )
                        }
                        pagesWithText += pageIndex + 1
                    }
                    if (pageOverflow || pageTimeLimit || elapsedMillis(started) >= budget.maxElapsedMillis) {
                        state = VaultExtractionState.RESOURCE_LIMITED
                        warnings += if (pageOverflow) {
                            "PDF text extraction stopped at the remaining output-character budget."
                        } else {
                            "PDF text extraction stopped when the elapsed-time budget was reached."
                        }
                        break
                    }
                }
                if (document.numberOfPages > budget.maxPages) {
                    state = VaultExtractionState.RESOURCE_LIMITED
                    warnings += "PDF has more pages than the configured page budget; later pages were not processed."
                }
            }
        } catch (error: com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException) {
            state = VaultExtractionState.PASSWORD_PROTECTED
            warnings += "This PDF is password-protected and cannot be extracted without a supported password flow."
        } catch (error: IOException) {
            throw error
        }

        currentCoroutineContext().ensureActive()
        return PdfTextLayerResult(blocks, pagesWithText, state, warnings, initialRemainingCharacters - remainingCharacters)
    }

    private class BoundedTextWriter(
        private val characterLimit: Long,
        private val startedNanos: Long,
        private val elapsedLimitMillis: Long,
        private val coroutineJob: Job?
    ) : Writer() {
        private val value = StringBuilder()
        var charactersWritten: Long = 0
            private set

        override fun write(buffer: CharArray, offset: Int, length: Int) {
            require(offset >= 0 && length >= 0 && offset + length <= buffer.size)
            coroutineJob?.ensureActive()
            if ((System.nanoTime() - startedNanos) / 1_000_000L >= elapsedLimitMillis) {
                throw PdfTextElapsedLimitException()
            }
            val allowed = minOf(length.toLong(), (characterLimit - charactersWritten).coerceAtLeast(0)).toInt()
            if (allowed > 0) {
                value.append(buffer, offset, allowed)
                charactersWritten += allowed
            }
            if (allowed < length) throw PdfTextOutputLimitException()
        }

        override fun flush() = Unit
        override fun close() = Unit
        fun content(): String = value.toString()
    }

    private class PdfTextOutputLimitException : IOException()
    private class PdfTextElapsedLimitException : IOException()

    private fun elapsedMillis(startedNanos: Long): Long =
        (System.nanoTime() - startedNanos) / 1_000_000L
}
