package com.irminsul.codex.domain.vault

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.BufferedReader
import java.io.FilterInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

/**
 * Conservative, bounded markup extraction. HTML is treated only as text: scripts, styles,
 * comments, and tag attributes are never executed or included in extracted content.
 */
internal class HtmlVaultFormatHandler : VaultFormatHandler {
    override val id = "builtin.html"
    override val version = "1"
    override val format = VaultExtractionFormat.HTML

    override fun supports(displayName: String, mimeType: String?): Boolean =
        displayName.endsWith(".html", true) || displayName.endsWith(".htm", true) ||
            mimeType == "text/html" || mimeType == "application/xhtml+xml"

    override suspend fun extract(
        source: VaultExtractionSource,
        input: InputStream,
        budget: VaultExtractionBudget
    ): VaultExtractionResult {
        val bounded = MarkupBudgetInputStream(input, budget.maxInputBytes)
        val reader = BufferedReader(InputStreamReader(bounded, StandardCharsets.UTF_8), 8192)
        val blocks = mutableListOf<VaultExtractedBlock>()
        var output = 0L
        var line = 0L
        var inComment = false
        var suppressedTag: String? = null
        var state = VaultExtractionState.COMPLETE
        val started = System.nanoTime()
        try {
            while (true) {
                currentCoroutineContext().ensureActive()
                if ((System.nanoTime() - started) / 1_000_000L > budget.maxElapsedMillis) {
                    state = VaultExtractionState.RESOURCE_LIMITED
                    break
                }
                val raw = reader.readLine() ?: break
                line++
                val visible = StringBuilder()
                var index = 0
                while (index < raw.length) {
                    if (inComment) {
                        val end = raw.indexOf("-->", index)
                        if (end < 0) { index = raw.length; continue }
                        inComment = false
                        index = end + 3
                        continue
                    }
                    if (suppressedTag != null) {
                        val close = raw.indexOf("</${suppressedTag}", index, ignoreCase = true)
                        if (close < 0) { index = raw.length; continue }
                        val end = raw.indexOf('>', close)
                        if (end < 0) { index = raw.length; continue }
                        suppressedTag = null
                        index = end + 1
                        continue
                    }
                    if (raw.startsWith("<!--", index)) {
                        inComment = true
                        index += 4
                        continue
                    }
                    if (raw[index] == '<') {
                        val end = raw.indexOf('>', index + 1)
                        if (end < 0) { index = raw.length; continue }
                        val tag = raw.substring(index + 1, end).trim().lowercase()
                        val name = tag.removePrefix("/").takeWhile { it.isLetterOrDigit() }
                        if (!tag.startsWith("/") && name in setOf("script", "style", "noscript")) {
                            suppressedTag = name
                        }
                        if (name in setOf("p", "div", "br", "li", "tr", "h1", "h2", "h3", "h4", "h5", "h6")) {
                            visible.append(' ')
                        }
                        index = end + 1
                        continue
                    }
                    visible.append(raw[index])
                    index++
                }
                val text = decodeBasicHtmlEntities(visible.toString()).replace(Regex("\\s+"), " ").trim()
                if (text.isNotEmpty()) {
                    if (blocks.size.toLong() >= budget.maxRecords ||
                        text.length.toLong() > budget.maxOutputCharacters - output
                    ) {
                        state = VaultExtractionState.RESOURCE_LIMITED
                        break
                    }
                    output += text.length
                    blocks += VaultExtractedBlock(
                        type = "html-text",
                        text = text,
                        location = VaultSourceLocation(lineStart = line, lineEnd = line)
                    )
                }
            }
        } catch (_: MarkupInputLimitException) {
            state = VaultExtractionState.RESOURCE_LIMITED
        }
        return VaultExtractionResult(
            source, format, id, version, state, blocks, bounded.bytesRead,
            warnings = if (state == VaultExtractionState.RESOURCE_LIMITED)
                listOf("HTML extraction stopped at an input, output, record, or time budget.") else emptyList()
        )
    }
}

/** Extracts CSS source rules as inert text; it never evaluates selectors, URLs, or declarations. */
internal class CssVaultFormatHandler : VaultFormatHandler {
    override val id = "builtin.css"
    override val version = "1"
    override val format = VaultExtractionFormat.CSS

    override fun supports(displayName: String, mimeType: String?): Boolean =
        displayName.endsWith(".css", true) || mimeType == "text/css"

    override suspend fun extract(
        source: VaultExtractionSource,
        input: InputStream,
        budget: VaultExtractionBudget
    ): VaultExtractionResult {
        val bounded = MarkupBudgetInputStream(input, budget.maxInputBytes)
        val reader = BufferedReader(InputStreamReader(bounded, StandardCharsets.UTF_8), 8192)
        val blocks = mutableListOf<VaultExtractedBlock>()
        var output = 0L
        var line = 0L
        var inComment = false
        var state = VaultExtractionState.COMPLETE
        val started = System.nanoTime()
        try {
            while (true) {
                currentCoroutineContext().ensureActive()
                if ((System.nanoTime() - started) / 1_000_000L > budget.maxElapsedMillis) {
                    state = VaultExtractionState.RESOURCE_LIMITED
                    break
                }
                val raw = reader.readLine() ?: break
                line++
                val clean = StringBuilder()
                var index = 0
                while (index < raw.length) {
                    if (inComment) {
                        val end = raw.indexOf("*/", index)
                        if (end < 0) { index = raw.length; continue }
                        inComment = false
                        index = end + 2
                    } else if (raw.startsWith("/*", index)) {
                        inComment = true
                        index += 2
                    } else {
                        clean.append(raw[index++])
                    }
                }
                val text = clean.toString().trim()
                if (text.isNotEmpty()) {
                    if (blocks.size.toLong() >= budget.maxRecords ||
                        text.length.toLong() > budget.maxOutputCharacters - output
                    ) {
                        state = VaultExtractionState.RESOURCE_LIMITED
                        break
                    }
                    output += text.length
                    blocks += VaultExtractedBlock(
                        type = "css-source",
                        text = text,
                        location = VaultSourceLocation(lineStart = line, lineEnd = line)
                    )
                }
            }
        } catch (_: MarkupInputLimitException) {
            state = VaultExtractionState.RESOURCE_LIMITED
        }
        return VaultExtractionResult(
            source, format, id, version, state, blocks, bounded.bytesRead,
            warnings = if (state == VaultExtractionState.RESOURCE_LIMITED)
                listOf("CSS extraction stopped at an input, output, record, or time budget.") else emptyList()
        )
    }
}

private class MarkupBudgetInputStream(input: InputStream, private val maximum: Long) :
    FilterInputStream(input) {
    var bytesRead: Long = 0
        private set

    override fun read(): Int {
        val value = super.read()
        if (value >= 0) {
            if (bytesRead >= maximum) throw MarkupInputLimitException()
            bytesRead++
        }
        return value
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val remaining = maximum - bytesRead
        val allowed = minOf(length.toLong(), remaining.coerceAtLeast(0)).toInt()
        if (allowed == 0) {
            if (super.read() < 0) return -1
            throw MarkupInputLimitException()
        }
        val count = super.read(buffer, offset, allowed)
        if (count > 0) bytesRead += count
        return count
    }
}

private class MarkupInputLimitException : IllegalStateException()

private fun decodeBasicHtmlEntities(value: String): String =
    value.replace("&nbsp;", " ", true)
        .replace("&amp;", "&", true)
        .replace("&lt;", "<", true)
        .replace("&gt;", ">", true)
        .replace("&quot;", "\"", true)
        .replace("&#39;", "'", true)
