package com.irminsul.codex.domain.vault

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.BufferedReader
import java.io.FilterInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.PushbackInputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream

/**
 * Small, dependency-free handlers for formats that can be analysed as UTF-8 text.
 * They emit bounded provenance-bearing blocks and never execute or resolve source content.
 */
object BuiltinVaultFormatHandlers {
    fun registry(): VaultFormatHandlerRegistry = VaultFormatHandlerRegistry(
        listOf(
            XlsxVaultFormatHandler(),
            OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX),
            OpenXmlOfficeFormatHandler(VaultExtractionFormat.PPTX),
            HtmlVaultFormatHandler(),
            CssVaultFormatHandler(),
            JsonVaultFormatHandler(),
            JsonLinesHandler(),
            StructuredTextHandler(VaultExtractionFormat.XML, setOf("xml"), setOf("application/xml", "text/xml"), "xml-source-line", "markup-source"),
            StructuredTextHandler(VaultExtractionFormat.YAML, setOf("yaml", "yml"), setOf("application/yaml", "text/yaml", "application/x-yaml"), "yaml-source-line", "configuration-source"),
            StructuredTextHandler(VaultExtractionFormat.TOML, setOf("toml"), setOf("application/toml", "text/toml"), "toml-source-line", "configuration-source"),
            StructuredTextHandler(VaultExtractionFormat.SQL, setOf("sql"), setOf("application/sql", "text/sql"), "sql-source-line", "sql-source"),
            StructuredTextHandler(VaultExtractionFormat.INI, setOf("ini", "cfg", "conf"), setOf("text/ini"), "ini-source-line", "configuration-source"),
            StructuredTextHandler(VaultExtractionFormat.PROPERTIES, setOf("properties"), setOf("text/x-java-properties"), "properties-source-line", "configuration-source"),
            StructuredTextHandler(VaultExtractionFormat.LOG, setOf("log"), setOf("text/x-log"), "log-line", "log-entry"),
            StructuredTextHandler(VaultExtractionFormat.SOURCE_CODE, setOf("kt", "kts", "java", "py", "rs", "js", "jsx", "ts", "tsx", "c", "h", "cc", "cpp", "hpp", "cs", "go", "rb", "php", "swift", "sh", "bash", "sql"), emptySet(), "source-code-line", "source-code"),
            ZipArchiveInspectionHandler(),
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
    override val version: String = "2"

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
        val lineReader = BudgetedLineReader(reader, budget.maxLineCharacters, budget.maxElapsedMillis, started)
        var state = VaultExtractionState.COMPLETE
        try {
            while (true) {
                currentCoroutineContext().ensureActive()
                if (elapsedMillis(started) > budget.maxElapsedMillis) {
                    state = VaultExtractionState.RESOURCE_LIMITED
                    break
                }
                val value = lineReader.readLine() ?: break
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
        } catch (_: ExtractionLineLimitException) {
            state = VaultExtractionState.RESOURCE_LIMITED
        }
        return VaultExtractionResult(
            source, format, id, version, state, blocks, bounded.bytesRead,
            warnings = if (state == VaultExtractionState.RESOURCE_LIMITED)
                listOf("Extraction stopped at an input, output, record, or time budget.") else emptyList()
        )
    }
}


/**
 * Bounded line-preserving extraction for structured source formats without executing or
 * resolving them. YAML anchors, XML entities, SQL statements, and config directives remain inert.
 */
private class StructuredTextHandler(
    override val format: VaultExtractionFormat,
    private val extensions: Set<String>,
    private val mimeTypes: Set<String>,
    private val blockType: String,
    private val semanticRole: String
) : VaultFormatHandler {
    override val id: String = "builtin.${format.name.lowercase()}"
    override val version: String = "2"

    override fun supports(displayName: String, mimeType: String?): Boolean {
        val extension = displayName.substringAfterLast('.', "").lowercase()
        return extension in extensions || mimeType?.lowercase()?.let { it in mimeTypes } == true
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
        val lineReader = BudgetedLineReader(reader, budget.maxLineCharacters, budget.maxElapsedMillis, started)
        var state = VaultExtractionState.COMPLETE
        try {
            reader.use {
                while (true) {
                    currentCoroutineContext().ensureActive()
                    if (elapsedMillis(started) > budget.maxElapsedMillis) {
                        state = VaultExtractionState.RESOURCE_LIMITED
                        break
                    }
                    val raw = lineReader.readLine() ?: break
                    line++
                    val value = if (line == 1L) raw.removePrefix("\uFEFF") else raw
                    if (blocks.size.toLong() >= budget.maxRecords ||
                        value.length.toLong() > minOf(1_000_000L, budget.maxOutputCharacters - characters)
                    ) {
                        state = VaultExtractionState.RESOURCE_LIMITED
                        break
                    }
                    characters += value.length
                    if (value.isNotBlank()) {
                        blocks += VaultExtractedBlock(
                            type = blockType,
                            text = value,
                            location = VaultSourceLocation(lineStart = line, lineEnd = line),
                            readingOrder = blocks.size,
                            semanticRole = semanticRole,
                            recognitionMethod = "line-preserving-source"
                        )
                    }
                }
            }
        } catch (_: InputBudgetExceededException) {
            state = VaultExtractionState.RESOURCE_LIMITED
        } catch (_: ExtractionLineLimitException) {
            state = VaultExtractionState.RESOURCE_LIMITED
        }
        return VaultExtractionResult(
            source, format, id, version, state, blocks, bounded.bytesRead,
            warnings = if (state == VaultExtractionState.RESOURCE_LIMITED)
                listOf("Structured-source extraction stopped at an input, output, record, or time budget.")
            else emptyList()
        )
    }
}

/** Parses newline-delimited JSON one record at a time and preserves source line provenance. */
private class JsonLinesHandler : VaultFormatHandler {
    override val id = "builtin.jsonl"
    override val version = "2"
    override val format = VaultExtractionFormat.JSONL

