package com.irminsul.codex.domain.vault

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Deterministic evaluation of retained text, archive and Office extraction contracts. */
class VaultExtractionEvaluationSuiteTest {
    private val budget = VaultExtractionBudget(
        maxInputBytes = 1024 * 1024, maxOutputCharacters = 32 * 1024, maxElapsedMillis = 5_000,
        maxArchiveEntries = 64, maxArchiveEntryBytes = 128 * 1024,
        maxArchiveSelectedBytes = 512 * 1024, maxArchiveExpandedBytes = 768 * 1024
    )
    private fun source(name: String, mime: String? = null) =
        VaultExtractionSource("evaluation:$name", name, mime, "sha256:fixture-revision", null)

    @Test fun retiredDocumentFormatsHaveNoRegisteredExtractor() {
        val registry = BuiltinVaultFormatHandlers.registry()
        for (name in listOf("rows.csv", "rows.tsv", "book.xlsx", "data.json", "events.jsonl", "page.html", "theme.css")) {
            assertNull("Retired format must not resolve: $name", registry.resolve(name, null))
        }
    }

    @Test fun retainedTextFormatsPreserveSourceRevisionAndProvenance() = runBlocking {
        val cases = listOf(
            Triple("notes.md", "text/markdown", "# Evaluation\n\nKnown paragraph".toByteArray()),
            Triple("config.yaml", "application/yaml", "service:\n  enabled: true".toByteArray()),
            Triple("source.sql", "application/sql", "SELECT 1;".toByteArray())
        )
        for ((name, mime, bytes) in cases) {
            val original = source(name, mime)
            val handler = BuiltinVaultFormatHandlers.registry().resolve(name, mime)!!
            val result = handler.extract(original, ByteArrayInputStream(bytes), budget)
            assertEquals(original, result.source)
            assertEquals(handler.id, result.handlerId)
            assertEquals(handler.version, result.handlerVersion)
            assertEquals(VaultExtractionState.COMPLETE, result.state)
            assertTrue(result.blocks.isNotEmpty())
            assertTrue(result.blocks.all { it.location != null })
            assertTrue(result.inputBytesRead <= budget.maxInputBytes)
        }
    }

    @Test fun docxAndPptxFixturesPreserveDocumentAndSlideSelectors() = runBlocking {
        val docx = zip("word/document.xml" to """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>Document evidence</w:t></w:r></w:p></w:body></w:document>""")
        val pptx = zip(
            "ppt/slides/slide2.xml" to """<p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><a:p><a:r><a:t>Second slide</a:t></a:r></a:p></p:sld>""",
            "ppt/slides/slide1.xml" to """<p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><a:p><a:r><a:t>First slide</a:t></a:r></a:p></p:sld>"""
        )
        val registry = BuiltinVaultFormatHandlers.registry()
        val docResult = registry.resolve("report.docx", null)!!.extract(source("report.docx"), ByteArrayInputStream(docx), budget)
        val pptResult = registry.resolve("deck.pptx", null)!!.extract(source("deck.pptx"), ByteArrayInputStream(pptx), budget)
        assertEquals(VaultExtractionState.COMPLETE, docResult.state)
        assertEquals("Document evidence", docResult.blocks.single().text)
        assertTrue(docResult.blocks.single().location?.selector.orEmpty().startsWith("word/document.xml:p["))
        assertEquals(VaultExtractionState.COMPLETE, pptResult.state)
        assertEquals(listOf("First slide", "Second slide"), pptResult.blocks.map { it.text })
        assertTrue(pptResult.blocks.first().location?.selector.orEmpty().startsWith("ppt/slides/slide1.xml"))
    }

    @Test fun malformedOfficePackageFailsClosed() = runBlocking {
        val result = BuiltinVaultFormatHandlers.registry().resolve("bad.docx", null)!!
            .extract(source("bad.docx"), ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)), budget)
        assertEquals(VaultExtractionState.INVALID, result.state)
    }

    @Test fun resourceLimitsAreReportedAndNeverExceedInputBudget() = runBlocking {
        val handler = BuiltinVaultFormatHandlers.registry().resolve("notes.md", null)!!
        val limited = budget.copy(maxInputBytes = 12, maxOutputCharacters = 8)
        val result = handler.extract(source("notes.md", "text/markdown"),
            ByteArrayInputStream("# Heading\nA long paragraph".toByteArray()), limited)
        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertTrue(result.inputBytesRead <= limited.maxInputBytes)
        assertTrue(result.warnings.isNotEmpty())
        assertEquals("sha256:fixture-revision", result.source.revision)
    }

    private fun zip(vararg entries: Pair<String, String>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { archive ->
            entries.forEach { (name, text) ->
                archive.putNextEntry(ZipEntry(name)); archive.write(text.toByteArray()); archive.closeEntry()
            }
        }
        return output.toByteArray()
    }
}
