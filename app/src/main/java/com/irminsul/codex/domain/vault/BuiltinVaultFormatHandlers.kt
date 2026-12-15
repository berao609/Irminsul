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
            XlsxVaultFormatHandler(),
            HtmlVaultFormatHandler(),
            CssVaultFormatHandler(),
            JsonVaultFormatHandler(),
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
                    warning = "A multiline quoted field or malformed record was detected; extraction stopped."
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


private class JsonVaultFormatHandler : VaultFormatHandler {
    override val id = "builtin.json"
    override val version = "1"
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
            parseValue("$path/$index", depth)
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

    private fun readString(): String {
        val out = StringBuilder()
        while (true) {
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
            if (out.length.toLong() > budget.maxOutputCharacters) {
                throw JsonExtractionLimitException("A JSON string exceeds the output-character budget.")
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

    private fun skipWhitespace() {
        while (true) {
            val value = readChar()
            if (value < 0) return
            if (value.toChar() !in charArrayOf(' ', '\n', '\r', '\t')) {
                reader.unread(value)
                return
            }
        }
    }

    private fun consumeIf(expected: Char): Boolean {
        val value = readChar()
        if (value == expected.code) return true
        if (value >= 0) reader.unread(value)
        return false
    }

    private fun readChar(): Int = reader.read()

    private fun escapePointer(value: String): String = value.replace("~", "~0").replace("/", "~1")
}
