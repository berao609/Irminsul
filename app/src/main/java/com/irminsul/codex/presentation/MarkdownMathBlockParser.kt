package com.irminsul.codex.presentation

internal sealed interface MarkdownMathBlock {
    data class Markdown(val source: String) : MarkdownMathBlock
    data class Math(val latex: String, val displayMode: Boolean = true) : MarkdownMathBlock
}

/** Splits common LaTeX delimiters outside fenced code and preserves malformed or escaped text. */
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
            if (value.isNotEmpty()) {
                result += MarkdownMathBlock.Math(value, displayMode = openMarker !in INLINE_MARKERS)
            }
            math = null
            closeMarker = null
            openMarker = null
        }

        lines.forEachIndexed { lineIndex, line ->
            val trimmed = line.trimStart()
            val marker = trimmed.firstOrNull()?.takeIf { it == '`' || it == '~' }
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

            val inlineCodeRanges = inlineCodeRanges(line)
            var cursor = 0
            while (cursor < line.length) {
                if (math != null) {
                    val close = requireNotNull(closeMarker)
                    val end = indexOfUnescaped(line, close, cursor)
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
                    listOf(DISPLAY_DOLLAR, BRACKET_OPEN, PAREN_OPEN, INLINE_DOLLAR).forEach { opening ->
                        val index = indexOfUnescapedOutsideInlineCode(line, opening, cursor, inlineCodeRanges)
                        if (index >= 0) candidates += index to opening
                    }
                    val next = candidates.minByOrNull { it.first }
                    if (next == null) {
                        markdown.append(line.substring(cursor))
                        cursor = line.length
                    } else {
                        val (start, open) = next
                        val close = when (open) {
                            BRACKET_OPEN -> BRACKET_CLOSE
                            PAREN_OPEN -> PAREN_CLOSE
                            else -> open
                        }
                        val end = indexOfUnescaped(line, close, start + open.length)
                        if (end < 0 && open in INLINE_MARKERS) {
                            markdown.append(line.substring(cursor))
                            cursor = line.length
                        } else {
                            markdown.append(line.substring(cursor, start))
                            flushMarkdown()
                            if (end >= 0) {
                                val latex = line.substring(start + open.length, end).trim()
                                if (latex.isNotEmpty()) {
                                    result += MarkdownMathBlock.Math(
                                        latex,
                                        displayMode = open !in INLINE_MARKERS
                                    )
                                }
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

    private fun indexOfUnescapedOutsideInlineCode(
        source: String,
        marker: String,
        startIndex: Int,
        codeRanges: List<IntRange>
    ): Int {
        var candidate = indexOfUnescaped(source, marker, startIndex)
        while (candidate >= 0 && codeRanges.any { candidate in it }) {
            candidate = indexOfUnescaped(source, marker, candidate + marker.length)
        }
        return candidate
    }

    /** Markdown code spans protect math-looking text from delimiter parsing. */
    private fun inlineCodeRanges(source: String): List<IntRange> {
        val ranges = mutableListOf<IntRange>()
        var cursor = 0
        while (cursor < source.length) {
            if (source[cursor] != '\u0060' || isEscaped(source, cursor)) {
                cursor++
                continue
            }
            val start = cursor
            var runLength = 0
            while (cursor < source.length && source[cursor] == '\u0060') {
                runLength++
                cursor++
            }
            var search = cursor
            var closeEnd = -1
            while (search < source.length) {
                val next = source.indexOf('\u0060', search)
                if (next < 0) break
                if (isEscaped(source, next)) {
                    search = next + 1
                    continue
                }
                var closingRun = 0
                while (next + closingRun < source.length &&
                    source[next + closingRun] == '\u0060'
                ) {
                    closingRun++
                }
                if (closingRun == runLength) {
                    closeEnd = next + closingRun
                    break
                }
                search = next + closingRun
            }
            if (closeEnd >= 0) {
                ranges.add(start until closeEnd)
                cursor = closeEnd
            }
        }
        return ranges
    }

    private fun isEscaped(source: String, index: Int): Boolean {
        var backslashes = 0
        var previous = index - 1
        while (previous >= 0 && source[previous] == '\\') {
            backslashes++
            previous--
        }
        return backslashes % 2 == 1
    }

    /** A delimiter is escaped only when preceded by an odd number of backslashes. */
    private fun indexOfUnescaped(source: String, marker: String, startIndex: Int): Int {
        var candidate = source.indexOf(marker, startIndex)
        while (candidate >= 0) {
            var backslashes = 0
            var previous = candidate - 1
            while (previous >= 0 && source[previous] == '\\') {
                backslashes++
                previous--
            }
            if (backslashes % 2 == 0) return candidate
            candidate = source.indexOf(marker, candidate + marker.length)
        }
        return -1
    }

    private const val DISPLAY_DOLLAR = "\u0024\u0024"
    private const val INLINE_DOLLAR = "\u0024"
    private const val BRACKET_OPEN = "\\["
    private const val BRACKET_CLOSE = "\\]"
    private const val PAREN_OPEN = "\\("
    private const val PAREN_CLOSE = "\\)"
    private val INLINE_MARKERS = setOf(INLINE_DOLLAR, PAREN_OPEN)
}
