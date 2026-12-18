package com.irminsul.codex.domain.vault

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

/**
 * Conservative XLSX reader. It reads only workbook metadata, shared strings, and worksheet
 * cell values/formulas. It never evaluates formulas, loads macros, follows external links,
 * or modifies the workbook. ZIP expansion and XML parsing are independently bounded.
 */
private class XlsxInputLimit : IllegalStateException()

private class XlsxInputBudgetStream(
    input: InputStream,
    private val maximum: Long
) : java.io.FilterInputStream(input) {
    private var count = 0L
    val bytesRead: Long get() = count
    override fun read(): Int {
        val value = super.read()
        if (value >= 0) {
            if (count >= maximum) throw XlsxInputLimit()
            count++
        }
        return value
    }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val remaining = maximum - count
        if (remaining <= 0) {
            val extra = super.read()
            if (extra < 0) return -1
            throw XlsxInputLimit()
        }
        val read = super.read(buffer, offset, minOf(length.toLong(), remaining).toInt())
        if (read > 0) count += read
        return read
    }
}

internal class XlsxVaultFormatHandler : VaultFormatHandler {
    override val id = "builtin.xlsx"
    override val version = "2"
    override val format = VaultExtractionFormat.XLSX

    override fun supports(displayName: String, mimeType: String?): Boolean =
        displayName.endsWith(".xlsx", true) ||
            mimeType == "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

