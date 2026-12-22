package com.irminsul.codex.domain.vault

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.BufferedReader
import java.io.FilterInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.PushbackInputStream
import java.nio.charset.StandardCharsets
import java.nio.charset.Charset
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipInputStream

/**
 * Small, dependency-free handlers for formats that can be analysed as bounded UTF-8 or BOM-marked UTF-16 text.
 * They emit bounded provenance-bearing blocks and never execute or resolve source content.
 */
object BuiltinVaultFormatHandlers {
    fun registry(): VaultFormatHandlerRegistry = VaultFormatHandlerRegistry(
        listOf(
            OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX),
            OpenXmlOfficeFormatHandler(VaultExtractionFormat.PPTX),
            StructuredTextHandler(VaultExtractionFormat.XML, setOf("xml"), setOf("application/xml", "text/xml"), "xml-source-line", "markup-source"),
            StructuredTextHandler(VaultExtractionFormat.YAML, setOf("yaml", "yml"), setOf("application/yaml", "text/yaml", "application/x-yaml"), "yaml-source-line", "configuration-source"),
            StructuredTextHandler(VaultExtractionFormat.TOML, setOf("toml"), setOf("application/toml", "text/toml"), "toml-source-line", "configuration-source"),
            StructuredTextHandler(VaultExtractionFormat.SQL, setOf("sql"), setOf("application/sql", "text/sql"), "sql-source-line", "sql-source"),
            StructuredTextHandler(VaultExtractionFormat.INI, setOf("ini", "cfg", "conf"), setOf("text/ini"), "ini-source-line", "configuration-source"),
            StructuredTextHandler(VaultExtractionFormat.PROPERTIES, setOf("properties"), setOf("text/x-java-properties"), "properties-source-line", "configuration-source"),
            StructuredTextHandler(VaultExtractionFormat.LOG, setOf("log"), setOf("text/x-log"), "log-line", "log-entry"),
            StructuredTextHandler(VaultExtractionFormat.SOURCE_CODE, setOf("kt", "kts", "java", "py", "rs", "js", "jsx", "ts", "tsx", "c", "h", "cc", "cpp", "hpp", "cs", "go", "rb", "php", "swift", "sh", "bash", "sql"), emptySet(), "source-code-line", "source-code"),
            ZipArchiveInspectionHandler(),
            PlainTextHandler(VaultExtractionFormat.MARKDOWN),
            PlainTextHandler(VaultExtractionFormat.PLAIN_TEXT)
        )
    )
}

private class PlainTextHandler(
    override val format: VaultExtractionFormat
) : VaultFormatHandler {
    override val id: String = if (format == VaultExtractionFormat.MARKDOWN) "builtin.markdown" else "builtin.text"
    override val version: String = "3"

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
        val pushback = PushbackInputStream(bounded, 4)
        val prefix = ByteArray(4)
        var prefixLength = 0
        try {
            while (prefixLength < prefix.size) {
                val read = pushback.read(prefix, prefixLength, prefix.size - prefixLength)
                if (read < 0) break
                prefixLength += read
            }
        } catch (_: InputBudgetExceededException) {
            pushback.close()
            return VaultExtractionResult(
                source, format, id, version, VaultExtractionState.RESOURCE_LIMITED,
                emptyList(), bounded.bytesRead,
                warnings = listOf("Text extraction stopped at the input-byte budget.")
            )
        }

        val encoding = detectTextEncoding(prefix, prefixLength)
        if (encoding == null) {
            pushback.close()
            return VaultExtractionResult(
                source, format, id, version, VaultExtractionState.FAILED,
                emptyList(), bounded.bytesRead,
                warnings = listOf("UTF-32 text is not supported; use UTF-8 or BOM-marked UTF-16.")
            )
        }
        val remainingPrefix = prefixLength - encoding.bomLength
        if (remainingPrefix > 0) {
            pushback.unread(prefix, encoding.bomLength, remainingPrefix)
        }
        val decoder = encoding.charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val reader = BufferedReader(InputStreamReader(pushback, decoder), 16 * 1024)
        val blocks = mutableListOf<VaultExtractedBlock>()
        var characters = 0L
        var line = 0L
        val started = System.nanoTime()
        val lineReader = BudgetedLineReader(reader, budget.maxLineCharacters, budget.maxElapsedMillis, started)
        var state = VaultExtractionState.COMPLETE
        var warning: String? = null
        try {
            reader.use {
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
            }
        } catch (_: InputBudgetExceededException) {
            state = VaultExtractionState.RESOURCE_LIMITED
        } catch (_: ExtractionLineLimitException) {
            state = VaultExtractionState.RESOURCE_LIMITED
        } catch (_: CharacterCodingException) {
            state = if (blocks.isEmpty()) VaultExtractionState.FAILED else VaultExtractionState.PARTIAL
            warning = "Text contains malformed ${encoding.label} data; replacement characters were not inserted."
        }
        val warnings = buildList {
            if (state == VaultExtractionState.RESOURCE_LIMITED) {
                add("Extraction stopped at an input, output, record, or time budget.")
            }
            warning?.let { add(it) }
        }
        return VaultExtractionResult(
            source, format, id, version, state, blocks, bounded.bytesRead,
            warnings = warnings
        )
    }

    private data class TextEncoding(val charset: Charset, val bomLength: Int, val label: String)

    private fun detectTextEncoding(prefix: ByteArray, length: Int): TextEncoding? {
        fun byte(index: Int) = prefix[index].toInt() and 0xff
        if (length >= 4 && (
            (byte(0) == 0xff && byte(1) == 0xfe && byte(2) == 0x00 && byte(3) == 0x00) ||
            (byte(0) == 0x00 && byte(1) == 0x00 && byte(2) == 0xfe && byte(3) == 0xff)
        )) return null
        if (length >= 3 && byte(0) == 0xef && byte(1) == 0xbb && byte(2) == 0xbf) {
            return TextEncoding(StandardCharsets.UTF_8, 3, "UTF-8")
        }
        if (length >= 2 && byte(0) == 0xff && byte(1) == 0xfe) {
            return TextEncoding(StandardCharsets.UTF_16LE, 2, "UTF-16LE")
        }
        if (length >= 2 && byte(0) == 0xfe && byte(1) == 0xff) {
            return TextEncoding(StandardCharsets.UTF_16BE, 2, "UTF-16BE")
        }
        return TextEncoding(StandardCharsets.UTF_8, 0, "UTF-8")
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


