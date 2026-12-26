package com.irminsul.codex.presentation

internal sealed interface MarkdownMathBlock {
    data class Markdown(val source: String) : MarkdownMathBlock
    data class Math(val latex: String, val displayMode: Boolean = true) : MarkdownMathBlock
}

/** Splits math delimiters outside fenced code; unclosed inline dollars remain literal text. */
internal object MarkdownMathBlockParser {
    fun parse(source: String): List<MarkdownMathBlock> {
        if (source.isEmpty()) return emptyList()
        val result = mutableListOf<MarkdownMathBlock>()
        val markdown = StringBuilder()
        var math: StringBuilder? = null
        var closeMarker: String? = null
        var openMarker: String? = null
        var fenceMarker: Char? = null
        var fenceLength = 0
        val lines = source.split('\n')
        fun flushMarkdown() {
            if (markdown.isNotEmpty()) {
                result += MarkdownMathBlock.Markdown(markdown.toString())
                markdown.clear()
            }
        }
        fun flushMath() {
            val value = math?.toString()?.trim().orEmpty()
            if (value.isNotEmpty()) result += MarkdownMathBlock.Math(value, displayMode = openMarker != "\$")
            math = null
            closeMarker = null
            openMarker = null
        }
        lines.forEachIndexed { lineIndex, line ->
            val trimmed = line.trimStart()
            val marker = trimmed.firstOrNull()?.takeIf { it == '\u0060' || it == '~' }
            val markerLength = if (marker == null) 0 else trimmed.takeWhile { it == marker }.length
            if (math == null && marker != null && markerLength >= 3) {
                if (fenceMarker == null) {
                    fenceMarker = marker
                    fenceLength = markerLength
                } else if (marker == fenceMarker && markerLength >= fenceLength) {
                    fenceMarker = null
                    fenceLength = 0
                }
                markdown.append(line)
                if (lineIndex < lines.lastIndex) markdown.append('\n')
                return@forEachIndexed
            }
            if (fenceMarker != null && math == null) {
                markdown.append(line)
                if (lineIndex < lines.lastIndex) markdown.append('\n')
                return@forEachIndexed
            }
            var cursor = 0
            while (cursor < line.length) {
                if (math != null) {
                    val close = requireNotNull(closeMarker)
                    val end = line.indexOf(close, cursor)
                    if (end < 0) {
                        math?.append(line.substring(cursor))
                        cursor = line.length
                    } else {
                        math?.append(line.substring(cursor, end))
                        flushMath()
                        cursor = end + close.length
                    }
                } else {
                    val candidates = mutableListOf<Pair<Int, String>>()
                    val display = line.indexOf("\$\$", cursor)
                    val bracket = line.indexOf("\\[", cursor)
                    val inline = line.indexOf('$', cursor).takeIf { it >= 0 && (it == 0 || line[it - 1] != '\\') }
                    if (display >= 0) candidates += display to "\$\$"
                    if (bracket >= 0) candidates += bracket to "\\["
                    if (inline != null) candidates += inline to "\$"
                    val next = candidates.minByOrNull { it.first }
                    if (next == null) {
                        markdown.append(line.substring(cursor))
                        cursor = line.length
                    } else {
                        val (start, open) = next
                        val close = if (open == "\\[") "\\]" else open
                        val end = line.indexOf(close, start + open.length)
                        if (end < 0 && open == "\$") {
                            markdown.append(line.substring(cursor))
                            cursor = line.length
                        } else {
                            markdown.append(line.substring(cursor, start))
                            flushMarkdown()
                            if (end >= 0) {
                                result += MarkdownMathBlock.Math(line.substring(start + open.length, end).trim(), displayMode = open != "\$")
                                cursor = end + close.length
                            } else {
                                math = StringBuilder()
                                closeMarker = close
                                openMarker = open
                                cursor = start + open.length
                            }
                        }
                    }
                }
            }
            if (math == null && lineIndex < lines.lastIndex) markdown.append('\n')
            else if (math != null && lineIndex < lines.lastIndex) math?.append('\n')
        }
        if (math != null) {
            markdown.append(requireNotNull(openMarker)).append(math.toString())
            math = null
            closeMarker = null
            openMarker = null
        }
        flushMarkdown()
        // An unterminated display delimiter is restored as literal Markdown. Merge
        // adjacent Markdown fragments so this fallback preserves one source block.
        val merged = mutableListOf<MarkdownMathBlock>()
        result.forEach { block ->
            val previous = merged.lastOrNull()
            if (block is MarkdownMathBlock.Markdown && previous is MarkdownMathBlock.Markdown) {
                merged[merged.lastIndex] = MarkdownMathBlock.Markdown(previous.source + block.source)
            } else {
                merged += block
            }
        }
        return merged
    }
}