    override suspend fun extract(
        source: VaultExtractionSource,
        input: InputStream,
        budget: VaultExtractionBudget
    ): VaultExtractionResult {
        val started = System.nanoTime()
        val job = currentCoroutineContext()[kotlinx.coroutines.Job]
        val entries = linkedMapOf<String, ByteArray>()
        val seenEntries = mutableSetOf<String>()
        var entryCount = 0
        val warnings = mutableListOf<String>()
        var expanded = 0L
        var selectedExpanded = 0L
        var state = VaultExtractionState.COMPLETE
        val maxExpanded = minOf(budget.maxArchiveExpandedBytes, safeMultiply(budget.maxInputBytes, 8))
        val maxSelected = minOf(budget.maxArchiveSelectedBytes, maxExpanded)
        val maxEntry = minOf(budget.maxArchiveEntryBytes, budget.maxInputBytes)
        val maxEntries = minOf(MAX_ENTRIES, budget.maxArchiveEntries)
        val compressedInput = XlsxInputBudgetStream(input, budget.maxInputBytes)
        val zip = ZipInputStream(compressedInput)
        try {
            while (true) {
                job?.ensureActive()
                if (elapsed(started) > budget.maxElapsedMillis) throw XlsxLimit("Workbook parsing reached its time budget.")
                val entry = zip.nextEntry ?: break
                val name = entry.name
                entryCount++
                if (entryCount > maxEntries) throw XlsxLimit("The workbook contains too many ZIP entries.")
                if (!seenEntries.add(name)) throw IllegalArgumentException("The workbook contains duplicate ZIP entries.")
                if (entry.isDirectory) {
                    zip.closeEntry()
                    continue
                }
                if (name.startsWith("/") || name.contains("\\") ||
                    name.split('/').any { it == ".." || it == "." } ||
                    name.count { it == '/' } > 8
                ) throw IllegalArgumentException("The workbook contains an unsafe ZIP entry path.")
                val relevant = name == "xl/workbook.xml" ||
                    name == "xl/_rels/workbook.xml.rels" ||
                    name == "xl/sharedStrings.xml" ||
                    (name.startsWith("xl/worksheets/") && name.endsWith(".xml"))
                if (relevant) {
                    val bytes = ByteArrayOutputStream()
                    val buffer = ByteArray(16 * 1024)
                    var entryBytes = 0L
                    while (true) {
                        job?.ensureActive()
                        if (elapsed(started) > budget.maxElapsedMillis) throw XlsxLimit("Workbook parsing reached its time budget.")
                        val count = zip.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        entryBytes += count
                        expanded += count
                        selectedExpanded += count
                        if (entryBytes > maxEntry || selectedExpanded > maxSelected || expanded > maxExpanded) {
                            throw XlsxLimit("Workbook selected or expanded content exceeded its resource budget.")
                        }
                        bytes.write(buffer, 0, count)
                    }
                    entries[name] = bytes.toByteArray()
                } else {
                    // Drain ignored package parts under the same expansion ceiling. No media,
                    // macros, external links, or embedded objects are retained or interpreted.
                    val buffer = ByteArray(16 * 1024)
                    var entryBytes = 0L
                    while (true) {
                        job?.ensureActive()
                        if (elapsed(started) > budget.maxElapsedMillis) throw XlsxLimit("Workbook parsing reached its time budget.")
                        val count = zip.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        entryBytes += count
                        expanded += count
                        if (entryBytes > maxEntry || expanded > maxExpanded) {
                            throw XlsxLimit("Workbook archive entry or expanded content exceeded its resource budget.")
                        }
                    }
                }
                zip.closeEntry()
            }
            // ZipInputStream can stop at the central-directory marker before the underlying
            // source reaches EOF. Drain the remaining bytes under the same budget so the
            // Android adapter can establish a SHA-256 revision for the complete original file.
            val trailing = ByteArray(16 * 1024)
            while (true) {
                job?.ensureActive()
                if (elapsed(started) > budget.maxElapsedMillis) throw XlsxLimit("Workbook final source verification reached its time budget.")
                val count = compressedInput.read(trailing)
                if (count < 0) break
            }
        } catch (_: XlsxInputLimit) {
            state = VaultExtractionState.RESOURCE_LIMITED
            warnings += "Workbook compressed input exceeded its byte budget."
        } catch (limit: XlsxLimit) {
            state = VaultExtractionState.RESOURCE_LIMITED
            warnings += limit.message ?: "Workbook resource budget reached."
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return result(source, VaultExtractionState.INVALID, compressedInput.bytesRead, error.message ?: "Workbook ZIP structure is invalid.")
        } finally {
            runCatching { zip.close() }
        }
        if (state != VaultExtractionState.COMPLETE) {
            return VaultExtractionResult(source, format, id, version, state, emptyList(), compressedInput.bytesRead, warnings)
        }
        val workbook = entries["xl/workbook.xml"]
            ?: return result(source, VaultExtractionState.INVALID, compressedInput.bytesRead, "The XLSX workbook metadata is missing.")
        val relationships = entries["xl/_rels/workbook.xml.rels"]
            ?: return result(source, VaultExtractionState.INVALID, compressedInput.bytesRead, "The XLSX worksheet relationships are missing.")
        return try {
            val rels = parseRelationships(relationships, started, budget, job)
            val sheets = parseSheets(workbook, started, budget, job)
            val shared = entries["xl/sharedStrings.xml"]?.let {
                parseSharedStrings(it, started, budget, job)
            }.orEmpty()
            val blocks = mutableListOf<VaultExtractedBlock>()
            var output = 0L
            var records = 0L
            for ((sheetName, relationId) in sheets) {
                job?.ensureActive()
                val path = rels[relationId]
                    ?: throw IllegalArgumentException("A worksheet relationship is missing.")
                val sheet = entries[path]
                    ?: throw IllegalArgumentException("A referenced worksheet is missing or unsupported.")
                val parsed = parseWorksheet(sheet, sheetName, shared, started, budget, job)
                for (cell in parsed) {
                    val rendered = buildString {
                        append(cell.reference).append(": ")
                        if (cell.formula != null) append("formula=").append(cell.formula).append("; ")
                        append(cell.value)
                    }
                    records++
                    output += rendered.length
                    if (records > budget.maxRecords || output > budget.maxOutputCharacters) {
                        throw XlsxLimit("Workbook output or record budget reached.")
                    }
                    blocks += VaultExtractedBlock(
                        type = "xlsx-cell",
                        text = rendered,
                        location = VaultSourceLocation(sheet = sheetName, cell = cell.reference),
                        semanticRole = if (cell.formula != null) "spreadsheet-formula" else "spreadsheet-value",
                        recognitionMethod = "xlsx-xml"
                    )
                }
            }
            VaultExtractionResult(source, format, id, version, VaultExtractionState.COMPLETE,
                blocks, compressedInput.bytesRead, warnings = listOf("Formula expressions are reported but never evaluated."))
        } catch (limit: XlsxLimit) {
            VaultExtractionResult(source, format, id, version, VaultExtractionState.RESOURCE_LIMITED,
                emptyList(), compressedInput.bytesRead, warnings = listOf(limit.message ?: "Workbook resource budget reached."))
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            result(source, VaultExtractionState.INVALID, compressedInput.bytesRead,
                error.message ?: "Workbook XML is malformed or unsupported.")
        }
    }

