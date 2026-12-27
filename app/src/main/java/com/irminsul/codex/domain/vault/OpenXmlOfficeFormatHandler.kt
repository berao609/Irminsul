package com.irminsul.codex.domain.vault

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.kxml2.io.KXmlParser
import org.xmlpull.v1.XmlPullParser
import org.xml.sax.SAXException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

/**
 * Text-only extraction for OOXML Word and PowerPoint packages. It never extracts files to disk,
 * follows relationships, loads external resources, executes macros, or interprets embedded media.
 */
class OpenXmlOfficeFormatHandler(
    override val format: VaultExtractionFormat
) : VaultFormatHandler {
    init {
        require(format == VaultExtractionFormat.DOCX || format == VaultExtractionFormat.PPTX)
    }

    override val id: String = "builtin.${format.name.lowercase()}"
    override val version: String = "7"

    override fun supports(displayName: String, mimeType: String?): Boolean {
        val extension = displayName.substringAfterLast('.', "").lowercase()
        return when (format) {
            VaultExtractionFormat.DOCX ->
                extension == "docx" || mimeType == DOCX_MIME
            VaultExtractionFormat.PPTX ->
                extension == "pptx" || mimeType == PPTX_MIME
            else -> false
        }
    }

    override suspend fun extract(
        source: VaultExtractionSource,
        input: InputStream,
        budget: VaultExtractionBudget
    ): VaultExtractionResult = withContext(Dispatchers.IO) {
        val startedAtNanos = System.nanoTime()
        val bounded = OfficeInputBudgetStream(input, budget.maxInputBytes)
        val selectedParts = linkedMapOf<String, ByteArray>()
        val warnings = mutableListOf<String>()
        var expandedBytes = 0L
        var selectedExpandedBytes = 0L
        var entryCount = 0
        val streamedEntries = mutableListOf<StreamedZipEntry>()
        var state = VaultExtractionState.COMPLETE

        try {
            // Buffer only the already-bounded compressed package so the ZIP directory can be
            // validated after local-entry streaming. This prevents accepting a readable local
            // entry stream with a missing, truncated, or contradictory central directory.
            val archiveBytes = bounded.readBytes()
            ZipInputStream(ByteArrayInputStream(archiveBytes), StandardCharsets.UTF_8).use { zip ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    checkElapsed(startedAtNanos, budget)
                    val entry = zip.nextEntry ?: break
                    entryCount++
                    if (entryCount > budget.maxArchiveEntries) {
                        throw OfficeArchiveBudgetException("The OOXML package has too many entries.")
                    }
                    val safeName = isSafeEntryName(entry.name)
                    if (!safeName) {
                        warnings += "An unsafe ZIP entry path was ignored."
                        state = VaultExtractionState.PARTIAL
                    }
                    val selected = safeName && isRelevantPart(entry.name)
                    val entryOutput = if (selected) ByteArrayOutputStream() else null
                    var entryBytes = 0L
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        checkElapsed(startedAtNanos, budget)
                        val remainingEntry = if (selected) budget.maxArchiveEntryBytes - entryBytes else Long.MAX_VALUE
                        val remainingSelected = if (selected) budget.maxArchiveSelectedBytes - selectedExpandedBytes else Long.MAX_VALUE
                        val remainingArchive = budget.maxArchiveExpandedBytes - expandedBytes
                        val readLimit = minOf(buffer.size.toLong(), remainingEntry, remainingSelected, remainingArchive)
                            .coerceAtLeast(1L).toInt()
                        val count = zip.read(buffer, 0, readLimit)
                        if (count < 0) break
                        if (count.toLong() > remainingEntry || count.toLong() > remainingSelected ||
                            count.toLong() > remainingArchive
                        ) {
                            throw OfficeArchiveBudgetException("The OOXML package exceeded its selected-XML or expanded-data budget.")
                        }
                        entryBytes += count
                        expandedBytes += count
                        if (selected) selectedExpandedBytes += count
                        entryOutput?.write(buffer, 0, count)
                    }
                    zip.closeEntry()
                    streamedEntries += StreamedZipEntry(
                        name = entry.name,
                        method = entry.method,
                        crc = entry.crc,
                        compressedSize = entry.compressedSize,
                        size = entry.size
                    )
                    if (selected && entryOutput != null) {
                        if (selectedParts.containsKey(entry.name)) {
                            warnings += "A duplicate OOXML part was ignored: ${entry.name}."
                            state = VaultExtractionState.PARTIAL
                        } else {
                            selectedParts[entry.name] = entryOutput.toByteArray()
                        }
                    }
                }
            }
            validateZipDirectory(archiveBytes, streamedEntries)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: OfficeInputBudgetExceededException) {
            state = VaultExtractionState.RESOURCE_LIMITED
            warnings += "OOXML extraction stopped at the compressed input-byte budget."
        } catch (_: OfficeArchiveBudgetException) {
            state = VaultExtractionState.RESOURCE_LIMITED
            warnings += "OOXML extraction stopped at an archive-entry, expanded-byte, or time budget."
        } catch (_: OfficeTimeLimitException) {
            state = VaultExtractionState.RESOURCE_LIMITED
            warnings += "OOXML extraction exceeded its elapsed-time budget."
        } catch (error: ZipException) {
            state = VaultExtractionState.INVALID
            warnings += error.message ?: "The Office document is not a valid ZIP package."
        } catch (error: IOException) {
            state = VaultExtractionState.INVALID
            warnings += error.message ?: "The Office document could not be read."
        }

        // A package-level ZIP integrity failure invalidates the entire archive. Do not
        // expose XML streamed from local entries when its central directory or payload
        // did not pass structural validation.
        if (state == VaultExtractionState.INVALID) selectedParts.clear()

        val orderedParts = orderParts(selectedParts.keys)
        if (orderedParts.isEmpty() && state == VaultExtractionState.COMPLETE) {
            state = VaultExtractionState.INVALID
            warnings += "The Office package does not contain the expected document or slide XML parts."
        }

        val blocks = mutableListOf<VaultExtractedBlock>()
        var outputCharacters = 0L
        val job = currentCoroutineContext()[Job]
        for (part in orderedParts) {
            currentCoroutineContext().ensureActive()
            if (state == VaultExtractionState.RESOURCE_LIMITED) break
            try {
                checkElapsed(startedAtNanos, budget)
                val parsed = parsePart(
                    part = part,
                    bytes = selectedParts.getValue(part),
                    job = job,
                    startedAtNanos = startedAtNanos,
                    budget = budget,
                    initialBlockCount = blocks.size,
                    initialCharacters = outputCharacters
                )
                val partCharacters = parsed.sumOf { it.text.length.toLong() }
                blocks += parsed
                outputCharacters += partCharacters
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: OfficeTimeLimitException) {
                state = VaultExtractionState.RESOURCE_LIMITED
                warnings += "OOXML text extraction exceeded its elapsed-time budget."
            } catch (_: OfficeOutputBudgetException) {
                state = VaultExtractionState.RESOURCE_LIMITED
                warnings += "OOXML text extraction reached its output or record budget."
            } catch (error: Exception) {
                state = if (blocks.isEmpty()) VaultExtractionState.INVALID else VaultExtractionState.PARTIAL
                warnings += "Could not parse $part: ${error.message ?: "invalid XML"}."
            }
        }

        if (blocks.isEmpty() && state == VaultExtractionState.COMPLETE) {
            state = VaultExtractionState.PARTIAL
            warnings += "The Office document contains no extractable paragraph text."
        }
        VaultExtractionResult(
            source = source,
            format = format,
            handlerId = id,
            handlerVersion = version,
            state = state,
            blocks = blocks,
            inputBytesRead = bounded.bytesRead,
            warnings = warnings
        )
    }

    private fun isRelevantPart(name: String): Boolean = when (format) {
        VaultExtractionFormat.DOCX ->
            name == "word/document.xml" ||
                name == "word/footnotes.xml" ||
                name == "word/endnotes.xml" ||
                Regex("word/(header|footer)[0-9]+\\.xml").matches(name)
        VaultExtractionFormat.PPTX ->
            Regex("ppt/slides/slide[0-9]+\\.xml").matches(name)
        else -> false
    }

    private fun orderParts(names: Set<String>): List<String> = when (format) {
        VaultExtractionFormat.DOCX -> names.sortedWith(
            compareBy<String> {
                when {
                    it == "word/document.xml" -> 0
                    it == "word/footnotes.xml" -> 1
                    it == "word/endnotes.xml" -> 2
                    it.startsWith("word/header") -> 3
                    else -> 4
                }
            }.thenBy { it }
        )
        VaultExtractionFormat.PPTX -> names.sortedBy {
            Regex("slide([0-9]+)\\.xml").find(it)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: Int.MAX_VALUE
        }
        else -> names.toList()
    }

    private fun parsePart(
        part: String,
        bytes: ByteArray,
        job: Job?,
        startedAtNanos: Long,
        budget: VaultExtractionBudget,
        initialBlockCount: Int,
        initialCharacters: Long
    ): List<VaultExtractedBlock> {
        val output = mutableListOf<VaultExtractedBlock>()
        val outputTag = "p"
        val textNamespace = if (format == VaultExtractionFormat.DOCX) WORDPROCESSING_NAMESPACE else DRAWINGML_NAMESPACE
        var paragraphIndex = 0
        var equationIndex = 0
        var tableIndex = 0
        val tableStack = mutableListOf<MutableList<Int>>()
        var depth = 0
        var paragraph: StringBuilder? = null
        var equationRoot: OmmlNode? = null
        val equationStack = mutableListOf<OmmlNode>()
        var collectingText = false
        var outputCharacters = initialCharacters

        fun currentTablePath(): String? {
            if (tableStack.isEmpty() || tableStack.any { it[1] <= 0 || it[2] <= 0 }) return null
            return tableStack.joinToString("/") { context ->
                "tbl[" + context[0] + "]/tr[" + context[1] + "]/tc[" + context[2] + "]"
            }
        }

        if (containsDoctypeDeclaration(bytes)) {
            throw SAXException("DOCTYPE declarations are not permitted.")
        }
        val parser = KXmlParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            setInput(ByteArrayInputStream(bytes), null)
        }

        while (true) {
            job?.ensureActive()
            checkElapsed(startedAtNanos, budget)
            when (parser.next()) {
                XmlPullParser.START_TAG -> {
                    depth++
                    if (depth > budget.maxNestingDepth) throw OfficeOutputBudgetException()
                    if (depth == 1) {
                        val expectedRoot = when {
                            format == VaultExtractionFormat.PPTX -> "sld" to PRESENTATIONML_NAMESPACE
                            part == "word/document.xml" -> "document" to WORDPROCESSING_NAMESPACE
                            part == "word/footnotes.xml" -> "footnotes" to WORDPROCESSING_NAMESPACE
                            part == "word/endnotes.xml" -> "endnotes" to WORDPROCESSING_NAMESPACE
                            part.startsWith("word/header") -> "hdr" to WORDPROCESSING_NAMESPACE
                            part.startsWith("word/footer") -> "ftr" to WORDPROCESSING_NAMESPACE
                            else -> throw SAXException("The OOXML part has no supported root contract.")
                        }
                        if (parser.name != expectedRoot.first || parser.namespace != expectedRoot.second) {
                            throw SAXException("The OOXML part root element or namespace is invalid.")
                        }
                    }
                    if (format == VaultExtractionFormat.DOCX && parser.namespace == textNamespace) {
                        when (parser.name) {
                            "tbl" -> {
                                tableIndex++
                                tableStack += mutableListOf(tableIndex, 0, 0)
                            }
                            "tr" -> tableStack.lastOrNull()?.let { context ->
                                context[1]++
                                context[2] = 0
                            }
                            "tc" -> tableStack.lastOrNull()?.let { context -> context[2]++ }
                        }
                    }
                    when {
                        parser.namespace == OFFICE_MATH_NAMESPACE && parser.name == "oMath" -> {
                            equationRoot = OmmlNode("oMath")
                            equationStack.clear()
                            equationStack += equationRoot!!
                            equationIndex++
                        }
                        equationRoot != null && parser.namespace == OFFICE_MATH_NAMESPACE -> {
                            val attributes = (0 until parser.attributeCount).associate {
                                parser.getAttributeName(it) to parser.getAttributeValue(it)
                            }
                            val node = OmmlNode(parser.name, attributes)
                            equationStack.lastOrNull()?.children?.add(node)
                            equationStack += node
                        }
                        parser.namespace == textNamespace && parser.name == outputTag && paragraph == null -> {
                            paragraphIndex++
                            paragraph = StringBuilder()
                        }
                        parser.namespace == textNamespace && parser.name == "t" && paragraph != null && equationRoot == null ->
                            collectingText = true
                        parser.namespace == textNamespace && parser.name == "tab" && paragraph != null -> paragraph?.append('\t')
                        parser.namespace == textNamespace && parser.name == "br" && paragraph != null -> paragraph?.append('\n')
                    }
                }
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> {
                    if (equationRoot != null && equationStack.lastOrNull()?.name == "t") {
                        equationStack.last().text.append(parser.text)
                    } else if (collectingText && paragraph != null) {
                        paragraph?.append(parser.text)
                    }
                }
                XmlPullParser.END_TAG -> {
                    when {
                        parser.namespace == OFFICE_MATH_NAMESPACE && parser.name == "oMath" -> {
                            val root = equationRoot
                            if (root != null) {
                                val conversion = OmmlLatexConverter.convert(root)
                                val tokenText = OmmlLatexConverter.tokenText(root)
                                val expression = conversion.latex.ifBlank { tokenText }
                                if (expression.isNotEmpty()) {
                                    if (initialBlockCount + output.size >= budget.maxRecords ||
                                        expression.length.toLong() > budget.maxOutputCharacters - outputCharacters
                                    ) throw OfficeOutputBudgetException()
                                    outputCharacters += expression.length
                                    output += VaultExtractedBlock(
                                        type = "docx-equation",
                                        text = expression,
                                        location = VaultSourceLocation(
                                            selector = currentTablePath()?.let { "$part:$it/oMath[$equationIndex]" }
                                                ?: "$part:oMath[$equationIndex]"
                                        ),
                                        readingOrder = initialBlockCount + output.size,
                                        semanticRole = "equation",
                                        recognitionMethod = if (conversion.supported) "openxml-omml-to-latex" else "openxml-omml-token-fallback",
                                        alternateRepresentations = if (conversion.supported) mapOf("latex" to conversion.latex) else emptyMap(),
                                        warnings = if (conversion.supported) emptyList() else listOf(
                                            "This equation contains OMML structures that are not fully supported. Token text is preserved; the LaTeX conversion is not claimed as complete."
                                        )
                                    )
                                }
                            }
                            equationRoot = null
                            equationStack.clear()
                        }
                        equationRoot != null && parser.namespace == OFFICE_MATH_NAMESPACE -> {
                            if (equationStack.isNotEmpty()) equationStack.removeAt(equationStack.lastIndex)
                        }
                        parser.namespace == textNamespace && parser.name == "t" -> collectingText = false
                        parser.namespace == textNamespace && parser.name == outputTag -> {
                            val text = paragraph?.toString()?.trim().orEmpty()
                            if (text.isNotEmpty()) {
                                if (initialBlockCount + output.size >= budget.maxRecords ||
                                    text.length.toLong() > budget.maxOutputCharacters - outputCharacters
                                ) throw OfficeOutputBudgetException()
                                outputCharacters += text.length
                                output += VaultExtractedBlock(
                                    type = if (format == VaultExtractionFormat.DOCX) "docx-paragraph" else "pptx-paragraph",
                                    text = text,
                                    location = VaultSourceLocation(
                                        selector = currentTablePath()?.let { "$part:$it/p[$paragraphIndex]" }
                                            ?: "$part:p[$paragraphIndex]"
                                    ),
                                    readingOrder = initialBlockCount + output.size,
                                    semanticRole = if (format == VaultExtractionFormat.DOCX) "document-paragraph" else "slide-text",
                                    recognitionMethod = "openxml-pull"
                                )
                            }
                            paragraph = null
                        }
                    }
                    if (format == VaultExtractionFormat.DOCX &&
                        parser.namespace == textNamespace && parser.name == "tbl" && tableStack.isNotEmpty()
                    ) {
                        tableStack.removeAt(tableStack.lastIndex)
                    }
                    depth--
                }
                XmlPullParser.DOCDECL -> throw SAXException("DOCTYPE declarations are not permitted.")
                XmlPullParser.END_DOCUMENT -> {
                    if (depth != 0) throw SAXException("The XML part ended before all elements were closed.")
                    return output
                }
            }
        }
    }

    private fun containsDoctypeDeclaration(bytes: ByteArray): Boolean {
        val token = "<!DOCTYPE"
        val encodings = listOf(
            token.toByteArray(Charsets.US_ASCII),
            token.toByteArray(Charsets.UTF_16LE),
            token.toByteArray(Charsets.UTF_16BE)
        )
        return encodings.any { pattern ->
            if (bytes.size < pattern.size) return@any false
            (0..bytes.size - pattern.size).any { start ->
                pattern.indices.all { offset -> bytes[start + offset] == pattern[offset] }
            }
        }
    }

    private fun isSafeEntryName(name: String): Boolean {
        if (name.isBlank() || name.startsWith('/') || name.startsWith('\\') ||
            name.contains('\\') || name.contains(':') || name.contains('\u0000')
        ) return false
        return name.split('/').none { it == ".." || it == "." }
    }

    private fun checkElapsed(startedAtNanos: Long, budget: VaultExtractionBudget) {
        if ((System.nanoTime() - startedAtNanos) / 1_000_000L > budget.maxElapsedMillis) {
            throw OfficeTimeLimitException()
        }
    }

    companion object {
        private const val OFFICE_MATH_NAMESPACE =
            "http://schemas.openxmlformats.org/officeDocument/2006/math"
        private const val WORDPROCESSING_NAMESPACE = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
        private const val PRESENTATIONML_NAMESPACE = "http://schemas.openxmlformats.org/presentationml/2006/main"
        private const val DRAWINGML_NAMESPACE = "http://schemas.openxmlformats.org/drawingml/2006/main"
        const val DOCX_MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        const val PPTX_MIME = "application/vnd.openxmlformats-officedocument.presentationml.presentation"
    }
}

