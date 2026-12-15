package com.irminsul.codex.domain.vault

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.BufferedReader
import java.io.FilterInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

/**
 * Small, dependency-free handlers for formats that can be analysed as UTF-8 text.
 * They emit bounded provenance-bearing blocks and never execute or resolve source content.
 */
object BuiltinVaultFormatHandlers {
    fun registry(): VaultFormatHandlerRegistry = VaultFormatHandlerRegistry(
        listOf(
            DelimitedTextHandler(VaultExtractionFormat.CSV, ',', "csv"),
            DelimitedTextHandler(VaultExtractionFormat.TSV, '\t', "tsv"),
            PlainTextHandler(VaultExtractionFormat.MARKDOWN),
            PlainTextHandler(VaultExtractionFormat.PLAIN_TEXT)
        )
    )
}

private class PlainTextHandler(
    override val format: VaultExtractionFormat
) : VaultFormatHandler {
    override val id: String = if (format == VaultExtractionFormat.MARKDOWN) "builtin.markdown" else "builtin.text"
    override val version: String = "1"

    override fun supports(displayName: String, mimeType: String?): Boolean {
        val name = displayName.lowercase()
        return when (format) {
            VaultExtractionFormat.MARKDOWN -> name.endsWith(".md") || name.endsWith(".markdown")
            VaultExtractionFormat.PLAIN_TEXT -> name.endsWith(".txt") || mimeType == "text/plain"
            else -> false
        }
    }

    override suspend fun extract(
        source: VaultExtractionSource,
        input: InputStream,
        budget: VaultExtractionBudget
    ): VaultExtractionResult {
        val bounded = BudgetInputStream(input, budget.maxInputBytes)
        val reader = BufferedReader(InputStreamReader(bounded, StandardCharsets.UTF_8), 16 * 1024)
        val blocks = mutableListOf<VaultExtractedBlock>()
        var characters = 0L
        var line = 0L
        val started = System.nanoTime()
        var state = VaultExtractionState.COMPLETE
        try {
            while (true) {
                currentCoroutineContext().ensureActive()
                if (elapsedMillis(started) > budget.maxElapsedMillis) {
                    state = VaultExtractionState.RESOURCE_LIMITED
                    break
                }
                val value = reader.readLine() ?: break
                line++
                if (blocks.size.toLong() >= budget.maxRecords ||
                    value.length.toLong() > budget.maxOutputCharacters - characters
                ) {
                    state = VaultExtractionState.RESOURCE_LIMITED
                    break
                }
                characters += value.length
                if (value.isNotBlank()) {
                    blocks += VaultExtractedBlock(
                        type = if (format == VaultExtractionFormat.MARKDOWN) "markdown-line" else "text-line",
                        text = value,
                        location = VaultSourceLocation(lineStart = line, lineEnd = line)
                    )
                }
            }
        } catch (_: InputBudgetExceededException) {
            state = VaultExtractionState.RESOURCE_LIMITED
        }
        return VaultExtractionResult(
            source, format, id, version, state, blocks, bounded.bytesRead,
            warnings = if (state == VaultExtractionState.RESOURCE_LIMITED)
                listOf("Extraction stopped at an input, output, record, or time budget.") else emptyList()
        )
    }
}

private class DelimitedTextHandler(
    override val format: VaultExtractionFormat,
    private val delimiter: Char,
    private val suffix: String
) : VaultFormatHandler {
    override val id: String = "builtin.$suffix"
    override val version: String = "1"

    override fun supports(displayName: String, mimeType: String?): Boolean {
        val name = displayName.lowercase()
        return if (format == VaultExtractionFormat.CSV) name.endsWith(".csv") ||
            (mimeType == "text/csv" && !name.endsWith(".tsv"))
        else name.endsWith(".tsv") || mimeType == "text/tab-separated-values"
    }

    override suspend fun extract(
        source: VaultExtractionSource,
        input: InputStream,
        budget: VaultExtractionBudget
    ): VaultExtractionResult {
        val bounded = BudgetInputStream(input, budget.maxInputBytes)
        val reader = BufferedReader(InputStreamReader(bounded, StandardCharsets.UTF_8), 16 * 1024)
        val blocks = mutableListOf<VaultExtractedBlock>()
        var outputCharacters = 0L
        var line = 0L
        val started = System.nanoTime()
        var state = VaultExtractionState.COMPLETE
        var warning: String? = null
        try {
            while (true) {
                currentCoroutineContext().ensureActive()
                if (elapsedMillis(started) > budget.maxElapsedMillis) {
                    state = VaultExtractionState.RESOURCE_LIMITED
                    break
                }
                val raw = reader.readLine() ?: break
                line++
                // This bounded first implementation intentionally rejects multiline quoted
                // records instead of silently misrepresenting their row provenance.
                val fields = parseDelimitedRecord(raw, delimiter)
                if (fields == null) {
                    state = VaultExtractionState.PARTIAL
                    warning = "A quoted field spans multiple lines or the record is malformed; extraction stopped."
                    break
                }
                val recordText = fields.mapIndexed { index, value -> "column_${index + 1}: $value" }
                    .joinToString("\n")
                if (blocks.size.toLong() >= budget.maxRecords ||
                    recordText.length.toLong() > budget.maxOutputCharacters - outputCharacters
                ) {
                    state = VaultExtractionState.RESOURCE_LIMITED
                    break
                }
                outputCharacters += recordText.length
                if (fields.any { it.isNotBlank() }) {
                    blocks += VaultExtractedBlock(
                        type = "table-row",
                        text = recordText,
                        location = VaultSourceLocation(row = line, lineStart = line, lineEnd = line)
                    )
                }
            }
        } catch (_: InputBudgetExceededException) {
            state = VaultExtractionState.RESOURCE_LIMITED
        }
        return VaultExtractionResult(
            source, format, id, version, state, blocks, bounded.bytesRead,
            warnings = listOfNotNull(warning) + if (state == VaultExtractionState.RESOURCE_LIMITED)
                listOf("Extraction stopped at an input, output, record, or time budget.") else emptyList()
        )
    }
}

private fun parseDelimitedRecord(line: String, delimiter: Char): List<String>? {
    val fields = mutableListOf<String>()
    val field = StringBuilder()
    var quoted = false
    var index = 0
    while (index < line.length) {
        val char = line[index]
        when {
            char == '"' && quoted && index + 1 < line.length && line[index + 1] == '"' -> {
                field.append('"')
                index++
            }
            char == '"' -> quoted = !quoted
            char == delimiter && !quoted -> {
                fields += field.toString()
                field.setLength(0)
            }
            else -> field.append(char)
        }
        index++
    }
    if (quoted) return null
    fields += field.toString()
    return fields
}

private class BudgetInputStream(input: InputStream, private val maxBytes: Long) : FilterInputStream(input) {
    var bytesRead: Long = 0
        private set

    override fun read(): Int {
        val value = super.read()
        if (value >= 0) {
            if (bytesRead >= maxBytes) throw InputBudgetExceededException()
            bytesRead++
        }
        return value
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val remaining = maxBytes - bytesRead
        val allowed = minOf(length.toLong(), remaining.coerceAtLeast(0)).toInt()
        if (allowed == 0) {
            val extra = super.read()
            if (extra < 0) return -1
            throw InputBudgetExceededException()
        }
        val count = super.read(buffer, offset, allowed)
        if (count > 0) bytesRead += count
        return count
    }
}

private class InputBudgetExceededException : IllegalStateException()

private fun elapsedMillis(startedNanos: Long): Long =
    (System.nanoTime() - startedNanos) / 1_000_000L
