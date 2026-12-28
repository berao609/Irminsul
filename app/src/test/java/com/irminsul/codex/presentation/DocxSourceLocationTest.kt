package com.irminsul.codex.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DocxSourceLocationTest {
    @Test
    fun formatsMainDocumentParagraph() {
        val location = requireNotNull(DocxSourceLocation.parse("word/document.xml:p[4]"))
        assertEquals("Main document · Paragraph 4", location.displayLabel())
    }

    @Test
    fun formatsExactTableCellParagraphCoordinates() {
        val location = requireNotNull(
            DocxSourceLocation.parse("word/document.xml:tbl[2]/tr[3]/tc[1]/p[7]")
        )
        assertEquals(
            "Main document · Table 2 · Row 3 · Cell 1 · Paragraph 7",
            location.displayLabel()
        )
    }

    @Test
    fun formatsEquationAndOtherPackageParts() {
        assertEquals(
            "Main document · Table 1 · Row 1 · Cell 2 · Equation 3",
            requireNotNull(
                DocxSourceLocation.parse("word/document.xml:tbl[1]/tr[1]/tc[2]/oMath[3]")
            ).displayLabel()
        )
        assertEquals(
            "Footnotes · Paragraph 1",
            requireNotNull(DocxSourceLocation.parse("word/footnotes.xml:p[1]")).displayLabel()
        )
        assertEquals(
            "Header · 2 · Paragraph 1",
            requireNotNull(DocxSourceLocation.parse("word/header2.xml:p[1]")).displayLabel()
        )
    }

    @Test
    fun rejectsMalformedOrNonCanonicalSelectors() {
        listOf(
            "",
            "word/../document.xml:p[1]",
            "word/document.xml:p[0]",
            "word/document.xml:tbl[1]/tr[0]/tc[1]/p[2]",
            "word/document.xml:tbl[1]/p[2]",
            "word/document.xml:p[1] trailing",
            "word/media/image1.png:p[1]"
        ).forEach { assertNull(DocxSourceLocation.parse(it)) }
    }
}