    override fun supports(displayName: String, mimeType: String?): Boolean {
        val name = displayName.lowercase()
        return name.endsWith(".jsonl") || name.endsWith(".ndjson") ||
            mimeType in setOf("application/x-ndjson", "application/jsonl")
    }

    override suspend fun extract(
        source: VaultExtractionSource,
        input: InputStream,
        budget: VaultExtractionBudget
    ): VaultExtractionResult {
        val bounded = BudgetInputStream(input, budget.maxInputBytes)
        val reader = BufferedReader(InputStreamReader(bounded, StandardCharsets.UTF_8), 16 * 1024)
        val blocks = mutableListOf<VaultExtractedBlock>()
        val warnings = mutableListOf<String>()
        var outputCharacters = 0L
        var line = 0L
        val started = System.nanoTime()
        val lineReader = BudgetedLineReader(reader, budget.maxLineCharacters, budget.maxElapsedMillis, started)
        var state = VaultExtractionState.COMPLETE
        try {
            reader.use {
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val remainingTime = budget.maxElapsedMillis - elapsedMillis(started)
                    if (remainingTime <= 0 || blocks.size.toLong() >= budget.maxRecords ||
                        outputCharacters >= budget.maxOutputCharacters
                    ) {
                        state = VaultExtractionState.RESOURCE_LIMITED
                        break
                    }
                    val raw = lineReader.readLine() ?: break
                    line++
                    val value = if (line == 1L) raw.removePrefix("\uFEFF") else raw
                    if (value.isBlank()) continue
                    if (value.length.toLong() > minOf(1_000_000L, budget.maxOutputCharacters - outputCharacters)) {
                        state = VaultExtractionState.RESOURCE_LIMITED
                        warnings += "JSONL line $line exceeds the single-record character budget."
                        break
                    }
                    val remainingRecords = budget.maxRecords - blocks.size
                    val lineBudget = budget.copy(
                        maxOutputCharacters = (budget.maxOutputCharacters - outputCharacters).coerceAtLeast(1),
                        maxRecords = remainingRecords.coerceAtLeast(1),
                        maxElapsedMillis = remainingTime
                    )
                    val parser = JsonStreamParser(java.io.StringReader(value), lineBudget)
                    try {
                        val parsed = parser.parse()
                        val located = parsed.map { block ->
                            block.copy(
                                location = (block.location ?: VaultSourceLocation()).copy(
                                    lineStart = line,
                                    lineEnd = line
                                ),
                                readingOrder = blocks.size + (block.readingOrder ?: 0)
                            )
                        }
                        val addedCharacters = located.sumOf { block ->
                            block.text.length.toLong() + block.alternateRepresentations.values.sumOf { it.length.toLong() }
                        }
                        if (located.size.toLong() > budget.maxRecords - blocks.size ||
                            addedCharacters > budget.maxOutputCharacters - outputCharacters
                        ) {
                            state = VaultExtractionState.RESOURCE_LIMITED
                            break
                        }
                        blocks += located
                        outputCharacters += addedCharacters
                        warnings += parser.warnings
                    } catch (error: JsonExtractionLimitException) {
                        blocks += parser.blocks.map { it.copy(
                            location = (it.location ?: VaultSourceLocation()).copy(lineStart = line, lineEnd = line)
                        ) }
                        warnings += "JSONL line $line: ${error.message ?: "record budget reached"}"
                        state = VaultExtractionState.RESOURCE_LIMITED
                        break
                    } catch (error: IllegalArgumentException) {
                        if (warnings.size >= JSONL_MAX_WARNINGS) {
                            state = VaultExtractionState.RESOURCE_LIMITED
                            break
                        }
                        warnings += "JSONL line $line is invalid: ${error.message ?: "invalid JSON"}"
                        state = VaultExtractionState.PARTIAL
                    }
                }
            }
        } catch (_: InputBudgetExceededException) {
            state = VaultExtractionState.RESOURCE_LIMITED
        } catch (error: ExtractionLineLimitException) {
            state = VaultExtractionState.RESOURCE_LIMITED
            warnings += error.message ?: "JSONL line scanning reached a resource budget."
        }
        return VaultExtractionResult(
            source, format, id, version, state, blocks, bounded.bytesRead,
            warnings = warnings + if (state == VaultExtractionState.RESOURCE_LIMITED)
                listOf("JSONL extraction stopped at an input, output, record, or time budget.")
            else emptyList()
        )
    }
}

