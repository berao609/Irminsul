package com.irminsul.codex.domain.vault

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class XlsxVaultFormatHandlerTest {
    private class EndTrackingInputStream(bytes: ByteArray) : java.io.ByteArrayInputStream(bytes) {
        var reachedEnd = false
            private set
        override fun read(): Int = super.read().also { if (it < 0) reachedEnd = true }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            super.read(buffer, offset, length).also { if (it < 0) reachedEnd = true }
    }

    private fun workbook(extra: Map<String, String> = emptyMap()): ByteArray {
        val parts = linkedMapOf(
            "xl/workbook.xml" to """<workbook xmlns:r="urn:relationships"><sheets><sheet name="Budget" sheetId="1" r:id="rId1"/></sheets></workbook>""",
            "xl/_rels/workbook.xml.rels" to """<Relationships><Relationship Id="rIdStyle" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/></Relationships>""",
            "xl/styles.xml" to """<styleSheet/>""",
            "xl/sharedStrings.xml" to """<sst><si><t>Rent</t></si><si><r><t>Monthly </t></r><r><t>cost</t></r></si></sst>""",
            "xl/worksheets/sheet1.xml" to """<worksheet><sheetData><row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1"><v>1200</v></c></row><row r="2"><c r="A2" t="inlineStr"><is><t>Utilities</t></is></c><c r="B2"><f>SUM(B1:B1)</f><v>1200</v></c></row></sheetData></worksheet>"""
        )
        parts.putAll(extra)
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            parts.forEach { (name, value) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(value.toByteArray())
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }

    private val source = VaultExtractionSource("xlsx-1", "budget.xlsx",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "rev-1", null)
    private val budget = VaultExtractionBudget(1024 * 1024, 32_000, 5_000, maxRecords = 100)

    @Test fun registryResolvesXlsx() {
        assertEquals("builtin.xlsx", BuiltinVaultFormatHandlers.registry()
            .resolve("budget.xlsx", null)?.id)
    }

    @Test fun completeExtractionConsumesTheWholeZipSourceForRevisionHashing() = runBlocking {
        val bytes = workbook()
        val input = EndTrackingInputStream(bytes)
        val result = XlsxVaultFormatHandler().extract(source, input, budget)
        assertEquals(VaultExtractionState.COMPLETE, result.state)
        assertTrue(input.reachedEnd)
        assertEquals(bytes.size.toLong(), result.inputBytesRead)
    }

    @Test fun extractsSharedInlineAndFormulaCellsWithSheetCellProvenance() = runBlocking {
        val result = XlsxVaultFormatHandler().extract(source,
            workbook().inputStream(), budget)
        assertEquals(VaultExtractionState.COMPLETE, result.state)
        assertTrue(result.blocks.any { it.text == "A1: Rent" && it.location?.sheet == "Budget" && it.location.cell == "A1" })
        assertTrue(result.blocks.any { it.text == "B2: formula=SUM(B1:B1); 1200" })
        assertTrue(result.blocks.any { it.text == "A2: Utilities" })
        assertTrue(result.warnings.single().contains("never evaluated"))
    }

    @Test fun rejectsExternalWorksheetRelationships() = runBlocking {
        val invalid = workbook(mapOf(
            "xl/_rels/workbook.xml.rels" to """<Relationships><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="https://example.invalid/sheet.xml" TargetMode="External"/></Relationships>"""
        ))
        val result = XlsxVaultFormatHandler().extract(source, invalid.inputStream(), budget)
        assertEquals(VaultExtractionState.INVALID, result.state)
    }

    @Test fun rejectsXmlDoctypeAndEntityExpansion() = runBlocking {
        val invalid = workbook(mapOf(
            "xl/workbook.xml" to """<!DOCTYPE workbook [<!ENTITY x SYSTEM "file:///etc/passwd">]><workbook>&x;</workbook>"""
        ))
        val result = XlsxVaultFormatHandler().extract(source, invalid.inputStream(), budget)
        assertEquals(VaultExtractionState.INVALID, result.state)
    }

    @Test fun enforcesOutputAndRecordBudgets() = runBlocking {
        val result = XlsxVaultFormatHandler().extract(source, workbook().inputStream(),
            budget.copy(maxRecords = 1))
        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
    }

    @Test fun rejectsUnsafePackagePaths() = runBlocking {
        val invalid = workbook(mapOf("../evil.xml" to "bad"))
        val result = XlsxVaultFormatHandler().extract(source, invalid.inputStream(), budget)
        assertEquals(VaultExtractionState.INVALID, result.state)
    }

    @Test fun limitsIgnoredZipEntryCount() = runBlocking {
        val extras = (1..260).associate { "custom/part-$it.bin" to "x" }
        val result = XlsxVaultFormatHandler().extract(source, workbook(extras).inputStream(), budget)
        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
    }

    @Test fun enforcesCallerSuppliedArchiveEntryCountBudget() = runBlocking {
        val result = XlsxVaultFormatHandler().extract(source, workbook().inputStream(),
            budget.copy(maxArchiveEntries = 2))
        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
    }

    @Test fun enforcesCallerSuppliedSelectedEntryByteBudget() = runBlocking {
        val result = XlsxVaultFormatHandler().extract(source, workbook().inputStream(),
            budget.copy(maxArchiveSelectedBytes = 64))
        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
    }

    @Test fun enforcesCallerSuppliedPerEntryByteBudgetForIgnoredEntries() = runBlocking {
        val large = workbook(mapOf("custom/media.bin" to "x".repeat(2048)))
        val result = XlsxVaultFormatHandler().extract(source, large.inputStream(),
            budget.copy(maxArchiveEntryBytes = 1024))
        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
    }

    @Test fun enforcesCallerSuppliedTotalExpandedByteBudget() = runBlocking {
        val result = XlsxVaultFormatHandler().extract(source, workbook().inputStream(),
            budget.copy(maxArchiveExpandedBytes = 128))
        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
    }

    @Test fun limitsExpandedSizeOfIgnoredPackageParts() = runBlocking {
        val large = workbook(mapOf("custom/media.bin" to "x".repeat(10_000)))
        val result = XlsxVaultFormatHandler().extract(source, large.inputStream(),
            budget.copy(maxInputBytes = 1024))
        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
    }
}
