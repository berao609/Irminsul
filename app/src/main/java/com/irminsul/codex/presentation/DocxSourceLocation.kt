package com.irminsul.codex.presentation

/**
 * A validated structural location inside a DOCX package.
 *
 * This is a navigation hint, not a promise that an external Word viewer can deep-link
 * to the paragraph. The source package part and one-based XML coordinates are retained.
 */
internal data class DocxSourceLocation(
    val part: Part,
    val partIndex: Int?,
    val table: Int?,
    val row: Int?,
    val cell: Int?,
    val element: Element,
    val elementIndex: Int
) {
    enum class Part(val label: String) {
        DOCUMENT("Main document"),
        FOOTNOTES("Footnotes"),
        ENDNOTES("Endnotes"),
        HEADER("Header"),
        FOOTER("Footer")
    }

    enum class Element(val label: String) {
        PARAGRAPH("Paragraph"),
        EQUATION("Equation")
    }

    fun displayLabel(): String = buildList {
        add(part.label + partIndex?.let { " $it" }.orEmpty())
        table?.let { add("Table $it") }
        row?.let { add("Row $it") }
        cell?.let { add("Cell $it") }
        add("${element.label} $elementIndex")
    }.joinToString(" · ")

    companion object {
        private val selectorPattern = Regex(
            """^(word/(document|footnotes|endnotes|header([1-9][0-9]*)|footer([1-9][0-9]*))\.xml):(?:(tbl\[([1-9][0-9]*)\]/tr\[([1-9][0-9]*)\]/tc\[([1-9][0-9]*)\]/))?(p|oMath)\[([1-9][0-9]*)\]$"""
        )

        fun parse(selector: String): DocxSourceLocation? {
            val match = selectorPattern.matchEntire(selector) ?: return null
            val groups = match.groupValues
            val part = when (groups[2]) {
                "document" -> Part.DOCUMENT
                "footnotes" -> Part.FOOTNOTES
                "endnotes" -> Part.ENDNOTES
                else -> if (groups[3].isNotEmpty()) Part.HEADER else Part.FOOTER
            }
            val partIndex = when (part) {
                Part.HEADER -> groups[3].toIntOrNull()
                Part.FOOTER -> groups[4].toIntOrNull()
                else -> null
            }
            val table = groups[6].toIntOrNull()
            val row = groups[7].toIntOrNull()
            val cell = groups[8].toIntOrNull()
            val element = when (groups[9]) {
                "p" -> Element.PARAGRAPH
                "oMath" -> Element.EQUATION
                else -> return null
            }
            val index = groups[10].toIntOrNull() ?: return null
            if (index <= 0 || listOfNotNull(partIndex, table, row, cell).any { it <= 0 }) return null
            return DocxSourceLocation(part, partIndex, table, row, cell, element, index)
        }
    }
}