private data class StreamedZipEntry(
    val name: String,
    val method: Int,
    val crc: Long,
    val compressedSize: Long,
    val size: Long
)

private fun validateZipDirectory(bytes: ByteArray, streamedEntries: List<StreamedZipEntry>) {
    fun u16(offset: Int): Int {
        if (offset < 0 || offset + 2 > bytes.size) throw ZipException("Truncated ZIP directory.")
        return (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)
    }
    fun u32(offset: Int): Long {
        if (offset < 0 || offset + 4 > bytes.size) throw ZipException("Truncated ZIP directory.")
        return u16(offset).toLong() or (u16(offset + 2).toLong() shl 16)
    }
    fun nameAt(offset: Int, length: Int): String {
        if (offset < 0 || length < 0 || offset.toLong() + length > bytes.size) {
            throw ZipException("A ZIP entry name is truncated.")
        }
        return String(bytes, offset, length, StandardCharsets.UTF_8)
    }

    val minimum = (bytes.size - 22 - 0xffff).coerceAtLeast(0)
    var eocd = -1
    for (offset in bytes.size - 22 downTo minimum) {
        if (offset >= 0 && u32(offset) == 0x06054b50L &&
            offset + 22 + u16(offset + 20) == bytes.size
        ) {
            eocd = offset
            break
        }
    }
    if (eocd < 0) throw ZipException("The ZIP end-of-central-directory record is missing or truncated.")
    if (u16(eocd + 4) != 0 || u16(eocd + 6) != 0) {
        throw ZipException("Multi-disk ZIP archives are not supported.")
    }
    val diskEntries = u16(eocd + 8)
    val totalEntries = u16(eocd + 10)
    val directorySize = u32(eocd + 12)
    val directoryOffset = u32(eocd + 16)
    if (diskEntries == 0xffff || totalEntries == 0xffff ||
        directorySize == 0xffffffffL || directoryOffset == 0xffffffffL
    ) throw ZipException("ZIP64 archives are not supported by this extractor.")
    if (diskEntries != totalEntries || totalEntries != streamedEntries.size) {
        throw ZipException("The ZIP directory entry count does not match the streamed entries.")
    }
    if (directoryOffset + directorySize != eocd.toLong() ||
        directoryOffset < 0 || directoryOffset > Int.MAX_VALUE
    ) throw ZipException("The ZIP central-directory boundaries are inconsistent.")

    val streamedByName = streamedEntries.associateBy { it.name }
    if (streamedByName.size != streamedEntries.size) {
        throw ZipException("Duplicate ZIP local-entry names are not supported.")
    }
    val centralNames = mutableSetOf<String>()
    val localRanges = mutableListOf<Pair<Long, Long>>()
    var cursor = directoryOffset.toInt()
    repeat(totalEntries) {
        if (u32(cursor) != 0x02014b50L) throw ZipException("The ZIP central directory is malformed.")
        val flags = u16(cursor + 8)
        val method = u16(cursor + 10)
        val crc = u32(cursor + 16)
        val compressedSize = u32(cursor + 20)
        val uncompressedSize = u32(cursor + 24)
        val nameLength = u16(cursor + 28)
        val extraLength = u16(cursor + 30)
        val commentLength = u16(cursor + 32)
        val diskStart = u16(cursor + 34)
        val localOffset = u32(cursor + 42)
        if (compressedSize == 0xffffffffL || uncompressedSize == 0xffffffffL ||
            localOffset == 0xffffffffL || diskStart != 0
        ) throw ZipException("ZIP64 or multi-disk entry metadata is not supported.")
        if (flags and (0x0001 or 0x0040 or 0x2000) != 0) {
            throw ZipException("Encrypted ZIP entries are not supported.")
        }
        if (method != ZipEntry.STORED && method != ZipEntry.DEFLATED) {
            throw ZipException("The ZIP entry uses an unsupported compression method.")
        }
        val nameOffset = cursor + 46
        val centralName = nameAt(nameOffset, nameLength)
        if (!centralNames.add(centralName)) throw ZipException("Duplicate ZIP central-directory names are not supported.")
        val streamed = streamedByName[centralName]
            ?: throw ZipException("The ZIP central directory does not match a streamed local entry.")
        if (streamed.method != method || streamed.crc != crc ||
            streamed.compressedSize != compressedSize || streamed.size != uncompressedSize
        ) throw ZipException("ZIP central-directory metadata does not match the streamed entry.")

        if (localOffset >= directoryOffset || localOffset > Int.MAX_VALUE) {
            throw ZipException("A ZIP local-header offset is outside the local-entry area.")
        }
        val local = localOffset.toInt()
        if (u32(local) != 0x04034b50L) throw ZipException("A ZIP local file header is malformed.")
        val localFlags = u16(local + 6)
        val localMethod = u16(local + 8)
        val localCrc = u32(local + 14)
        val localCompressedSize = u32(local + 18)
        val localUncompressedSize = u32(local + 22)
        val localNameLength = u16(local + 26)
        val localExtraLength = u16(local + 28)
        val localNameOffset = local + 30
        val localName = nameAt(localNameOffset, localNameLength)
        if (localName != centralName || localFlags != flags || localMethod != method) {
            throw ZipException("ZIP local and central entry headers disagree.")
        }
        if (localCompressedSize == 0xffffffffL || localUncompressedSize == 0xffffffffL) {
            throw ZipException("ZIP64 local-entry metadata is not supported.")
        }
        val hasDataDescriptor = flags and 0x0008 != 0
        if (!hasDataDescriptor && (localCrc != crc ||
                localCompressedSize != compressedSize || localUncompressedSize != uncompressedSize)
        ) throw ZipException("ZIP local sizes or CRC do not match the central directory.")
        if (hasDataDescriptor && (
                localCrc !in setOf(0L, crc) ||
                localCompressedSize !in setOf(0L, compressedSize) ||
                localUncompressedSize !in setOf(0L, uncompressedSize)
            )
        ) throw ZipException("ZIP local data-descriptor metadata is inconsistent.")

        val dataStart = localNameOffset.toLong() + localNameLength + localExtraLength
        val dataEnd = dataStart + compressedSize
        if (dataStart > directoryOffset || dataEnd < dataStart || dataEnd > directoryOffset) {
            throw ZipException("A ZIP entry payload overlaps or exceeds the central directory.")
        }
        localRanges += localOffset to dataEnd
        cursor = nameOffset + nameLength + extraLength + commentLength
        if (cursor > eocd) throw ZipException("The ZIP central directory is truncated.")
    }
    if (cursor.toLong() != eocd.toLong()) {
        throw ZipException("The ZIP central-directory size does not match its entries.")
    }
    if (centralNames != streamedByName.keys) {
        throw ZipException("The ZIP central directory is missing or adds local entries.")
    }
    val orderedRanges = localRanges.sortedBy { it.first }
    for (index in 1 until orderedRanges.size) {
        if (orderedRanges[index].first < orderedRanges[index - 1].second) {
            throw ZipException("ZIP local entry payloads overlap.")
        }
    }
}

private class OfficeInputBudgetStream(input: InputStream, private val maxBytes: Long) : FilterInputStream(input) {
    var bytesRead: Long = 0
        private set

    override fun read(): Int {
        if (bytesRead >= maxBytes) {
            if (super.read() < 0) return -1
            throw OfficeInputBudgetExceededException()
        }
        val value = super.read()
        if (value >= 0) bytesRead++
        return value
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val remaining = maxBytes - bytesRead
        if (remaining <= 0) {
            if (super.read() < 0) return -1
            throw OfficeInputBudgetExceededException()
        }
        val value = super.read(buffer, offset, minOf(length.toLong(), remaining).toInt())
        if (value > 0) bytesRead += value
        return value
    }
}

private class OfficeInputBudgetExceededException : IOException()
private class OfficeArchiveBudgetException(message: String) : IOException(message)
private class OfficeTimeLimitException : SAXException()
private class OfficeOutputBudgetException : SAXException()
