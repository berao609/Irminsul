package com.irminsul.codex.domain.vault

/**
 * Conservative equation candidate extraction for selectable PDF text.
 * This is not mathematical recognition. Offsets refer to the exact page text from PDFBox.
 */
internal object PdfSelectableMathSegmenter {
    enum class Kind { TEXT, EQUATION_CANDIDATE }
    data class Segment(
        val kind: Kind,
        val text: String,
        val lineStart: Long,
        val lineEnd: Long,
        /** Zero-based UTF-16 offset in page text, inclusive. */
        val characterStart: Long,
        /** Zero-based UTF-16 offset in page text, exclusive. */
        val characterEnd: Long
    )

    private val strongOperators = setOf(
        '=', '+', '/', '^', '<', '>', '≈', '≠', '≤', '≥', '±', '×', '÷',
        '∑', '∏', '∫', '√', '∂', '∇', '∞', '∈', '∉', '∝', '→', '↔', '·', '∩'
    )
    private val structuralLatex = Regex(
        """\\(?:frac|dfrac|tfrac|sqrt|sum|prod|int|oint|lim|partial|nabla|begin|left|right)\b"""
    )
    private val superscriptOrSubscript = Regex("""[\p{L}\p{N})]\s*[_^]\s*(?:[\p{L}\p{N}]|\{)""")
    private val equationShape = Regex("""^[\p{L}\p{N}\s{}()\[\].,;:+*/=<>≤≥≠≈±×÷∑∏∫√∂∇∞_^|·∩\\-]{2,160}$""")
    private val proseWord = Regex("""[\p{L}]{3,}""")
    private val proseIndicators = setOf(
        "the", "is", "are", "was", "were", "this", "that", "these", "those",
        "when", "where", "while", "with", "from", "for", "and", "but", "as",
        "into", "onto", "upon", "between", "among", "in", "on", "to", "of", "by",
        "be", "been", "being", "use", "used", "using", "please", "before", "after",
        "appears", "shown", "above", "below", "described", "contains", "result",
        "value", "equation", "formula", "paragraph", "sentence", "chapter", "read",
        "pages", "updated", "pipeline", "method", "example"
    )

    fun segment(pageText: String): List<Segment> {
        val result = mutableListOf<Segment>()
        val text = StringBuilder()
        var kind: Kind? = null
        var lineStart = 0L
        var lineEnd = 0L
        var charStart = 0L
        var charEnd = 0L

        fun flush() {
            val current = kind ?: return
            if (text.isNotEmpty()) result += Segment(current, text.toString(), lineStart, lineEnd, charStart, charEnd)
            text.setLength(0)
            kind = null
        }

        var lineNumber = 1L
        var offset = 0
        while (offset <= pageText.length) {
            val found = pageText.indexOf('\n', offset)
            val endOfLine = if (found < 0) pageText.length else found
            val raw = pageText.substring(offset, endOfLine)
            val leading = raw.indexOfFirst { !it.isWhitespace() }.let { if (it < 0) raw.length else it }
            val trailing = raw.indexOfLast { !it.isWhitespace() } + 1
            if (trailing <= leading) {
                flush()
            } else {
                val value = raw.substring(leading, trailing)
                val start = (offset + leading).toLong()
                val end = (offset + trailing).toLong()
                val nextKind = if (isEquationCandidate(value)) Kind.EQUATION_CANDIDATE else Kind.TEXT
                if (kind != nextKind) flush()
                if (kind == null) {
                    kind = nextKind
                    lineStart = lineNumber
                    charStart = start
                } else {
                    text.append('\n')
                }
                text.append(value)
                lineEnd = lineNumber
                charEnd = end
            }
            if (found < 0) break
            offset = found + 1
            lineNumber++
        }
        flush()
        return result
    }

    fun isEquationCandidate(line: String): Boolean {
        val value = line.trim()
        if (value.length !in 2..512) return false
        // Inline notation inside natural-language lines is not a standalone equation block.
        // Keep it in the ordinary text block so the heuristic does not relabel whole paragraphs.
        val words = proseWord.findAll(value).map { it.value.lowercase() }.toList()
        if (words.size >= 2 && words.any { it in proseIndicators }) return false
        if (structuralLatex.containsMatchIn(value) || superscriptOrSubscript.containsMatchIn(value)) return true
        if (!equationShape.matches(value)) return false
        val operators = value.count { it in strongOperators }
        val hasOperand = value.any { it.isLetterOrDigit() }
        return hasOperand && (
            operators >= 2 ||
                (operators == 1 && value.any { it.isDigit() } && value.length <= 160) ||
                value.any { it in setOf('∑', '∏', '∫', '√', '∂', '∇') }
            )
    }
}