/**
 * Inspects ZIP archive structure without extracting files or executing archive content.
 * Every entry is streamed through independent compressed-input and expanded-byte budgets.
 */
private class ZipArchiveInspectionHandler : VaultFormatHandler {
    override val id = "builtin.zip-inspection"
    override val version = "1"
    override val format = VaultExtractionFormat.ARCHIVE

    override fun supports(displayName: String, mimeType: String?): Boolean =
        displayName.endsWith(".zip", ignoreCase = true) ||
            mimeType?.lowercase() in setOf("application/zip", "application/x-zip-compressed")

    override suspend fun extract(
        source: VaultExtractionSource,
        input: InputStream,
        budget: VaultExtractionBudget
    ): VaultExtractionResult {
        val bounded = BudgetInputStream(input, budget.maxInputBytes)
        val blocks = mutableListOf<VaultExtractedBlock>()
        val warnings = mutableListOf<String>()
        val names = mutableSetOf<String>()
        var expandedTotal = 0L
        var entryCount = 0
        var outputCharacters = 0L
        var state = VaultExtractionState.COMPLETE
        val started = System.nanoTime()
        var prefixed: PushbackInputStream? = null

        try {
            val archiveInput = PushbackInputStream(bounded, 4)
            prefixed = archiveInput
            val signature = ByteArray(4)
            val signatureBytes = archiveInput.read(signature)
            if (signatureBytes != 4 || !isZipSignature(signature)) {
                archiveInput.close()
                return VaultExtractionResult(
                    source, format, id, version, VaultExtractionState.INVALID, emptyList(),
                    bounded.bytesRead, listOf("The file does not contain a supported ZIP signature.")
                )
            }
            archiveInput.unread(signature)
            ZipInputStream(archiveInput, StandardCharsets.UTF_8).use { archive ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    if (elapsedMillis(started) > budget.maxElapsedMillis) {
                        state = VaultExtractionState.RESOURCE_LIMITED
                        warnings += "Archive inspection reached its time budget."
                        break
                    }
                    val entry = archive.nextEntry ?: break
                    entryCount++
                    if (entryCount > budget.maxArchiveEntries || blocks.size.toLong() >= budget.maxRecords) {
                        state = VaultExtractionState.RESOURCE_LIMITED
                        warnings += "Archive inspection reached its entry or record budget."
                        break
                    }

                    val safeName = entry.name.replace("\\", "/")
                    val segments = safeName.split("/")
                    val unsafe = safeName.startsWith("/") || safeName.startsWith("//") ||
                        Regex("^[A-Za-z]:").containsMatchIn(safeName) ||
                        segments.any { it == ".." || it == "." } ||
                        safeName.any { it == '\u0000' || it.code < 0x20 }
                    val unique = names.add(safeName)
                    if (unsafe) warnings += "Skipped unsafe archive entry path at entry $entryCount."
                    if (!unique) warnings += "Skipped duplicate archive entry at entry $entryCount."

                    var entryBytes = 0L
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        if (elapsedMillis(started) > budget.maxElapsedMillis) {
                            state = VaultExtractionState.RESOURCE_LIMITED
                            break
                        }
                        val count = archive.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        if (count.toLong() > budget.maxArchiveEntryBytes - entryBytes ||
                            count.toLong() > budget.maxArchiveExpandedBytes - expandedTotal
                        ) {
                            state = VaultExtractionState.RESOURCE_LIMITED
                            warnings += "Archive inspection stopped at an entry or expanded-byte budget."
                            break
                        }
                        entryBytes += count
                        expandedTotal += count
                    }
                    if (state == VaultExtractionState.RESOURCE_LIMITED) break

                    if (!unsafe && unique) {
                        val escapedName = safeName.replace("\n", "\\n").replace("\r", "\\r")
                        val description = "path=$escapedName; directory=${entry.isDirectory}; expandedBytes=$entryBytes; declaredBytes=${entry.size}; compressedBytes=${entry.compressedSize}"
                        if (description.length.toLong() > budget.maxOutputCharacters - outputCharacters) {
                            state = VaultExtractionState.RESOURCE_LIMITED
                            warnings += "Archive inspection reached its output-character budget."
                            break
                        }
                        outputCharacters += description.length
                        blocks += VaultExtractedBlock(
                            type = "archive-entry",
                            text = description,
                            location = VaultSourceLocation(selector = safeName),
                            readingOrder = blocks.size,
                            semanticRole = "archive-metadata",
                            recognitionMethod = "bounded-zip-directory-inspection"
                        )
                    }
                }
            }
        } catch (_: InputBudgetExceededException) {
            runCatching { prefixed?.close() }
            state = VaultExtractionState.RESOURCE_LIMITED
            warnings += "Archive inspection reached its compressed-input budget."
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            runCatching { prefixed?.close() }
            throw cancelled
        } catch (error: Exception) {
            runCatching { prefixed?.close() }
            state = if (blocks.isEmpty()) VaultExtractionState.INVALID else VaultExtractionState.PARTIAL
            warnings += "Archive inspection stopped because the ZIP structure is invalid or unsupported."
        }

        if (state == VaultExtractionState.COMPLETE) {
            state = VaultExtractionState.PARTIAL
            warnings += "Local ZIP entries were inspected; central-directory completeness was not verified."
        }
        return VaultExtractionResult(
            source, format, id, version, state, blocks, bounded.bytesRead, warnings
        )
    }
}

