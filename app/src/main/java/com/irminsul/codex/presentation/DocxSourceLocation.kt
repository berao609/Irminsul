package com.irminsul.codex.presentation

/**
 * A validated structural location inside a DOCX package.
 *
 * This is a navigation hint, not a promise that an external Word viewer can deep-link
 * to the paragraph. The source package part and one-based XML coordinates are retained.
 */
internal data class DocxSourceLocation(
    val part: Part,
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
        add(part.label)
        if (part == Part.HEADER || part == Part.FOOTER) add(partIndexLabel.orEmpty())
        table?.let { add("Table $it") }
        row?.let { add("Row $it") }
        cell?.let { add("Cell $it") }
        add("${element.label} $elementIndex")
    }.filter(String::isNotBlank).joinToString(" · ")

    private val partIndexLabel: String?
        get() = partSuffix?.let { "$it" }

    private val partSuffix: String?
        get() = when (part) {
            Part.HEADER, Part.FOOTER -> partNumber?.let { it.toString() }
            else -> null
        }

    private val partNumber: Int?
        get() = sourcePart.substringAfterLast("header", "").substringBefore(".xml")
            .toIntOrNull() ?: sourcePart.substringAfterLast("footer", "")
            .substringBefore(".xml").toIntOrNull()

    private val sourcePart: String
        get() = when (part) {
            Part.DOCUMENT -> "word/document.xml"
            Part.FOOTNOTES -> "word/footnotes.xml"
            Part.ENDNOTES -> "word/endnotes.xml"
            Part.HEADER -> "word/header${partNumber ?: 1}.xml"
            Part.FOOTER -> "word/footer${partNumber ?: 1}.xml"
        }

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
            val table = groups[5].toIntOrNull()
            val row = groups[6].toIntOrNull()
            val cell = groups[7].toIntOrNull()
            val element = when (groups[8]) {
                "p" -> Element.PARAGRAPH
                "oMath" -> Element.EQUATION
                else -> return null
            }
            val index = groups[9].toIntOrNull() ?: return null
            if (index <= 0 || listOfNotNull(table, row, cell).any { it <= 0 }) return null
            return DocxSourceLocation(part, table, row, cell, element, index)
        }
    }
}
