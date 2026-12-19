package com.irminsul.codex.domain.vault

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class OpenXmlOfficeFormatHandlerTest {
    private val budget = VaultExtractionBudget(
        maxInputBytes = 1024 * 1024,
        maxOutputCharacters = 32 * 1024,
        maxElapsedMillis = 2_000,
        maxArchiveEntries = 32,
        maxArchiveEntryBytes = 128 * 1024,
        maxArchiveExpandedBytes = 512 * 1024
    )

    @Test fun registryResolvesDocxAndPptx() {
        val registry = BuiltinVaultFormatHandlers.registry()
        assertEquals(VaultExtractionFormat.DOCX, registry.resolve("report.docx", null)?.format)
        assertEquals(VaultExtractionFormat.PPTX, registry.resolve("deck.pptx", null)?.format)
        assertEquals(VaultExtractionFormat.DOCX, registry.resolve("report", OpenXmlOfficeFormatHandler.DOCX_MIME)?.format)
        assertEquals(VaultExtractionFormat.PPTX, registry.resolve("deck", OpenXmlOfficeFormatHandler.PPTX_MIME)?.format)
    }

    @Test fun docxExtractsParagraphsAndTableCellTextWithPartProvenance() = runBlocking {
        val xml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p><w:r><w:t>Quarterly report</w:t></w:r></w:p>
                <w:tbl><w:tr><w:tc><w:p><w:r><w:t>Revenue</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
              </w:body>
            </w:document>
        """.trimIndent()
        val source = VaultExtractionSource("docx-1", "report.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-1", null)

        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source,
            ByteArrayInputStream(zip("word/document.xml" to xml)),
            budget
        )

        assertEquals("warnings=${result.warnings}", VaultExtractionState.COMPLETE, result.state)
        assertEquals(listOf("Quarterly report", "Revenue"), result.blocks.map { it.text })
        assertTrue(result.blocks.all { it.location?.selector?.startsWith("word/document.xml:p[") == true })
        assertEquals(listOf(0, 1), result.blocks.map { it.readingOrder })
    }

    @Test fun docxOfficeMathIsExtractedAsSeparateEquationBlock() = runBlocking {
        val xml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                xmlns:m="http://schemas.openxmlformats.org/officeDocument/2006/math">
              <w:body>
                <w:p><w:r><w:t>Equation:</w:t></w:r>
                  <m:oMath><m:r><m:t>x</m:t></m:r><m:r><m:t>+</m:t></m:r>
                    <m:r><m:t>y</m:t></m:r><m:r><m:t>=</m:t></m:r><m:r><m:t>z</m:t></m:r></m:oMath>
                </w:p>
              </w:body>
            </w:document>
        """.trimIndent()
        val source = VaultExtractionSource("docx-math", "equation.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-math", null)
        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source, ByteArrayInputStream(zip("word/document.xml" to xml)), budget
        )
        assertEquals("warnings=${result.warnings}", VaultExtractionState.COMPLETE, result.state)
        val equation = result.blocks.single { it.type == "docx-equation" }
        assertEquals("x+y=z", equation.text)
        assertEquals("equation", equation.semanticRole)
        assertTrue(equation.location?.selector.orEmpty().contains(":oMath[1]"))
        assertEquals("openxml-omml-to-latex", equation.recognitionMethod)
        assertEquals(equation.text, equation.alternateRepresentations["latex"])
    }

    @Test fun docxCommonOmmlStructuresProduceExplicitLatexRepresentation() = runBlocking {
        val xml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                xmlns:m="http://schemas.openxmlformats.org/officeDocument/2006/math">
              <w:body>
                <w:p><m:oMath>
                  <m:f><m:num><m:r><m:t>x</m:t></m:r></m:num><m:den><m:r><m:t>y</m:t></m:r></m:den></m:f>
                </m:oMath></w:p>
                <w:p><m:oMath>
                  <m:sSup><m:e><m:r><m:t>a</m:t></m:r></m:e><m:sup><m:r><m:t>2</m:t></m:r></m:sup></m:sSup>
                </m:oMath></w:p>
                <w:p><m:oMath>
                  <m:rad><m:radPr><m:degHide m:val="1"/></m:radPr><m:deg/><m:e><m:r><m:t>z</m:t></m:r></m:e></m:rad>
                </m:oMath></w:p>
              </w:body>
            </w:document>
        """.trimIndent()
        val source = VaultExtractionSource("docx-latex", "equations.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-latex", null)
        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source, ByteArrayInputStream(zip("word/document.xml" to xml)), budget
        )

        assertEquals("warnings=${result.warnings}", VaultExtractionState.COMPLETE, result.state)
        val equations = result.blocks.filter { it.type == "docx-equation" }
        assertEquals(3, equations.size)
        assertEquals("\\frac{x}{y}", equations[0].text)
        assertEquals("a^{2}", equations[1].text)
        assertEquals("\\sqrt{z}", equations[2].text)
        assertTrue(equations.all { it.alternateRepresentations["latex"] == it.text })
        assertTrue(equations.all { it.recognitionMethod == "openxml-omml-to-latex" })
        assertTrue(equations.all { it.location?.selector?.contains("oMath[") == true })
    }

    @Test fun docxOperatorsDelimitersAndAccentsConvertWithStructure() = runBlocking {
        val xml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                xmlns:m="http://schemas.openxmlformats.org/officeDocument/2006/math">
              <w:body>
                <w:p><m:oMath><m:nary><m:naryPr><m:chr m:val="∫"/></m:naryPr>
                  <m:sub><m:r><m:t>0</m:t></m:r></m:sub><m:sup><m:r><m:t>1</m:t></m:r></m:sup>
                  <m:e><m:r><m:t>x</m:t></m:r></m:e></m:nary></m:oMath></w:p>
                <w:p><m:oMath><m:d><m:dPr><m:begChr m:val="("/><m:endChr m:val=")"/></m:dPr>
                  <m:e><m:r><m:t>x</m:t></m:r></m:e></m:d></m:oMath></w:p>
                <w:p><m:oMath><m:acc><m:accPr><m:chr m:val="ˆ"/></m:accPr>
                  <m:e><m:r><m:t>x</m:t></m:r></m:e></m:acc></m:oMath></w:p>
                <w:p><m:oMath><m:bar><m:barPr><m:pos m:val="bot"/></m:barPr>
                  <m:e><m:r><m:t>y</m:t></m:r></m:e></m:bar></m:oMath></w:p>
              </w:body>
            </w:document>
        """.trimIndent()
        val source = VaultExtractionSource("docx-operators", "operators.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-operators", null)
        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source, ByteArrayInputStream(zip("word/document.xml" to xml)), budget
        )
        val equations = result.blocks.filter { it.type == "docx-equation" }
        assertEquals("warnings=${result.warnings}", VaultExtractionState.COMPLETE, result.state)
        assertEquals(listOf("\\int_{0}^{1}x", "(x)", "\\hat{x}", "\\underline{y}"), equations.map { it.text })
        assertTrue(equations.all { it.alternateRepresentations["latex"] == it.text })
    }

    @Test fun commonOmmlMatrixStructureConvertsToLatexWithCellAndRowBoundaries() = runBlocking {
        val xml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                xmlns:m="http://schemas.openxmlformats.org/officeDocument/2006/math">
              <w:body><w:p><m:oMath>
                <m:m><m:mPr><m:baseJc m:val="centerGroup"/></m:mPr>
                  <m:mr>
                    <m:e><m:r><m:t>a</m:t></m:r></m:e>
                    <m:e><m:r><m:t>b</m:t></m:r></m:e>
                  </m:mr>
                  <m:mr>
                    <m:e><m:r><m:t>c</m:t></m:r></m:e>
                    <m:e><m:r><m:t>d</m:t></m:r></m:e>
                  </m:mr>
                </m:m>
              </m:oMath></w:p></w:body>
            </w:document>
        """.trimIndent()
        val source = VaultExtractionSource("docx-matrix-supported", "matrix.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-matrix-supported", null)
        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source, ByteArrayInputStream(zip("word/document.xml" to xml)), budget
        )
        val equation = result.blocks.single { it.type == "docx-equation" }
        assertEquals("\\begin{matrix}a & b \\\\ c & d\\end{matrix}", equation.text)
        assertEquals("openxml-omml-to-latex", equation.recognitionMethod)
        assertEquals(equation.text, equation.alternateRepresentations["latex"])
    }

    @Test fun matrixOmmlStructureFallsBackInsteadOfClaimingFlattenedLatex() = runBlocking {
        val xml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                xmlns:m="http://schemas.openxmlformats.org/officeDocument/2006/math">
              <w:body><w:p><m:oMath>
                <m:m>
                  <m:mr><m:e><m:r><m:t>a</m:t></m:r></m:e></m:mr>
                  <m:mr>
                    <m:e><m:r><m:t>b</m:t></m:r></m:e>
                    <m:e><m:r><m:t>c</m:t></m:r></m:e>
                  </m:mr>
                </m:m>
              </m:oMath></w:p></w:body>
            </w:document>
        """.trimIndent()
        val source = VaultExtractionSource("docx-matrix", "matrix.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-matrix", null)
        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source, ByteArrayInputStream(zip("word/document.xml" to xml)), budget
        )
        val equation = result.blocks.single { it.type == "docx-equation" }
        assertEquals("abc", equation.text)
        assertEquals("openxml-omml-token-fallback", equation.recognitionMethod)
        assertTrue(equation.alternateRepresentations.isEmpty())
        assertTrue(equation.warnings.any { it.contains("not fully supported") })
    }

    @Test fun unsupportedOmmlStructurePreservesTokensWithoutClaimingLatex() = runBlocking {
        val xml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                xmlns:m="http://schemas.openxmlformats.org/officeDocument/2006/math">
              <w:body><w:p><m:oMath>
                <m:groupChr><m:groupChrPr/><m:e><m:r><m:t>x+y</m:t></m:r></m:e></m:groupChr>
              </m:oMath></w:p></w:body>
            </w:document>
        """.trimIndent()
        val source = VaultExtractionSource("docx-unsupported", "unsupported.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-unsupported", null)
        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source, ByteArrayInputStream(zip("word/document.xml" to xml)), budget
        )
        val equation = result.blocks.single { it.type == "docx-equation" }
        assertEquals("x+y", equation.text)
        assertEquals("openxml-omml-token-fallback", equation.recognitionMethod)
        assertTrue(equation.alternateRepresentations.isEmpty())
        assertTrue(equation.warnings.any { it.contains("not fully supported") })
    }

    @Test fun pptxSlidesAreExtractedInNumericSlideOrder() = runBlocking {
        val slideOne = """<p:sld xmlns:p="p" xmlns:a="a"><a:p><a:r><a:t>First slide</a:t></a:r></a:p></p:sld>"""
        val slideTwo = """<p:sld xmlns:p="p" xmlns:a="a"><a:p><a:r><a:t>Second slide</a:t></a:r></a:p></p:sld>"""
        val source = VaultExtractionSource("pptx-1", "deck.pptx", OpenXmlOfficeFormatHandler.PPTX_MIME, "rev-1", null)

        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.PPTX).extract(
            source,
            ByteArrayInputStream(zip("ppt/slides/slide2.xml" to slideTwo, "ppt/slides/slide1.xml" to slideOne)),
            budget
        )

        assertEquals(VaultExtractionState.COMPLETE, result.state)
        assertEquals(listOf("First slide", "Second slide"), result.blocks.map { it.text })
        assertTrue(result.blocks.first().location?.selector?.startsWith("ppt/slides/slide1.xml") == true)
    }

    @Test fun xmlDtdAndExternalEntitiesAreRejectedWithoutResolution() = runBlocking {
        val xml = """<!DOCTYPE w:document [<!ENTITY secret SYSTEM "file:///etc/passwd">]><w:document xmlns:w="w"><w:p><w:r><w:t>&secret;</w:t></w:r></w:p></w:document>"""
        val source = VaultExtractionSource("docx-2", "unsafe.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-1", null)

        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source,
            ByteArrayInputStream(zip("word/document.xml" to xml)),
            budget
        )

        assertEquals(VaultExtractionState.INVALID, result.state)
        assertFalse(result.blocks.any { it.text.contains("root:") || it.text.contains("secret") })
    }



    @Test fun paragraphOutputBudgetReturnsResourceLimitedState() = runBlocking {
        val xml = """<w:document xmlns:w="w"><w:p><w:r><w:t>Too much text</w:t></w:r></w:p></w:document>"""
        val source = VaultExtractionSource("docx-5", "bounded.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-1", null)

        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source,
            ByteArrayInputStream(zip("word/document.xml" to xml)),
            budget.copy(maxOutputCharacters = 4)
        )

        assertEquals("warnings=${result.warnings}", VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertTrue(result.blocks.isEmpty())
    }

    @Test fun unsafeArchivePathsAreIgnoredAndReportedAsPartial() = runBlocking {
        val xml = """<w:document xmlns:w="w"><w:p><w:r><w:t>Do not read</w:t></w:r></w:p></w:document>"""
        val source = VaultExtractionSource("docx-4", "unsafe-path.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-1", null)

        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source,
            ByteArrayInputStream(zip("../word/document.xml" to xml)),
            budget
        )

        assertEquals(VaultExtractionState.PARTIAL, result.state)
        assertTrue(result.blocks.isEmpty())
        assertTrue(result.warnings.any { it.contains("unsafe ZIP entry") })
    }

    @Test fun expandedEntryBudgetStopsZipBombStyleContent() = runBlocking {
        val xml = "<w:document xmlns:w=\"w\">" + "<w:p><w:r><w:t>large</w:t></w:r></w:p>".repeat(200) + "</w:document>"
        val source = VaultExtractionSource("docx-3", "large.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-1", null)
        val tightBudget = budget.copy(maxArchiveEntryBytes = 128, maxArchiveExpandedBytes = 256)

        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source,
            ByteArrayInputStream(zip("word/document.xml" to xml)),
            tightBudget
        )

        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertTrue(result.inputBytesRead <= tightBudget.maxInputBytes)
    }

    private fun zip(vararg entries: Pair<String, String>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }
}