private fun isZipSignature(bytes: ByteArray): Boolean =
    bytes.contentEquals(byteArrayOf(0x50, 0x4b, 0x03, 0x04)) ||
        bytes.contentEquals(byteArrayOf(0x50, 0x4b, 0x05, 0x06))

private class DelimitedTextHandler(
    override val format: VaultExtractionFormat,
    private val delimiter: Char,
    private val suffix: String
) : VaultFormatHandler {
    override val id: String = "builtin.$suffix"
    override val version: String = "3"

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
        val reader = java.io.PushbackReader(
            BufferedReader(InputStreamReader(bounded, StandardCharsets.UTF_8), 16 * 1024), 1
        )
        val blocks = mutableListOf<VaultExtractedBlock>()
        val fields = mutableListOf<String>()
        val field = StringBuilder()
        val maxRecordCharacters = minOf(1_000_000L, budget.maxOutputCharacters, budget.maxLineCharacters)
            .coerceAtLeast(1).toInt()
        var outputCharacters = 0L
        var recordCharacters = 0
        var line = 1L
        var recordStartLine = 1L
        var rowNumber = 0L
        var quoted = false
        var afterQuote = false
        var recordStarted = false
        var charactersRead = 0L
        val started = System.nanoTime()
        var state = VaultExtractionState.COMPLETE
        var warning: String? = null

        fun finishRecord(endLine: Long): Boolean {
            fields += field.toString()
            rowNumber++
            val recordText = fields.mapIndexed { index, value ->
                "column_${index + 1}: $value"
            }.joinToString("\n")
            if (rowNumber > budget.maxRecords ||
                recordText.length.toLong() > budget.maxOutputCharacters - outputCharacters
            ) {
                state = VaultExtractionState.RESOURCE_LIMITED
                return false
            }
            outputCharacters += recordText.length
            if (fields.any { it.isNotBlank() }) {
                blocks += VaultExtractedBlock(
                    type = "table-row",
                    text = recordText,
                    location = VaultSourceLocation(
                        row = rowNumber,
                        lineStart = recordStartLine,
                        lineEnd = endLine
                    )
                )
            }
            fields.clear()
            field.setLength(0)
            recordCharacters = 0
            recordStarted = false
            afterQuote = false
            recordStartLine = endLine + 1
            return true
        }

        try {
            while (true) {
                if (charactersRead % 4096L == 0L) {
                    currentCoroutineContext().ensureActive()
                    if (elapsedMillis(started) > budget.maxElapsedMillis) {
                        state = VaultExtractionState.RESOURCE_LIMITED
                        break
                    }
                }
                val next = reader.read()
                if (next < 0) {
                    if (quoted) {
                        state = VaultExtractionState.PARTIAL
                        warning = "An unterminated quoted field was detected; the final record was not emitted."
                    } else if (recordStarted || fields.isNotEmpty() || field.isNotEmpty()) {
                        if (!finishRecord(line)) break
                    }
                    break
                }
                charactersRead++
                val char = next.toChar()
                if (charactersRead == 1L && char == '\uFEFF') continue
                if (char == '\r' || char == '\n') {
                    if (char == '\r') {
                        val following = reader.read()
                        if (following >= 0 && following != '\n'.code) reader.unread(following)
                    }
                    if (quoted) {
                        field.append('\n')
                        recordCharacters++
                        if (recordCharacters > maxRecordCharacters) {
                            state = VaultExtractionState.RESOURCE_LIMITED
                            break
                        }
                    } else {
                        if (!finishRecord(line)) break
                    }
                    line++
                    continue
                }

                when {
                    quoted && char == '"' -> {
                        val following = reader.read()
                        if (following == '"'.code) {
                            field.append('"')
                            recordCharacters++
                            charactersRead++
                        } else {
                            quoted = false
                            afterQuote = true
                            if (following >= 0) reader.unread(following)
                        }
                    }
                    quoted -> {
                        field.append(char)
                        recordCharacters++
                    }
                    afterQuote && char == delimiter -> {
                        fields += field.toString()
                        field.setLength(0)
                        afterQuote = false
                        recordStarted = true
                        recordCharacters++
                    }
                    afterQuote -> {
                        state = VaultExtractionState.PARTIAL
                        warning = "Unexpected content after a closing quote; the current record was not emitted."
                        break
                    }
                    char == delimiter -> {
                        fields += field.toString()
                        field.setLength(0)
                        recordStarted = true
                        recordCharacters++
                    }
                    char == '"' && field.isEmpty() -> {
                        quoted = true
                        recordStarted = true
                        recordCharacters++
                    }
                    char == '"' -> {
                        state = VaultExtractionState.PARTIAL
                        warning = "A quote appeared inside an unquoted field; the current record was not emitted."
                        break
                    }
                    else -> {
                        field.append(char)
                        recordStarted = true
                        recordCharacters++
                    }
                }
                if (recordCharacters > maxRecordCharacters) {
                    state = VaultExtractionState.RESOURCE_LIMITED
                    break
                }
            }
        } catch (_: InputBudgetExceededException) {
            state = VaultExtractionState.RESOURCE_LIMITED
        } finally {
            runCatching { reader.close() }
        }
        return VaultExtractionResult(
            source, format, id, version, state, blocks, bounded.bytesRead,
            warnings = listOfNotNull(warning) + if (state == VaultExtractionState.RESOURCE_LIMITED)
                listOf("Delimited-text extraction stopped at an input, record, output, or time budget.")
            else emptyList()
        )
    }
}


