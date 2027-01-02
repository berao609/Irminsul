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
        assertEquals(
            listOf("word/document.xml:p[1]", "word/document.xml:tbl[1]/tr[1]/tc[1]/p[2]"),
            result.blocks.map { it.location?.selector }
        )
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
        val slideOne = """<p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><a:p><a:r><a:t>First slide</a:t></a:r></a:p></p:sld>"""
        val slideTwo = """<p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><a:p><a:r><a:t>Second slide</a:t></a:r></a:p></p:sld>"""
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
        val xml = """<!DOCTYPE w:document [<!ENTITY secret SYSTEM "file:///etc/passwd">]><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:r><w:t>&secret;</w:t></w:r></w:p></w:document>"""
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
        val xml = """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:r><w:t>Too much text</w:t></w:r></w:p></w:document>"""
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
        val xml = """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:r><w:t>Do not read</w:t></w:r></w:p></w:document>"""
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

    @Test fun randomBytesAreRejectedAsInvalidZipPackage() = runBlocking {
        val source = VaultExtractionSource("docx-random", "random.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-random", null)
        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source, ByteArrayInputStream("not a zip archive".toByteArray()), budget
        )
        assertEquals(VaultExtractionState.INVALID, result.state)
        assertTrue(result.blocks.isEmpty())
    }

    @Test fun missingEndOfCentralDirectoryIsRejected() = runBlocking {
        val source = VaultExtractionSource("docx-no-eocd", "no-eocd.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-no-eocd", null)
        val valid = zip("word/document.xml" to """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:r><w:t>Readable local entry</w:t></w:r></w:p></w:document>""")
        val withoutEocd = valid.copyOf(valid.size - 22)
        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source, ByteArrayInputStream(withoutEocd), budget
        )
        assertEquals(VaultExtractionState.INVALID, result.state)
        assertTrue(result.blocks.isEmpty())
        assertTrue(result.warnings.any { it.contains("central-directory") || it.contains("end-of-central-directory") })
    }

    @Test fun truncatedCentralDirectoryIsRejected() = runBlocking {
        val source = VaultExtractionSource("docx-truncated-directory", "truncated-directory.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-truncated-directory", null)
        val valid = zip("word/document.xml" to """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:r><w:t>Readable local entry</w:t></w:r></w:p></w:document>""")
        val truncated = valid.copyOf(valid.size - 8)
        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source, ByteArrayInputStream(truncated), budget
        )
        assertEquals(VaultExtractionState.INVALID, result.state)
        assertTrue(result.blocks.isEmpty())
    }

    @Test fun truncatedLocalPayloadIsRejected() = runBlocking {
        val source = VaultExtractionSource("docx-truncated-payload", "truncated-payload.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-truncated-payload", null)
        val valid = zip("word/document.xml" to """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:r><w:t>Payload that must remain complete</w:t></w:r></w:p></w:document>""")
        val truncated = valid.copyOf(valid.size - 60)
        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source, ByteArrayInputStream(truncated), budget
        )
        assertEquals(VaultExtractionState.INVALID, result.state)
        assertTrue(result.blocks.isEmpty())
    }

    @Test fun centralDirectoryEntryCountMismatchIsRejected() = runBlocking {
        val source = VaultExtractionSource("docx-count-mismatch", "count-mismatch.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-count-mismatch", null)
        val bytes = zip("word/document.xml" to """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:r><w:t>Body</w:t></w:r></w:p></w:document>""")
        val eocd = (bytes.size - 22 downTo 0).first { offset ->
            (bytes[offset].toInt() and 0xff) == 0x50 &&
                (bytes[offset + 1].toInt() and 0xff) == 0x4b &&
                (bytes[offset + 2].toInt() and 0xff) == 0x05 &&
                (bytes[offset + 3].toInt() and 0xff) == 0x06
        }
        bytes[eocd + 10] = 2
        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source, ByteArrayInputStream(bytes), budget
        )
        assertEquals(VaultExtractionState.INVALID, result.state)
        assertTrue(result.blocks.isEmpty())
        assertTrue(result.warnings.any { it.contains("entry count") })
    }

    @Test fun corruptedDataDescriptorCrcIsRejected() = runBlocking {
        val source = VaultExtractionSource("docx-crc", "crc.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-crc", null)
        val bytes = zip("word/document.xml" to """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:r><w:t>CRC protected content</w:t></w:r></w:p></w:document>""")
        val descriptor = (0 until bytes.size - 8).firstOrNull { offset ->
            (bytes[offset].toInt() and 0xff) == 0x50 &&
                (bytes[offset + 1].toInt() and 0xff) == 0x4b &&
                (bytes[offset + 2].toInt() and 0xff) == 0x07 &&
                (bytes[offset + 3].toInt() and 0xff) == 0x08
        } ?: error("Expected a ZIP data descriptor.")
        bytes[descriptor + 4] = (bytes[descriptor + 4].toInt() xor 0x01).toByte()
        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source, ByteArrayInputStream(bytes), budget
        )
        assertEquals(VaultExtractionState.INVALID, result.state)
        assertTrue(result.blocks.isEmpty())
    }

    @Test fun centralDirectoryNameMustMatchStreamedLocalEntry() = runBlocking {
        val source = VaultExtractionSource("docx-central-name", "central-name.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-central-name", null)
        val bytes = zip("word/document.xml" to """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:r><w:t>Do not trust mismatch</w:t></w:r></w:p></w:document>""")
        val central = centralDirectoryOffset(bytes)
        bytes[central + 46] = 'x'.code.toByte()

        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source, ByteArrayInputStream(bytes), budget
        )

        assertEquals(VaultExtractionState.INVALID, result.state)
        assertTrue(result.blocks.isEmpty())
        assertTrue(result.warnings.any { it.contains("central directory does not match") })
    }

    @Test fun centralDirectoryCrcMustMatchStreamedEntry() = runBlocking {
        val source = VaultExtractionSource("docx-central-crc", "central-crc.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-central-crc", null)
        val bytes = zip("word/document.xml" to """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:r><w:t>CRC binding</w:t></w:r></w:p></w:document>""")
        val central = centralDirectoryOffset(bytes)
        bytes[central + 16] = (bytes[central + 16].toInt() xor 0x01).toByte()

        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source, ByteArrayInputStream(bytes), budget
        )

        assertEquals(VaultExtractionState.INVALID, result.state)
        assertTrue(result.blocks.isEmpty())
        assertTrue(result.warnings.any { it.contains("metadata does not match") })
    }

    @Test fun centralDirectoryLocalOffsetMustPointToMatchingLocalHeader() = runBlocking {
        val source = VaultExtractionSource("docx-central-offset", "central-offset.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-central-offset", null)
        val bytes = zip("word/document.xml" to """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:r><w:t>Offset binding</w:t></w:r></w:p></w:document>""")
        val central = centralDirectoryOffset(bytes)
        writeLittleEndian32(bytes, central + 42, 1)

        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source, ByteArrayInputStream(bytes), budget
        )

        assertEquals(VaultExtractionState.INVALID, result.state)
        assertTrue(result.blocks.isEmpty())
        assertTrue(result.warnings.any { it.contains("local file header") })
    }

    @Test fun duplicateLocalEntryNamesInvalidateThePackageInsteadOfChoosingOne() = runBlocking {
        val source = VaultExtractionSource("docx-duplicate-entry", "duplicate.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-duplicate", null)
        val firstName = "word/document.xml"
        val secondName = "word/endnotes.xml"
        val bytes = zip(
            firstName to """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:r><w:t>First body</w:t></w:r></w:p></w:document>""",
            secondName to """<w:endnotes xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:endnote><w:p><w:r><w:t>Second body</w:t></w:r></w:p></w:endnote></w:endnotes>"""
        )
        val firstCentral = centralDirectoryOffset(bytes)
        val firstNameLength = bytes[firstCentral + 28].toInt() and 0xff
        val firstExtraLength = bytes[firstCentral + 30].toInt() and 0xff or
            ((bytes[firstCentral + 31].toInt() and 0xff) shl 8)
        val firstCommentLength = bytes[firstCentral + 32].toInt() and 0xff or
            ((bytes[firstCentral + 33].toInt() and 0xff) shl 8)
        val secondCentral = firstCentral + 46 + firstNameLength + firstExtraLength + firstCommentLength
        val secondLocal = readLittleEndian32(bytes, secondCentral + 42).toInt()
        val duplicateName = firstName.toByteArray()
        assertEquals(secondName.length, duplicateName.size)
        duplicateName.copyInto(bytes, secondLocal + 30)
        duplicateName.copyInto(bytes, secondCentral + 46)

        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source, ByteArrayInputStream(bytes), budget
        )

        assertEquals(VaultExtractionState.INVALID, result.state)
        assertTrue(result.blocks.isEmpty())
        assertTrue(result.warnings.any { it.contains("Duplicate ZIP") })
    }

    private fun centralDirectoryOffset(bytes: ByteArray): Int {
        val eocd = (bytes.size - 22 downTo 0).first { offset ->
            (bytes[offset].toInt() and 0xff) == 0x50 &&
                (bytes[offset + 1].toInt() and 0xff) == 0x4b &&
                (bytes[offset + 2].toInt() and 0xff) == 0x05 &&
                (bytes[offset + 3].toInt() and 0xff) == 0x06
        }
        return readLittleEndian32(bytes, eocd + 16).toInt()
    }

    private fun readLittleEndian32(bytes: ByteArray, offset: Int): Long =
        (bytes[offset].toLong() and 0xff) or
            ((bytes[offset + 1].toLong() and 0xff) shl 8) or
            ((bytes[offset + 2].toLong() and 0xff) shl 16) or
            ((bytes[offset + 3].toLong() and 0xff) shl 24)

    private fun writeLittleEndian32(bytes: ByteArray, offset: Int, value: Int) {
        repeat(4) { index -> bytes[offset + index] = (value ushr (index * 8)).toByte() }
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

    @Test fun docxExtractsFootnotesEndnotesHeadersAndFootersInStablePartOrder() = runBlocking {
        val parts = listOf(
            "word/document.xml" to """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:r><w:t>Body</w:t></w:r></w:p></w:document>""",
            "word/footnotes.xml" to """<w:footnotes xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:footnote><w:p><w:r><w:t>Footnote</w:t></w:r></w:p></w:footnote></w:footnotes>""",
            "word/endnotes.xml" to """<w:endnotes xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:endnote><w:p><w:r><w:t>Endnote</w:t></w:r></w:p></w:endnote></w:endnotes>""",
            "word/header1.xml" to """<w:hdr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:r><w:t>Header</w:t></w:r></w:p></w:hdr>""",
            "word/footer1.xml" to """<w:ftr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:r><w:t>Footer</w:t></w:r></w:p></w:ftr>"""
        )
        val source = VaultExtractionSource("docx-parts", "parts.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-parts", null)

        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source, ByteArrayInputStream(zip(*parts.toTypedArray())), budget
        )

        assertEquals("warnings=${result.warnings}", VaultExtractionState.COMPLETE, result.state)
        assertEquals(listOf("Body", "Footnote", "Endnote", "Header", "Footer"), result.blocks.map { it.text })
        assertEquals(
            listOf("word/document.xml", "word/footnotes.xml", "word/endnotes.xml", "word/header1.xml", "word/footer1.xml"),
            result.blocks.map { it.location?.selector?.substringBefore(":p[") }
        )
        assertEquals((0..4).toList(), result.blocks.map { it.readingOrder })
    }

    @Test fun truncatedXmlPartIsRejectedInsteadOfReturningCompleteText() = runBlocking {
        val source = VaultExtractionSource("docx-truncated", "truncated.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-truncated", null)
        val xml = """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:r><w:t>Readable prefix</w:t></w:r></w:p>"""
        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source, ByteArrayInputStream(zip("word/document.xml" to xml)), budget
        )

        assertEquals(VaultExtractionState.INVALID, result.state)
        assertTrue(result.blocks.isEmpty())
        assertTrue(result.warnings.any { it.contains("all elements were closed") })
    }

    @Test fun malformedLaterDocxPartPreservesEarlierBlocksAndReportsPartial() = runBlocking {
        val source = VaultExtractionSource("docx-partial", "partial.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-partial", null)
        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source,
            ByteArrayInputStream(zip(
                "word/document.xml" to """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:r><w:t>Readable body</w:t></w:r></w:p></w:document>""",
                "word/footnotes.xml" to """<w:footnotes xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:footnote><w:p>"""
            )),
            budget
        )

        assertEquals(VaultExtractionState.PARTIAL, result.state)
        assertEquals(listOf("Readable body"), result.blocks.map { it.text })
        assertTrue(result.warnings.any { it.contains("Could not parse word/footnotes.xml") })
    }

    @Test fun archiveEntryCountBudgetIncludesIrrelevantPackageParts() = runBlocking {
        val source = VaultExtractionSource("docx-entry-count", "entries.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-entry-count", null)
        val limited = budget.copy(maxArchiveEntries = 1)
        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source,
            ByteArrayInputStream(zip(
                "docProps/core.xml" to "<core/>",
                "word/document.xml" to """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:r><w:t>Text</w:t></w:r></w:p></w:document>"""
            )),
            limited
        )

        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertTrue(result.blocks.isEmpty())
        assertTrue(result.warnings.any { it.contains("archive-entry") })
    }

    @Test fun selectedXmlAggregateBudgetStopsBeforeUnboundedRetention() = runBlocking {
        val source = VaultExtractionSource("docx-selected-budget", "selected.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-selected", null)
        val limited = budget.copy(maxArchiveSelectedBytes = 32)
        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source,
            ByteArrayInputStream(zip(
                "word/document.xml" to """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:r><w:t>Selected XML exceeds the configured byte budget</w:t></w:r></w:p></w:document>"""
            )),
            limited
        )

        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertTrue(result.blocks.isEmpty())
        assertTrue(result.warnings.any { it.contains("archive-entry, expanded-byte, or time budget") })
    }

    @Test fun xmlNestingDepthBudgetRejectsDeeplyNestedOfficeContent() = runBlocking {
        val source = VaultExtractionSource("docx-depth", "deep.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-depth", null)
        val xml = """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>Deep</w:t></w:r></w:p></w:body></w:document>"""
        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source, ByteArrayInputStream(zip("word/document.xml" to xml)), budget.copy(maxNestingDepth = 3)
        )

        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertTrue(result.blocks.isEmpty())
        assertTrue(result.warnings.any { it.contains("output or record budget") })
    }

    @Test fun recordBudgetDoesNotReturnACompleteTruncatedDocument() = runBlocking {
        val source = VaultExtractionSource("docx-record-budget", "records.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-records", null)
        val xml = """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:r><w:t>One</w:t></w:r></w:p><w:p><w:r><w:t>Two</w:t></w:r></w:p></w:document>"""
        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source, ByteArrayInputStream(zip("word/document.xml" to xml)), budget.copy(maxRecords = 1)
        )

        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertTrue(result.blocks.isEmpty())
        assertTrue(result.warnings.any { it.contains("output or record budget") })
    }

    @Test fun utf16DoctypeIsRejectedBeforeXmlParsing() = runBlocking {
        val xml = """<!DOCTYPE w:document [<!ENTITY secret SYSTEM "file:///etc/passwd">]><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:r><w:t>&secret;</w:t></w:r></w:p></w:document>"""
        val source = VaultExtractionSource("docx-utf16-doctype", "utf16.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-utf16", null)
        val bytes = zipBytes("word/document.xml", xml.toByteArray(Charsets.UTF_16LE))
        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source, ByteArrayInputStream(bytes), budget
        )

        assertEquals(VaultExtractionState.INVALID, result.state)
        assertTrue(result.blocks.isEmpty())
        assertTrue(result.warnings.any { it.contains("DOCTYPE") })
    }

    @Test fun externalRelationshipsAreIgnoredAndNeverFetched() = runBlocking {
        val source = VaultExtractionSource("docx-relationships", "relationships.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-relationships", null)
        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source,
            ByteArrayInputStream(zip(
                "word/document.xml" to """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:r><w:t>Local text</w:t></w:r></w:p></w:document>""",
                "word/_rels/document.xml.rels" to """<Relationships><Relationship Target="file:///etc/passwd" TargetMode="External"/></Relationships>"""
            )),
            budget
        )

        assertEquals(VaultExtractionState.COMPLETE, result.state)
        assertEquals(listOf("Local text"), result.blocks.map { it.text })
        assertFalse(result.blocks.any { it.text.contains("passwd") })
    }


    @Test fun unsafeZipPathVariantsAreIgnoredWithoutLosingCanonicalDocumentText() = runBlocking {
        val unsafeNames = listOf(
            "/word/document.xml",
            "C:/word/document.xml",
            "word/../document.xml",
            "word/./document.xml",
            "word\\\\document.xml",
            "\\\\server\\\\share\\\\document.xml"
        )
        val entries = buildList {
            add("word/document.xml" to """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:r><w:t>Canonical body</w:t></w:r></w:p></w:document>""")
            unsafeNames.forEachIndexed { index, name ->
                add(name to """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:r><w:t>Untrusted $index</w:t></w:r></w:p></w:document>""")
            }
        }
        val source = VaultExtractionSource(
            "docx-path-variants", "paths.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-paths", null
        )
        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source, ByteArrayInputStream(zip(*entries.toTypedArray())), budget
        )

        assertEquals(VaultExtractionState.PARTIAL, result.state)
        assertEquals(listOf("Canonical body"), result.blocks.map { it.text })
        assertTrue(result.warnings.any { it.contains("unsafe ZIP entry path") })
    }


    @Test fun encryptedZipEntriesAreRejectedWithoutExtractingContent() = runBlocking {
        val bytes = mutateSingleEntryZip { archive, local, central, _ ->
            writeU16(archive, local + 6, readU16(archive, local + 6) or 0x0001)
            writeU16(archive, central + 8, readU16(archive, central + 8) or 0x0001)
        }
        assertInvalidDocxArchive(bytes, "docx-encrypted")
    }

    @Test fun unsupportedZipCompressionMethodsAreRejectedWithoutExtractingContent() = runBlocking {
        val bytes = mutateSingleEntryZip { archive, local, central, _ ->
            writeU16(archive, local + 8, 99)
            writeU16(archive, central + 10, 99)
        }
        assertInvalidDocxArchive(bytes, "docx-unsupported-compression")
    }

    @Test fun zip64SentinelMetadataIsRejectedWithoutExtractingContent() = runBlocking {
        val bytes = mutateSingleEntryZip { archive, _, _, eocd ->
            writeU16(archive, eocd + 10, 0xffff)
        }
        assertInvalidDocxArchive(bytes, "docx-zip64")
    }

    @Test fun multiDiskZipMetadataIsRejectedWithoutExtractingContent() = runBlocking {
        val bytes = mutateSingleEntryZip { archive, _, _, eocd ->
            writeU16(archive, eocd + 4, 1)
        }
        assertInvalidDocxArchive(bytes, "docx-multidisk")
    }

    private suspend fun assertInvalidDocxArchive(bytes: ByteArray, id: String) {
        val source = VaultExtractionSource(
            id, "$id.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "revision", null
        )
        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source, ByteArrayInputStream(bytes), budget
        )
        assertEquals("id=$id warnings=${result.warnings}", VaultExtractionState.INVALID, result.state)
        assertTrue("id=$id blocks=${result.blocks}", result.blocks.isEmpty())
    }

    private fun mutateSingleEntryZip(
        mutation: (ByteArray, Int, Int, Int) -> Unit
    ): ByteArray {
        val xml = """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:r><w:t>Must not escape</w:t></w:r></w:p></w:document>"""
        val archive = zip("word/document.xml" to xml)
        fun u16(offset: Int): Int =
            (archive[offset].toInt() and 0xff) or ((archive[offset + 1].toInt() and 0xff) shl 8)
        fun u32(offset: Int): Long =
            u16(offset).toLong() or (u16(offset + 2).toLong() shl 16)
        val eocd = (archive.size - 22 downTo maxOf(0, archive.size - 22 - 0xffff))
            .firstOrNull { offset ->
                offset + 22 <= archive.size && u32(offset) == 0x06054b50L &&
                    offset + 22 + u16(offset + 20) == archive.size
            } ?: error("Test ZIP has no end-of-central-directory record")
        val central = u32(eocd + 16).toInt()
        val local = u32(central + 42).toInt()
        mutation(archive, local, central, eocd)
        return archive
    }

    private fun readU16(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)

    private fun writeU16(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = (value and 0xff).toByte()
        bytes[offset + 1] = ((value ushr 8) and 0xff).toByte()
    }

    private fun zipBytes(name: String, content: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { archive ->
            archive.putNextEntry(ZipEntry(name))
            archive.write(content)
            archive.closeEntry()
        }
        return output.toByteArray()
    }


    @Test fun foreignNamespaceParagraphsAreNotMistakenForDocxText() = runBlocking {
        val source = VaultExtractionSource("docx-foreign-ns", "foreign.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-foreign-ns", null)
        val xml = """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" xmlns:x="urn:untrusted-extension"><w:body><w:p><w:r><w:t>Canonical text</w:t></w:r><x:p><x:r><x:t>Injected foreign text</x:t></x:r></x:p></w:p></w:body></w:document>"""
        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source, ByteArrayInputStream(zip("word/document.xml" to xml)), budget
        )

        assertEquals(VaultExtractionState.COMPLETE, result.state)
        assertEquals(listOf("Canonical text"), result.blocks.map { it.text })
    }

    @Test fun pptxTextRequiresDrawingMlNamespace() = runBlocking {
        val source = VaultExtractionSource("pptx-namespace", "namespace.pptx", OpenXmlOfficeFormatHandler.PPTX_MIME, "rev-pptx-ns", null)
        val xml = """<p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:x="urn:untrusted-extension"><a:p><a:r><a:t>Slide text</a:t></a:r><x:p><x:r><x:t>Injected text</x:t></x:r></x:p></a:p></p:sld>"""
        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.PPTX).extract(
            source, ByteArrayInputStream(zip("ppt/slides/slide1.xml" to xml)), budget
        )

        assertEquals(VaultExtractionState.COMPLETE, result.state)
        assertEquals(listOf("Slide text"), result.blocks.map { it.text })
    }


    @Test fun docxRejectsForeignRootEvenWhenNestedElementsUseCanonicalWordNamespace() = runBlocking {
        val source = VaultExtractionSource("docx-root-spoof", "root-spoof.docx", OpenXmlOfficeFormatHandler.DOCX_MIME, "rev-root-spoof", null)
        val xml = """<x:document xmlns:x="urn:untrusted-root" xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>Spoofed text</w:t></w:r></w:p></w:body></x:document>"""
        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source, ByteArrayInputStream(zip("word/document.xml" to xml)), budget
        )

        assertEquals(VaultExtractionState.INVALID, result.state)
        assertTrue(result.blocks.isEmpty())
        assertTrue(result.warnings.any { it.contains("root element or namespace is invalid") })
    }

    @Test fun pptxRejectsForeignPresentationRootWithValidDrawingMlChildren() = runBlocking {
        val source = VaultExtractionSource("pptx-root-spoof", "root-spoof.pptx", OpenXmlOfficeFormatHandler.PPTX_MIME, "rev-pptx-root-spoof", null)
        val xml = """<x:sld xmlns:x="urn:untrusted-root" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><a:p><a:r><a:t>Spoofed slide text</a:t></a:r></a:p></x:sld>"""
        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.PPTX).extract(
            source, ByteArrayInputStream(zip("ppt/slides/slide1.xml" to xml)), budget
        )

        assertEquals(VaultExtractionState.INVALID, result.state)
        assertTrue(result.blocks.isEmpty())
        assertTrue(result.warnings.any { it.contains("root element or namespace is invalid") })
    }


    @Test
    fun docxTableParagraphsRetainExactTableRowCellAndParagraphProvenance() = runBlocking {
        val source = VaultExtractionSource(
            "docx-table-provenance",
            "table.docx",
            OpenXmlOfficeFormatHandler.DOCX_MIME,
            "rev-table",
            null
        )
        val xml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:tbl>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>Cell one</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>Cell two</w:t></w:r></w:p></w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>Second row</w:t></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>
                <w:p><w:r><w:t>After table</w:t></w:r></w:p>
              </w:body>
            </w:document>
        """.trimIndent()
        val result = OpenXmlOfficeFormatHandler(VaultExtractionFormat.DOCX).extract(
            source,
            ByteArrayInputStream(zip("word/document.xml" to xml)),
            budget
        )

        assertEquals(VaultExtractionState.COMPLETE, result.state)
        assertEquals(listOf("Cell one", "Cell two", "Second row", "After table"), result.blocks.map { it.text })
        assertEquals(
            listOf(
                "word/document.xml:tbl[1]/tr[1]/tc[1]/p[1]",
                "word/document.xml:tbl[1]/tr[1]/tc[2]/p[2]",
                "word/document.xml:tbl[1]/tr[2]/tc[1]/p[3]",
                "word/document.xml:p[4]"
            ),
            result.blocks.map { it.location?.selector }
        )
    }
}
