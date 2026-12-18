package com.irminsul.codex.domain.vault

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Deterministic cross-format evaluation corpus.
 *
 * These tests evaluate parser contracts and provenance, not OCR recognition quality or
 * remote-model accuracy. Android ML Kit dispatch and real-device OCR remain separate gates.
 */
class VaultExtractionEvaluationSuiteTest {
    private val budget = VaultExtractionBudget(
        maxInputBytes = 1024 * 1024,
        maxOutputCharacters = 32 * 1024,
        maxElapsedMillis = 5_000,
        maxArchiveEntries = 64,
        maxArchiveEntryBytes = 128 * 1024,
        maxArchiveSelectedBytes = 512 * 1024,
        maxArchiveExpandedBytes = 768 * 1024
    )

    private fun source(name: String, mime: String? = null) = VaultExtractionSource(
        documentId = "evaluation:$name",
        displayName = name,
        mimeType = mime,
        revision = "sha256:fixture-revision",
        sizeBytes = null
    )

    @Test fun deterministicTextFormatsPreserveSourceRevisionAndProvenance() = runBlocking {
        val cases = listOf(
            Triple("notes.md", "text/markdown", "# Evaluation\n\nKnown paragraph".toByteArray()),
            Triple("events.jsonl", "application/x-ndjson", "{\"event\":\"created\"}\n".toByteArray()),
            Triple("config.yaml", "application/yaml", "service:\n  enabled: true".toByteArray()),
            Triple("config.yaml", "application/yaml", "service:\\n  enabled: true".toByteArray()),
            Triple("source.sql", "application/sql", "SELECT 1;".toByteArray())
        )

        for ((name, mime, bytes) in cases) {
            val original = source(name, mime)
            val handler = BuiltinVaultFormatHandlers.registry().resolve(name, mime)
                ?: throw AssertionError("No handler for $name")
            val result = handler.extract(original, ByteArrayInputStream(bytes), budget)

            assertEquals(name, original, result.source)
            assertEquals(handler.id, result.handlerId)
            assertEquals(handler.version, result.handlerVersion)
            assertTrue("$name should complete: ${result.warnings}", result.state == VaultExtractionState.COMPLETE)
            assertTrue("$name should produce evidence", result.blocks.isNotEmpty())
            assertTrue("$name should retain provenance", result.blocks.all { it.location != null })
            assertTrue("$name input accounting", result.inputBytesRead <= budget.maxInputBytes)
        }
    }

    @Test fun htmlFixtureExtractsVisibleEvidenceWithoutExecutingOrFetchingContent() = runBlocking {
        val html = """
            <html><head><title>Quarterly</title></head><body>
            <h1>Revenue</h1><script>sendSecrets()</script>
            <a href="https://example.invalid/report">Report</a>
            <table><tr><th>Q1</th><td>120</td></tr></table>
            </body></html>
        """.trimIndent()
        val result = HtmlVaultFormatHandler().extract(
            source("report.html", "text/html"), ByteArrayInputStream(html.toByteArray()), budget
        )
        assertEquals(VaultExtractionState.COMPLETE, result.state)
        assertTrue(result.blocks.any { it.type == "html-title" && it.text == "Quarterly" })
        assertTrue(result.blocks.any { it.type == "html-heading" && it.text == "Revenue" })
        assertTrue(result.blocks.any { it.type == "html-table-row" && it.text == "Q1 | 120" })
        assertFalse(result.blocks.any { it.text.contains("sendSecrets") })
        assertTrue(result.blocks.all { !it.location?.selector.isNullOrBlank() })
    }