private class ExtractionLineLimitException(message: String) : IllegalStateException(message)

/** Reads one line without allowing readLine() to allocate an unbounded intermediate string. */
private class BudgetedLineReader(
    private val reader: BufferedReader,
    private val maxCharacters: Long,
    private val maxElapsedMillis: Long,
    private val startedNanos: Long
) {
    suspend fun readLine(): String? {
        val value = StringBuilder(minOf(maxCharacters, 8_192L).toInt())
        var consumed = false
        while (true) {
            if (value.length > 0 && value.length % 4096 == 0) {
                currentCoroutineContext().ensureActive()
                if (elapsedMillis(startedNanos) > maxElapsedMillis) {
                    throw ExtractionLineLimitException("Line scanning exceeded the elapsed-time budget.")
                }
            }
            val next = reader.read()
            if (next < 0) return if (consumed) value.toString() else null
            consumed = true
            when (next.toChar()) {
                '\n' -> return value.toString()
                '\r' -> {
                    reader.mark(1)
                    val following = reader.read()
                    if (following >= 0 && following != '\n'.code) reader.reset()
                    return value.toString()
                }
                else -> {
                    if (value.length.toLong() >= maxCharacters) throw ExtractionLineLimitException("A line exceeded the configured line-character budget.")
                    value.append(next.toChar())
                }
            }
        }
    }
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


private class JsonVaultFormatHandler : VaultFormatHandler {
    override val id = "builtin.json"
    override val version = "2"
    override val format = VaultExtractionFormat.JSON

    override fun supports(displayName: String, mimeType: String?): Boolean =
        displayName.endsWith(".json", ignoreCase = true) || mimeType == "application/json"

    override suspend fun extract(
        source: VaultExtractionSource,
        input: InputStream,
        budget: VaultExtractionBudget
    ): VaultExtractionResult {
        val bounded = BudgetInputStream(input, budget.maxInputBytes)
        val parser = JsonStreamParser(
            InputStreamReader(bounded, StandardCharsets.UTF_8),
            budget
        )
        return try {
            val blocks = parser.parse()
            VaultExtractionResult(
                source, format, id, version, parser.state, blocks, bounded.bytesRead,
                warnings = parser.warnings
            )
        } catch (_: InputBudgetExceededException) {
            VaultExtractionResult(
                source, format, id, version, VaultExtractionState.RESOURCE_LIMITED,
                parser.blocks, bounded.bytesRead,
                warnings = parser.warnings + "JSON extraction reached the input byte budget."
            )
        } catch (error: JsonExtractionLimitException) {
            VaultExtractionResult(
                source, format, id, version, VaultExtractionState.RESOURCE_LIMITED,
                parser.blocks, bounded.bytesRead,
                warnings = parser.warnings + (error.message ?: "JSON extraction reached a resource budget.")
            )
        } catch (error: IllegalArgumentException) {
            VaultExtractionResult(
                source, format, id, version, VaultExtractionState.INVALID,
                parser.blocks, bounded.bytesRead,
                warnings = parser.warnings + (error.message ?: "The JSON document is invalid.")
            )
        }
    }
}

private const val JSONL_MAX_WARNINGS = 100

private class JsonExtractionLimitException(message: String) : IllegalStateException(message)

private class JsonStreamParser(
    input: java.io.Reader,
    private val budget: VaultExtractionBudget
) {
    private val reader = java.io.PushbackReader(input, 1)
    val blocks = mutableListOf<VaultExtractedBlock>()
    val warnings = mutableListOf<String>()
    var state = VaultExtractionState.COMPLETE
        private set
    private var outputCharacters = 0L
    private val started = System.nanoTime()

    suspend fun parse(): List<VaultExtractedBlock> {
        skipWhitespace()
        parseValue("", 0)
        skipWhitespace()
        require(readChar() == -1) { "Unexpected content after the JSON value." }
        return blocks
    }

    private suspend fun parseValue(path: String, depth: Int) {
        currentCoroutineContext().ensureActive()
        if (elapsedMillis(started) > budget.maxElapsedMillis) {
            throw JsonExtractionLimitException("JSON extraction reached its time budget.")
        }
        if (depth > budget.maxNestingDepth) {
            throw JsonExtractionLimitException("JSON extraction reached its nesting-depth budget.")
        }
        skipWhitespace()
        when (val next = readChar()) {
            '{'.code -> parseObject(path, depth + 1)
            '['.code -> parseArray(path, depth + 1)
            '"'.code -> emit(path, "string", readString())
            't'.code -> { readLiteral("rue"); emit(path, "boolean", "true") }
            'f'.code -> { readLiteral("alse"); emit(path, "boolean", "false") }
            'n'.code -> { readLiteral("ull"); emit(path, "null", "null") }
            -1 -> throw IllegalArgumentException("Unexpected end of JSON input.")
            else -> {
                val char = next.toChar()
                if (char == '-' || char.isDigit()) emit(path, "number", readNumber(char))
                else throw IllegalArgumentException("Unexpected token in JSON input.")
            }
        }
    }

    private suspend fun parseObject(path: String, depth: Int) {
        skipWhitespace()
        if (consumeIf('}')) return
        while (true) {
            skipWhitespace()
            require(readChar() == '"'.code) { "A JSON object key must be a string." }
            val key = readString()
            skipWhitespace()
            require(readChar() == ':'.code) { "A JSON object key must be followed by a colon." }
            val child = "$path/${escapePointer(key)}"
            enforcePathBudget(child)
            parseValue(child, depth)
            skipWhitespace()
            if (consumeIf('}')) return
            require(readChar() == ','.code) { "A JSON object entry must end with a comma or closing brace." }
        }
    }

    private suspend fun parseArray(path: String, depth: Int) {
        skipWhitespace()
        if (consumeIf(']')) return
        var index = 0
        while (true) {
            val child = "$path/$index"
            enforcePathBudget(child)
            parseValue(child, depth)
            index++
            skipWhitespace()
            if (consumeIf(']')) return
            require(readChar() == ','.code) { "A JSON array entry must end with a comma or closing bracket." }
        }
    }

    private fun emit(path: String, type: String, value: String) {
        val pointer = path.ifEmpty { "/" }
        val rendered = "$pointer [$type]: $value"
        if (blocks.size.toLong() >= budget.maxRecords ||
            rendered.length.toLong() > budget.maxOutputCharacters - outputCharacters
        ) throw JsonExtractionLimitException("JSON extraction reached its output or record budget.")
        outputCharacters += rendered.length
        blocks += VaultExtractedBlock(
            type = "json-$type",
            text = rendered,
            location = VaultSourceLocation(selector = pointer)
        )
    }

    private suspend fun readString(): String {
        val out = StringBuilder()
        while (true) {
            if (out.length > 0 && out.length % 4096 == 0) {
                currentCoroutineContext().ensureActive()
                if (elapsedMillis(started) > budget.maxElapsedMillis) {
                    throw JsonExtractionLimitException("JSON string scanning reached the time budget.")
                }
            }
            val value = readChar()
            require(value >= 0) { "Unterminated JSON string." }
            when (value.toChar()) {
                '"' -> return out.toString()
                '\\' -> {
                    val escaped = readChar()
                    require(escaped >= 0) { "Incomplete JSON escape." }
                    when (escaped.toChar()) {
                        '"', '\\', '/' -> out.append(escaped.toChar())
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000c')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'u' -> {
                            val hex = CharArray(4) {
                                val digit = readChar()
                                require(digit >= 0) { "Incomplete Unicode escape." }
                                digit.toChar()
                            }
                            val decoded = hex.concatToString().toIntOrNull(16)
                                ?: throw IllegalArgumentException("Invalid Unicode escape.")
                            out.append(decoded.toChar())
                        }
                        else -> throw IllegalArgumentException("Invalid JSON escape.")
                    }
                }
                else -> {
                    require(value >= 0x20) { "A JSON string contains an unescaped control character." }
                    out.append(value.toChar())
                }
            }
            if (out.length.toLong() > budget.maxTokenCharacters) {
                throw JsonExtractionLimitException("A JSON string or object key exceeds the token-character budget.")
            }
        }
    }

    private fun readNumber(first: Char): String {
        val out = StringBuilder().append(first)
        while (true) {
            val value = readChar()
            if (value < 0) break
            val char = value.toChar()
            if (char.isDigit() || char in ".eE+-") out.append(char)
            else {
                reader.unread(value)
                break
            }
            if (out.length > 128) throw IllegalArgumentException("A JSON number token is too long.")
        }
        val number = out.toString()
        require(Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?").matches(number)) {
            "Invalid JSON number."
        }
        return number
    }

    private fun readLiteral(suffix: String) {
        suffix.forEach { expected ->
            require(readChar() == expected.code) { "Invalid JSON literal." }
        }
    }

    private suspend fun skipWhitespace() {
        var scanned = 0L
        while (true) {
            if (scanned > 0 && scanned % 4096L == 0L) {
                currentCoroutineContext().ensureActive()
                if (elapsedMillis(started) > budget.maxElapsedMillis) {
                    throw JsonExtractionLimitException("JSON whitespace scanning reached the time budget.")
                }
            }
            val value = readChar()
            if (value < 0) return
            if (value.toChar() !in charArrayOf(' ', '\n', '\r', '\t')) {
                reader.unread(value)
                return
            }
            scanned++
        }
    }

    private fun consumeIf(expected: Char): Boolean {
        val value = readChar()
        if (value == expected.code) return true
        if (value >= 0) reader.unread(value)
        return false
    }

    private fun enforcePathBudget(path: String) {
        if (path.length > budget.maxPathCharacters) {
            throw JsonExtractionLimitException("A JSON Pointer exceeds the configured path-character budget.")
        }
    }

    private fun readChar(): Int = reader.read()

    private fun escapePointer(value: String): String = value.replace("~", "~0").replace("/", "~1")
}