    private data class Cell(val reference: String, val value: String, val formula: String?)

    private fun parseRelationships(bytes: ByteArray, started: Long, budget: VaultExtractionBudget,
        job: kotlinx.coroutines.Job?): Map<String, String> {
        val values = linkedMapOf<String, String>()
        parseXml(bytes, started, budget, job, object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String, attrs: Attributes) {
                if (qName.substringAfter(':') != "Relationship") return
                val type = attrs.getValue("Type") ?: return
                // A workbook also links styles, themes, calculation chains, and metadata.
                // Only worksheet relationships are resolved by this read-only extractor.
                if (!type.endsWith("/worksheet", ignoreCase = true)) return
                val id = attrs.getValue("Id") ?: return
                val target = attrs.getValue("Target") ?: return
                if (attrs.getValue("TargetMode")?.equals("External", true) == true) return
                val normalized = normalizeTarget(target)
                if (values.put(id, normalized) != null) throw IllegalArgumentException("Duplicate worksheet relationship.")
            }
        })
        return values
    }

    private fun parseSheets(bytes: ByteArray, started: Long, budget: VaultExtractionBudget,
        job: kotlinx.coroutines.Job?): List<Pair<String, String>> {
        val sheets = mutableListOf<Pair<String, String>>()
        parseXml(bytes, started, budget, job, object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String, attrs: Attributes) {
                if (qName.substringAfter(':') == "sheet") {
                    val name = attrs.getValue("name") ?: return
                    val id = attrs.getValue("r:id") ?: attrs.getValue("id") ?: return
                    require(name.isNotBlank() && name.length <= 128)
                    sheets += name to id
                    if (sheets.size > MAX_SHEETS) throw XlsxLimit("Workbook has too many worksheets.")
                }
            }
        })
        return sheets
    }

    private fun parseSharedStrings(bytes: ByteArray, started: Long, budget: VaultExtractionBudget,
        job: kotlinx.coroutines.Job?): List<String> {
        val values = mutableListOf<String>()
        val current = StringBuilder()
        var inItem = false
        var inText = false
        parseXml(bytes, started, budget, job, object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String, attrs: Attributes) {
                when (qName.substringAfter(':')) {
                    "si" -> { inItem = true; current.setLength(0) }
                    "t" -> if (inItem) inText = true
                }
            }
            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (inItem && inText) {
                    if (current.length.toLong() + length > budget.maxOutputCharacters) throw XlsxLimit("Shared strings exceed the output budget.")
                    current.append(ch, start, length)
                }
            }
            override fun endElement(uri: String?, localName: String?, qName: String) {
                when (qName.substringAfter(':')) {
                    "t" -> inText = false
                    "si" -> {
                        if (values.size.toLong() >= budget.maxRecords) throw XlsxLimit("Shared strings exceed the record budget.")
                        values += current.toString()
                        inItem = false
                    }
                }
            }
        })
        return values
    }

    private fun parseWorksheet(bytes: ByteArray, sheet: String, shared: List<String>,
        started: Long, budget: VaultExtractionBudget, job: kotlinx.coroutines.Job?): List<Cell> {
        val cells = mutableListOf<Cell>()
        var inCell = false
        var reference = ""
        var type = ""
        var value = StringBuilder()
        var formula: String? = null
        var target: String? = null
        var inValue = false
        parseXml(bytes, started, budget, job, object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String, attrs: Attributes) {
                when (qName.substringAfter(':')) {
                    "c" -> {
                        inCell = true
                        reference = attrs.getValue("r") ?: ""
                        type = attrs.getValue("t") ?: ""
                        value = StringBuilder()
                        formula = null
                    }
                    "v" -> if (inCell) { value.setLength(0); target = "value"; inValue = true }
                    "f" -> if (inCell) { value.setLength(0); target = "formula"; inValue = true }
                    "t" -> if (inCell && type == "inlineStr") { target = "value"; inValue = true }
                }
            }
            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (inCell && inValue) {
                    if (value.length.toLong() + length > budget.maxOutputCharacters) throw XlsxLimit("A worksheet cell exceeds the output budget.")
                    value.append(ch, start, length)
                }
            }
            override fun endElement(uri: String?, localName: String?, qName: String) {
                when (qName.substringAfter(':')) {
                    "v", "f", "t" -> {
                        if (target == "formula") formula = value.toString()
                        inValue = false
                        target = null
                    }
                    "c" -> {
                        if (reference.isNotBlank()) {
                            val raw = value.toString()
                            val rendered = if (type == "s") {
                                val index = raw.toIntOrNull() ?: throw IllegalArgumentException("Invalid shared-string index.")
                                shared.getOrNull(index) ?: throw IllegalArgumentException("Shared-string index is out of range.")
                            } else raw
                            if (cells.size.toLong() >= budget.maxRecords) throw XlsxLimit("Worksheet exceeds the record budget.")
                            if (rendered.isNotBlank() || formula != null) cells += Cell(reference, rendered, formula)
                        }
                        inCell = false
                    }
                }
            }
        })
        return cells
    }

    private fun parseXml(bytes: ByteArray, started: Long, budget: VaultExtractionBudget,
        job: kotlinx.coroutines.Job?, handler: DefaultHandler) {
        if (elapsed(started) > budget.maxElapsedMillis) throw XlsxLimit("Workbook parsing reached its time budget.")
        job?.ensureActive()
        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = false
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
        }
        val reader = factory.newSAXParser().xmlReader
        reader.setFeature("http://xml.org/sax/features/external-general-entities", false)
        reader.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        reader.entityResolver = org.xml.sax.EntityResolver { _, _ -> throw IllegalArgumentException("External XML entities are forbidden.") }
        val guarded = object : DefaultHandler() {
            private var depth = 0
            private fun checkBudget() {
                job?.ensureActive()
                if (elapsed(started) > budget.maxElapsedMillis) throw XlsxLimit("Workbook XML parsing reached its time budget.")
            }
            override fun startElement(uri: String?, localName: String?, qName: String, attrs: Attributes) {
                checkBudget()
                depth++
                if (depth > budget.maxNestingDepth) throw XlsxLimit("Workbook XML exceeded its nesting-depth budget.")
                handler.startElement(uri, localName, qName, attrs)
            }
            override fun characters(ch: CharArray, start: Int, length: Int) {
                checkBudget()
                handler.characters(ch, start, length)
            }
            override fun endElement(uri: String?, localName: String?, qName: String) {
                checkBudget()
                handler.endElement(uri, localName, qName)
                depth--
            }
        }
        reader.contentHandler = guarded
        try {
            reader.parse(InputSource(ByteArrayInputStream(bytes)))
        } catch (error: org.xml.sax.SAXException) {
            // SAX implementations wrap callback failures. Preserve typed budget and
            // cancellation states instead of misreporting them as malformed XML.
            val cause = error.exception ?: error.cause
            when (cause) {
                is XlsxLimit -> throw cause
                is kotlinx.coroutines.CancellationException -> throw cause
                is IllegalArgumentException -> throw cause
                else -> throw error
            }
        }
        job?.ensureActive()
    }

    private fun normalizeTarget(target: String): String {
        val joined = if (target.startsWith("/")) target.removePrefix("/") else "xl/$target"
        val stack = mutableListOf<String>()
        joined.split('/').forEach { part ->
            when (part) {
                "", "." -> Unit
                ".." -> if (stack.isEmpty()) throw IllegalArgumentException("Worksheet relationship escapes the workbook package.") else stack.removeAt(stack.lastIndex)
                else -> stack += part
            }
        }
        val normalized = stack.joinToString("/")
        require(normalized.startsWith("xl/worksheets/") && normalized.endsWith(".xml")) {
            "Only internal worksheet XML relationships are supported."
        }
        return normalized
    }

    private fun result(source: VaultExtractionSource, state: VaultExtractionState, bytes: Long, warning: String) =
        VaultExtractionResult(source, format, id, version, state, emptyList(), bytes, warnings = listOf(warning))

    private fun elapsed(started: Long) = (System.nanoTime() - started) / 1_000_000L
    private fun safeMultiply(value: Long, multiplier: Long): Long =
        if (value > Long.MAX_VALUE / multiplier) Long.MAX_VALUE else value * multiplier

    private class XlsxLimit(message: String) : IllegalStateException(message)

    private companion object {
        const val MAX_ENTRIES = 256
        const val MAX_SHEETS = 128
    }
}