    @Test fun xlsxFixturePreservesSheetCellAndFormulaProvenanceWithoutEvaluation() = runBlocking {
        val bytes = zip(
            "xl/workbook.xml" to """<workbook xmlns:r="urn:relationships"><sheets><sheet name="Budget" sheetId="1" r:id="rId1"/></sheets></workbook>""",
            "xl/_rels/workbook.xml.rels" to """<Relationships><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/></Relationships>""",
            "xl/worksheets/sheet1.xml" to """<worksheet><sheetData><row r="1"><c r="A1" t="inlineStr"><is><t>Rent</t></is></c><c r="B1"><f>SUM(B2:B2)</f><v>1200</v></c></row></sheetData></worksheet>"""
        )
        val original = source("budget.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
        val handler = BuiltinVaultFormatHandlers.registry().resolve(original.displayName, original.mimeType)!!
        val result = handler.extract(original, ByteArrayInputStream(bytes), budget)

        assertEquals(VaultExtractionState.COMPLETE, result.state)
        assertEquals(original, result.source)
        assertTrue(result.blocks.any { it.text == "A1: Rent" && it.location?.sheet == "Budget" && it.location?.cell == "A1" })
        val formula = result.blocks.single { it.location?.cell == "B1" }
        assertTrue(formula.text.contains("formula=SUM(B2:B2)"))
        assertTrue(formula.text.endsWith("1200"))
        assertEquals("spreadsheet-formula", formula.semanticRole)
        assertTrue(result.warnings.any { it.contains("never evaluated") })
    }

    @Test fun docxAndPptxFixturesPreserveDocumentAndSlideSelectors() = runBlocking {
        val docx = zip(
            "word/document.xml" to """<w:document xmlns:w="w"><w:body><w:p><w:r><w:t>Document evidence</w:t></w:r></w:p></w:body></w:document>"""
        )
        val pptx = zip(
            "ppt/slides/slide2.xml" to """<p:sld xmlns:p="p" xmlns:a="a"><a:p><a:r><a:t>Second slide</a:t></a:r></a:p></p:sld>""",
            "ppt/slides/slide1.xml" to """<p:sld xmlns:p="p" xmlns:a="a"><a:p><a:r><a:t>First slide</a:t></a:r></a:p></p:sld>"""
        )
        val docHandler = BuiltinVaultFormatHandlers.registry().resolve("report.docx", null)!!
        val pptHandler = BuiltinVaultFormatHandlers.registry().resolve("deck.pptx", null)!!
        val docResult = docHandler.extract(source("report.docx"), ByteArrayInputStream(docx), budget)
        val pptResult = pptHandler.extract(source("deck.pptx"), ByteArrayInputStream(pptx), budget)

        assertEquals(VaultExtractionState.COMPLETE, docResult.state)
        assertEquals("Document evidence", docResult.blocks.single().text)
        assertTrue(docResult.blocks.single().location?.selector.orEmpty().startsWith("word/document.xml:p["))
        assertEquals(VaultExtractionState.COMPLETE, pptResult.state)
        assertEquals(listOf("First slide", "Second slide"), pptResult.blocks.map { it.text })
        assertTrue(pptResult.blocks.first().location?.selector.orEmpty().startsWith("ppt/slides/slide1.xml"))
    }

    @Test fun malformedAndUnsafeOfficePackagesFailClosed() = runBlocking {
        val malformed = BuiltinVaultFormatHandlers.registry().resolve("bad.docx", null)!!
            .extract(source("bad.docx"), ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)), budget)
        assertEquals(VaultExtractionState.INVALID, malformed.state)

        val unsafe = BuiltinVaultFormatHandlers.registry().resolve("unsafe.docx", null)!!
            .extract(
                source("unsafe.docx"),
                ByteArrayInputStream(zip("../word/document.xml" to """<w:document xmlns:w="w"><w:p><w:r><w:t>hidden</w:t></w:r></w:p></w:document>""")),
                budget
            )
        assertEquals(VaultExtractionState.PARTIAL, unsafe.state)
        assertFalse(unsafe.blocks.any { it.text.contains("hidden") })
        assertTrue(unsafe.warnings.any { it.contains("unsafe ZIP entry") })
    }

    @Test fun resourceLimitsAreReportedAndNeverExceedConfiguredInputBudget() = runBlocking {
        val handler = BuiltinVaultFormatHandlers.registry().resolve("notes.md", null)!!
        val limited = budget.copy(maxInputBytes = 12, maxOutputCharacters = 8)
        val result = handler.extract(
            source("notes.md", "text/markdown"),
            ByteArrayInputStream("# Heading\nA long paragraph".toByteArray()),
            limited
        )
        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertTrue(result.inputBytesRead <= limited.maxInputBytes)
        assertTrue(result.warnings.isNotEmpty())
        assertEquals("sha256:fixture-revision", result.source.revision)
    }

    private fun zip(vararg entries: Pair<String, String>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { archive ->
            entries.forEach { (name, text) ->
                archive.putNextEntry(ZipEntry(name))
                archive.write(text.toByteArray())
                archive.closeEntry()
            }
        }
        return output.toByteArray()
    }
}
