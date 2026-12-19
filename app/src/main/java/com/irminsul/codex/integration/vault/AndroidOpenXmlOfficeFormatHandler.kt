package com.irminsul.codex.integration.vault

import android.content.Context
import com.irminsul.codex.domain.vault.VaultExtractionBudget
import com.irminsul.codex.domain.vault.VaultExtractionFormat
import com.irminsul.codex.domain.vault.VaultExtractionResult
import com.irminsul.codex.domain.vault.VaultExtractionSource
import com.irminsul.codex.domain.vault.VaultExtractionState
import com.irminsul.codex.domain.vault.VaultFormatHandler
import com.irminsul.codex.domain.vault.OpenXmlOfficeFormatHandler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/** Android OOXML adapter that OCRs bounded embedded media without following relationships. */
internal class AndroidOpenXmlOfficeFormatHandler(
    context: Context,
    override val format: VaultExtractionFormat,
    private val ocr: AndroidOcrExtractionAdapter
) : VaultFormatHandler {
    private val delegate = OpenXmlOfficeFormatHandler(format)
    private val tempDirectory = File(context.cacheDir, "vault-office-ocr").apply {
        mkdirs()
        require(isDirectory && canWrite()) { "Office attachment processing storage is unavailable." }
    }

    init { require(format == VaultExtractionFormat.DOCX || format == VaultExtractionFormat.PPTX) }

    override val id: String = "android." + format.name.lowercase() + ".embedded-image-ocr"
    override val version: String = "6"
    override fun supports(displayName: String, mimeType: String?): Boolean = delegate.supports(displayName, mimeType)

    override suspend fun extract(
        source: VaultExtractionSource,
        input: InputStream,
        budget: VaultExtractionBudget
    ): VaultExtractionResult {
        val started = System.nanoTime()
        val packageFile = File.createTempFile("office-", if (format == VaultExtractionFormat.DOCX) ".docx" else ".pptx", tempDirectory)
        var packageBytes = 0L
        var baseResult: VaultExtractionResult? = null
        try {
            FileOutputStream(packageFile).use { output ->
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    checkTime(started, budget)
                    val remaining = budget.maxInputBytes - packageBytes
                    val count = input.read(buffer, 0, minOf(buffer.size.toLong(), (remaining + 1).coerceAtLeast(1)).toInt())
                    if (count < 0) break
                    if (count.toLong() > remaining) throw OfficePackageLimitException("Office package exceeded the compressed input-byte budget.")
                    output.write(buffer, 0, count)
                    packageBytes += count
                }
            }

            val base = FileInputStream(packageFile).use { delegate.extract(source, it, budget) }
            baseResult = base
            if (base.state != VaultExtractionState.COMPLETE && base.state != VaultExtractionState.PARTIAL) {
                return base.copy(handlerId = id, handlerVersion = version)
            }

            val imageBlocks = mutableListOf<com.irminsul.codex.domain.vault.VaultExtractedBlock>()
            val warnings = base.warnings.toMutableList()
            var state = base.state
            var expandedBytes = 0L
            var selectedImageBytes = 0L
            var entries = 0
            var outputCharacters = base.blocks.sumOf { it.text.length.toLong() }
            var records = base.blocks.size.toLong()
            var imageCount = 0

            ZipInputStream(FileInputStream(packageFile)).use { zip ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    checkTime(started, budget)
                    val entry = zip.nextEntry ?: break
                    entries++
                    if (entries > budget.maxArchiveEntries) {
                        state = VaultExtractionState.RESOURCE_LIMITED
                        warnings += "Embedded-image OCR stopped at the archive-entry budget."
                        break
                    }
                    val isImage = isEmbeddedImage(entry.name)
                    val capture = if (isImage && imageCount < MAX_EMBEDDED_IMAGES) java.io.ByteArrayOutputStream() else null
                    var entryBytes = 0L
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        checkTime(started, budget)
                        val count = zip.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        entryBytes += count
                        expandedBytes += count
                        if (expandedBytes > budget.maxArchiveExpandedBytes) {
                            state = VaultExtractionState.RESOURCE_LIMITED
                            warnings += "Embedded-image OCR stopped at the archive expanded-byte budget."
                            break
                        }
                        if (capture != null) {
                            if (entryBytes > minOf(budget.maxArchiveEntryBytes, MAX_IMAGE_BYTES) ||
                                selectedImageBytes + entryBytes > budget.maxArchiveSelectedBytes
                            ) {
                                state = VaultExtractionState.RESOURCE_LIMITED
                                warnings += "Embedded-image OCR stopped at an image-part or selected-media byte budget."
                                break
                            }
                            capture.write(buffer, 0, count)
                        }
                    }
                    if (state == VaultExtractionState.RESOURCE_LIMITED) break
                    if (capture != null && entryBytes > 0) {
                        imageCount++
                        selectedImageBytes += entryBytes
                        val imageBytes = capture.toByteArray()
                        val remainingTime = budget.maxElapsedMillis - elapsedMillis(started)
                        val imageBudget = budget.copy(
                            maxInputBytes = imageBytes.size.toLong().coerceAtLeast(1),
                            maxOutputCharacters = (budget.maxOutputCharacters - outputCharacters).coerceAtLeast(1),
                            maxElapsedMillis = remainingTime.coerceAtLeast(1),
                            maxRecords = (budget.maxRecords - records).coerceAtLeast(1),
                            maxPages = 1
                        )
                        try {
                            val imageSource = source.copy(
                                documentId = "${source.documentId}#${entry.name}",
                                displayName = entry.name.substringAfterLast('/'),
                                mimeType = mimeFor(entry.name)
                            )
                            val result = ocr.extract(imageSource, imageBytes.inputStream(), imageBudget, "android.mlkit.office-embedded-image-ocr")
                            val located = result.blocks.map { block ->
                                block.copy(
                                    location = (block.location ?: com.irminsul.codex.domain.vault.VaultSourceLocation()).copy(selector = entry.name),
                                    readingOrder = imageBlocks.size + (block.readingOrder ?: 0),
                                    semanticRole = block.semanticRole ?: "embedded-image-text"
                                )
                            }
                            val chars = located.sumOf { it.text.length.toLong() }
                            if (records + located.size > budget.maxRecords || chars > budget.maxOutputCharacters - outputCharacters) {
                                state = VaultExtractionState.RESOURCE_LIMITED
                                warnings += "Embedded-image OCR reached the output or record budget."
                                break
                            }
                            imageBlocks += located
                            records += located.size
                            outputCharacters += chars
                            if (result.state != VaultExtractionState.COMPLETE && result.state != VaultExtractionState.PARTIAL) {
                                warnings += "Embedded image '${entry.name}' could not be fully OCR-processed (${result.state})."
                                if (state == VaultExtractionState.COMPLETE) state = VaultExtractionState.PARTIAL
                            } else if (result.state == VaultExtractionState.PARTIAL && state == VaultExtractionState.COMPLETE) {
                                state = VaultExtractionState.PARTIAL
                            }
                            warnings += result.warnings.map { "Embedded image '${entry.name}': $it" }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            warnings += "Embedded image '${entry.name}' was skipped because it could not be OCR-processed."
                            if (state == VaultExtractionState.COMPLETE) state = VaultExtractionState.PARTIAL
                        }
                    }
                    if (isImage && capture == null && imageCount >= MAX_EMBEDDED_IMAGES) {
                        state = VaultExtractionState.PARTIAL
                        warnings += "Additional embedded images were not processed; the per-document image-count cap was reached."
                    }
                }
            }
            return base.copy(
                handlerId = id,
                handlerVersion = version,
                state = state,
                blocks = base.blocks + imageBlocks,
                inputBytesRead = packageBytes,
                warnings = warnings.distinct()
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: OfficePackageLimitException) {
            val warning = error.message ?: "Office package exceeded its processing budget."
            return baseResult?.let { previous ->
                previous.copy(
                    handlerId = id,
                    handlerVersion = version,
                    state = VaultExtractionState.RESOURCE_LIMITED,
                    inputBytesRead = packageBytes,
                    warnings = previous.warnings + warning
                )
            } ?: VaultExtractionResult(
                source, format, id, version, VaultExtractionState.RESOURCE_LIMITED,
                emptyList(), packageBytes, listOf(warning)
            )
        } finally {
            packageFile.delete()
        }
    }

    private fun isEmbeddedImage(name: String): Boolean {
        val normalized = name.replace('\\', '/')
        val prefix = if (format == VaultExtractionFormat.DOCX) "word/media/" else "ppt/media/"
        if (!normalized.startsWith(prefix) || normalized.contains("../") || normalized.startsWith('/')) return false
        return normalized.substringAfterLast('/').substringAfterLast('.', "").lowercase() in
            setOf("png", "jpg", "jpeg", "webp", "bmp", "gif")
    }

    private fun mimeFor(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "bmp" -> "image/bmp"
        "gif" -> "image/gif"
        else -> "application/octet-stream"
    }

    private fun checkTime(started: Long, budget: VaultExtractionBudget) {
        if (elapsedMillis(started) >= budget.maxElapsedMillis) throw OfficePackageLimitException("Embedded-image OCR exceeded the elapsed-time budget.")
    }
    private fun elapsedMillis(started: Long): Long = (System.nanoTime() - started) / 1_000_000L
    private class OfficePackageLimitException(message: String) : java.io.IOException(message)

    private companion object {
        const val MAX_EMBEDDED_IMAGES = 12
        const val MAX_IMAGE_BYTES = 4L * 1024 * 1024
    }
}
