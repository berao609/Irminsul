package com.irminsul.codex.domain.vault

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.BufferedReader
import java.io.FilterInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

/**
 * Conservative, bounded markup extraction. HTML is treated only as text: scripts, styles,
 * comments, and tag attributes are never executed or included in extracted content.
 */
internal class HtmlVaultFormatHandler : VaultFormatHandler {
    override val id = "builtin.html"
    override val version = "2"
    override val format = VaultExtractionFormat.HTML

    override fun supports(displayName: String, mimeType: String?): Boolean =
        displayName.endsWith(".html", true) || displayName.endsWith(".htm", true) ||
            mimeType == "text/html" || mimeType == "application/xhtml+xml"

    override suspend fun extract(
        source: VaultExtractionSource,
        input: InputStream,
        budget: VaultExtractionBudget
    ): VaultExtractionResult {
        val started = System.nanoTime()
        val job = currentCoroutineContext()[kotlinx.coroutines.Job]
        val bounded = MarkupBudgetInputStream(
            input,
            minOf(budget.maxInputBytes, MAX_HTML_INPUT_BYTES)
        ) {
            job?.ensureActive()
            if (elapsedMillis(started) > budget.maxElapsedMillis) {
                throw MarkupInputLimitException("HTML parsing reached its time budget.")
            }
        }
        val blocks = mutableListOf<VaultExtractedBlock>()
        var output = 0L
        var state = VaultExtractionState.COMPLETE
        var parseWarning: String? = null

        fun checkBudget() {
            job?.ensureActive()
            if (elapsedMillis(started) > budget.maxElapsedMillis) {
                state = VaultExtractionState.RESOURCE_LIMITED
            }
        }

        fun emit(type: String, text: String, element: Element?, role: String? = null) {
            if (state != VaultExtractionState.COMPLETE) return
            val value = text.trim()
            if (value.isEmpty()) return
            checkBudget()
            if (state != VaultExtractionState.COMPLETE ||
                blocks.size.toLong() >= budget.maxRecords ||
                value.length.toLong() > budget.maxOutputCharacters - output
            ) {
                state = VaultExtractionState.RESOURCE_LIMITED
                return
            }
            output += value.length
            blocks += VaultExtractedBlock(
                type = type,
                text = value,
                location = VaultSourceLocation(selector = element?.let(::selectorPath) ?: type),
                semanticRole = role,
                recognitionMethod = "jsoup-dom"
            )
        }

        try {
            val parser = Parser.htmlParser()
            parser.setTrackErrors(100)
            val document = Jsoup.parse(bounded, "UTF-8", "", parser)
            checkBudget()

            // This is a static parser only. Active and embedded content is removed from
            // the in-memory DOM; no scripts, CSS, frames, forms, media, or remote URLs run.
            document.select(
                "script, style, noscript, template, iframe, object, embed, svg, canvas, " +
                    "form, input, button, select, textarea, link"
            ).remove()

            val title = document.title()
            emit("html-title", title, document.head().selectFirst("title"), "document-title")

            document.select("meta[name][content], meta[property][content]").forEach metaLoop@ { meta ->
                checkBudget()
                if (state != VaultExtractionState.COMPLETE) return@metaLoop
                val key = meta.attr("name").ifBlank { meta.attr("property") }
                emit("html-meta", "$key: ${meta.attr("content")}", meta, "document-metadata")
            }

            val body = document.body()
            emit("html-visible-text", body.text(), body, "visible-document-text")

            body.select("h1, h2, h3, h4, h5, h6").forEach headingLoop@ { heading ->
                checkBudget()
                if (state != VaultExtractionState.COMPLETE) return@headingLoop
                emit("html-heading", heading.text(), heading, "heading")
            }
            body.select("a[href]").forEach linkLoop@ { link ->
                checkBudget()
                if (state != VaultExtractionState.COMPLETE) return@linkLoop
                val label = link.text().ifBlank { "[unlabelled link]" }
                // Preserve the raw href as inert source data. Never resolve or fetch it.
                emit("html-link", "$label — ${link.attr("href")}", link, "link-reference")
            }
            body.select("table").forEach tableLoop@ { table ->
                table.select("tr").forEach rowLoop@ { row ->
                    checkBudget()
                    if (state != VaultExtractionState.COMPLETE) return@rowLoop
                    val cells = row.children()
                        .filter { it.tagName() == "th" || it.tagName() == "td" }
                        .map { it.text() }
                    if (cells.isNotEmpty()) {
                        emit("html-table-row", cells.joinToString(" | "), row, "table-row")
                    }
                }
            }
            body.select("img[alt]").forEach imageLoop@ { image ->
                checkBudget()
                if (state != VaultExtractionState.COMPLETE) return@imageLoop
                emit("html-image-alt", image.attr("alt"), image, "image-alternative-text")
            }

            if (parser.errors.isNotEmpty()) {
                parseWarning = "HTML parser recovered from ${parser.errors.size} malformed markup condition(s)."
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val cause = generateSequence(error as Throwable?) { it.cause }.toList()
            if (cause.any { it is kotlinx.coroutines.CancellationException }) {
                throw cause.first { it is kotlinx.coroutines.CancellationException } as kotlinx.coroutines.CancellationException
            }
            state = if (cause.any { it is MarkupInputLimitException })
                VaultExtractionState.RESOURCE_LIMITED else VaultExtractionState.INVALID
            parseWarning = cause.firstOrNull { it is MarkupInputLimitException }?.message
                ?: error.message ?: "HTML could not be parsed safely."
        }

        return VaultExtractionResult(
            source, format, id, version, state, blocks, bounded.bytesRead,
            warnings = listOfNotNull(parseWarning) + if (state == VaultExtractionState.RESOURCE_LIMITED)
                listOf("HTML extraction stopped at an input, output, record, or time budget.")
            else emptyList()
        )
    }

    private fun selectorPath(element: Element): String {
        val parts = mutableListOf<String>()
        var current: Element? = element
        while (current != null && current.tagName() != "#root") {
            parts.add(0, "${current.tagName()}:nth-child(${current.elementSiblingIndex() + 1})")
            current = current.parent()
        }
        return parts.joinToString(" > ").take(MAX_SELECTOR_LENGTH)
    }

    private fun elapsedMillis(started: Long): Long =
        (System.nanoTime() - started) / 1_000_000L

    private companion object {
        const val MAX_HTML_INPUT_BYTES = 4L * 1024 * 1024
        const val MAX_SELECTOR_LENGTH = 512
    }
}

/** Extracts CSS source rules as inert text; it never evaluates selectors, URLs, or declarations. */
internal class CssVaultFormatHandler : VaultFormatHandler {
    override val id = "builtin.css"
    override val version = "2"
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
        var quote: Char? = null
        var escaped = false
        var state = VaultExtractionState.COMPLETE
        val started = System.nanoTime()
        val lineReader = BudgetedMarkupLineReader(reader, budget.maxLineCharacters, budget.maxElapsedMillis, started)
        try {
            while (true) {
                currentCoroutineContext().ensureActive()
                if ((System.nanoTime() - started) / 1_000_000L > budget.maxElapsedMillis) {
                    state = VaultExtractionState.RESOURCE_LIMITED
                    break
                }
                val raw = lineReader.readLine() ?: break
                line++
                val clean = StringBuilder()
                var index = 0
                while (index < raw.length) {
                    if (index > 0 && index % 4096 == 0) {
                        currentCoroutineContext().ensureActive()
                        if ((System.nanoTime() - started) / 1_000_000L > budget.maxElapsedMillis) {
                            state = VaultExtractionState.RESOURCE_LIMITED
                            break
                        }
                    }
                    val current = raw[index]
                    if (inComment) {
                        if (current == '*' && raw.getOrNull(index + 1) == '/') {
                            inComment = false
                            index += 2
                        } else {
                            index++
                        }
                    } else if (quote != null) {
                        clean.append(current)
                        if (escaped) {
                            escaped = false
                        } else if (current == '\\') {
                            escaped = true
                        } else if (current == quote) {
                            quote = null
                        }
                        index++
                    } else if (current == '/' && raw.getOrNull(index + 1) == '*') {
                        inComment = true
                        index += 2
                    } else if (current == '\'' || current == '"') {
                        quote = current
                        clean.append(current)
                        index++
                    } else {
                        clean.append(current)
                        index++
                    }
                }
                if (state != VaultExtractionState.COMPLETE) break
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
            if (state == VaultExtractionState.COMPLETE && (inComment || quote != null)) {
                state = VaultExtractionState.PARTIAL
            }
        } catch (_: MarkupInputLimitException) {
            state = VaultExtractionState.RESOURCE_LIMITED
        } catch (_: MarkupLineLimitException) {
            state = VaultExtractionState.RESOURCE_LIMITED
        }
        return VaultExtractionResult(
            source, format, id, version, state, blocks, bounded.bytesRead,
            warnings = if (state == VaultExtractionState.RESOURCE_LIMITED)
                listOf("CSS extraction stopped at an input, output, record, or time budget.") else emptyList()
        )
    }
}


private class MarkupLineLimitException(message: String) : IllegalStateException(message)

private class BudgetedMarkupLineReader(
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
                if ((System.nanoTime() - startedNanos) / 1_000_000L > maxElapsedMillis) {
                    throw MarkupLineLimitException("CSS line scanning exceeded the elapsed-time budget.")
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
                    if (value.length.toLong() >= maxCharacters) throw MarkupLineLimitException("A CSS line exceeded the configured line-character budget.")
                    value.append(next.toChar())
                }
            }
        }
    }
}

private class MarkupBudgetInputStream(
    input: InputStream,
    private val maximum: Long,
    private val onRead: (() -> Unit)? = null
) : FilterInputStream(input) {
    var bytesRead: Long = 0
        private set

    override fun read(): Int {
        onRead?.invoke()
        val value = super.read()
        if (value >= 0) {
            if (bytesRead >= maximum) throw MarkupInputLimitException()
            bytesRead++
        }
        return value
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        onRead?.invoke()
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

private class MarkupInputLimitException(message: String = "Markup input budget reached.") : IllegalStateException(message)

private fun decodeBasicHtmlEntities(value: String): String =
    value.replace("&nbsp;", " ", true)
        .replace("&amp;", "&", true)
        .replace("&lt;", "<", true)
        .replace("&gt;", ">", true)
        .replace("&quot;", "\"", true)
        .replace("&#39;", "'", true)
