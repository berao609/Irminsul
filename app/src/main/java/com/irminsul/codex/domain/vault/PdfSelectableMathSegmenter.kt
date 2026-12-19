package com.irminsul.codex.domain.vault

/**
 * Conservative candidate splitter for selectable PDF text.
 *
 * This is not mathematical recognition. It only identifies lines with strong mathematical
 * operator/notation signals so callers can preserve them as equation candidates for review.
 * Scanned images and ambiguous text must use a separately verified visual-analysis engine.
 */
internal object PdfSelectableMathSegmenter {
    enum class Kind { TEXT, EQUATION_CANDIDATE }

    data class Segment(
        val kind: Kind,
        val text: String,
        val lineStart: Long,
        val lineEnd: Long
    )

    private val strongOperators = setOf(
        '=', '+', '/', '^', '<', '>', '≈', '≠', '≤', '≥', '±', '×', '÷',
        '∑', '∏', '∫', '√', '∂', '∇', '∞', '∈', '∉', '∝', '→', '↔'
    )
    private val structuralLatex = Regex(
        """\\(?:frac|dfrac|tfrac|sqrt|sum|prod|int|oint|lim|partial|nabla|begin|left|right)\b"""
    )
    private val superscriptOrSubscript = Regex("""[\p{L}\p{N})]\s*[_^]\s*(?:[\p{L}\p{N}]|\{)""")

    fun segment(pageText: String): List<Segment> {
        val lines = pageText.lineSequence().mapIndexedNotNull { index, raw ->
            val value = raw.trim()
            if (value.isEmpty()) null else Triple(index.toLong() + 1L, value, isEquationCandidate(value))
        }.toList()
        if (lines.isEmpty()) return emptyList()

        val result = mutableListOf<Segment>()
        var currentKind = if (lines.first().third) Kind.EQUATION_CANDIDATE else Kind.TEXT
        var currentStart = lines.first().first
        var currentEnd = currentStart
        val currentText = StringBuilder()

        fun flush() {
            if (currentText.isNotEmpty()) {
                result += Segment(currentKind, currentText.toString(), currentStart, currentEnd)
                currentText.setLength(0)
            }
        }

        for ((lineNumber, line, equationCandidate) in lines) {
            val nextKind = if (equationCandidate) Kind.EQUATION_CANDIDATE else Kind.TEXT
            if (nextKind != currentKind) {
                flush()
                currentKind = nextKind
                currentStart = lineNumber
            }
            if (currentText.isNotEmpty()) currentText.append('\n')
            currentText.append(line)
            currentEnd = lineNumber
        }
        flush()
        return result
    }

    fun isEquationCandidate(line: String): Boolean {
        val value = line.trim()
        if (value.length !in 2..512) return false
        if (structuralLatex.containsMatchIn(value) || superscriptOrSubscript.containsMatchIn(value)) {
            return true
        }
        val operators = value.count { it in strongOperators }
        val hasOperand = value.any { it.isLetterOrDigit() }
        return hasOperand && (
            operators >= 2 ||
                (operators == 1 && value.any { it.isDigit() } && value.length <= 160) ||
                value.any { it in setOf('∑', '∏', '∫', '√', '∂', '∇') }
            )
    }
}
