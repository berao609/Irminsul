package com.irminsul.codex.domain.vault

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream

class BuiltinVaultFormatHandlersTest {
    private val source = VaultExtractionSource("doc-1", "notes.md", "text/markdown", "revision-1", 100)
    private val budget = VaultExtractionBudget(1024, 4096, 5_000)

    @Test fun registryResolvesOnlyRetainedTextAndArchiveHandlers() {
        val registry = BuiltinVaultFormatHandlers.registry()
        assertEquals("builtin.markdown", registry.resolve("notes.md", null)?.id)
        assertEquals("builtin.text", registry.resolve("readme.txt", "text/plain")?.id)
        assertEquals(VaultExtractionFormat.XML, registry.resolve("feed.xml", null)?.format)
        assertEquals(VaultExtractionFormat.DOCX, registry.resolve("report.docx", null)?.format)
        for (name in listOf("data.csv", "data.tsv", "budget.xlsx", "data.json", "events.jsonl", "page.html", "theme.css")) {
            assertNull("No document-analysis handler may remain for $name", registry.resolve(name, null))
        }
    }

    @Test fun markdownExtractionPreservesLinesAndLineProvenance() = runBlocking {
        val result = BuiltinVaultFormatHandlers.registry().resolve("notes.md", null)!!
            .extract(source, ByteArrayInputStream("# Heading\n\nA paragraph".toByteArray()), budget)
        assertEquals(VaultExtractionState.COMPLETE, result.state)
        assertEquals(listOf("# Heading", "A paragraph"), result.blocks.map { it.text })
        assertEquals(1L, result.blocks.first().location?.lineStart)
        assertEquals(3L, result.blocks.last().location?.lineStart)
    }


    @Test fun plainTextStripsUtf8BomWithoutLeakingItIntoTheFirstLine() = runBlocking {
        val bytes = byteArrayOf(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte()) +
            "alpha\nbeta".toByteArray(Charsets.UTF_8)
        val handler = BuiltinVaultFormatHandlers.registry().resolve("readme.txt", "text/plain")!!

        val result = handler.extract(source.copy(displayName = "readme.txt", mimeType = "text/plain"),
            ByteArrayInputStream(bytes), budget)

        assertEquals(VaultExtractionState.COMPLETE, result.state)
        assertEquals(listOf("alpha", "beta"), result.blocks.map { it.text })
        assertEquals(1L, result.blocks.first().location?.lineStart)
        assertEquals(2L, result.blocks.last().location?.lineStart)
        assertEquals("3", result.handlerVersion)
    }

    @Test fun plainTextDecodesBomMarkedUtf16LittleAndBigEndian() = runBlocking {
        val handler = BuiltinVaultFormatHandlers.registry().resolve("readme.txt", "text/plain")!!
        val littleEndian = byteArrayOf(0xff.toByte(), 0xfe.toByte()) +
            "equation = 1".toByteArray(Charsets.UTF_16LE)
        val bigEndian = byteArrayOf(0xfe.toByte(), 0xff.toByte()) +
            "equation = 2".toByteArray(Charsets.UTF_16BE)

        val little = handler.extract(source.copy(displayName = "readme.txt", mimeType = "text/plain"),
            ByteArrayInputStream(littleEndian), budget)
        val big = handler.extract(source.copy(displayName = "readme.txt", mimeType = "text/plain"),
            ByteArrayInputStream(bigEndian), budget)

        assertEquals(VaultExtractionState.COMPLETE, little.state)
        assertEquals(listOf("equation = 1"), little.blocks.map { it.text })
        assertEquals(VaultExtractionState.COMPLETE, big.state)
        assertEquals(listOf("equation = 2"), big.blocks.map { it.text })
    }

    @Test fun malformedUtf8FailsClosedWithoutReplacementCharacters() = runBlocking {
        val handler = BuiltinVaultFormatHandlers.registry().resolve("readme.txt", "text/plain")!!
        val result = handler.extract(
            source.copy(displayName = "readme.txt", mimeType = "text/plain"),
            ByteArrayInputStream(byteArrayOf(0xc3.toByte(), 0x28.toByte())),
            budget
        )

        assertEquals(VaultExtractionState.FAILED, result.state)
        assertTrue(result.blocks.isEmpty())
        assertTrue(result.warnings.any { it.contains("malformed UTF-8") })
    }

    @Test fun malformedUtf8AfterValidLinesReturnsExplicitPartialResult() = runBlocking {
        val handler = BuiltinVaultFormatHandlers.registry().resolve("readme.txt", "text/plain")!!
        val chunkedInput = java.io.SequenceInputStream(
            ByteArrayInputStream("valid line\n".toByteArray(Charsets.UTF_8)),
            ByteArrayInputStream(byteArrayOf(0xc3.toByte(), 0x28.toByte()))
        )
        val result = handler.extract(
            source.copy(displayName = "readme.txt", mimeType = "text/plain"),
            chunkedInput,
            budget
        )

        assertEquals(VaultExtractionState.PARTIAL, result.state)
        assertEquals(listOf("valid line"), result.blocks.map { it.text })
        assertTrue(result.warnings.any { it.contains("malformed UTF-8") })
    }

    @Test fun unsupportedUtf32BomIsNotMisreadAsUtf16OrUtf8() = runBlocking {
        val handler = BuiltinVaultFormatHandlers.registry().resolve("readme.txt", "text/plain")!!
        val bytes = byteArrayOf(0xff.toByte(), 0xfe.toByte(), 0x00, 0x00) + byteArrayOf(0x41, 0x00, 0x00, 0x00)

        val result = handler.extract(
            source.copy(displayName = "readme.txt", mimeType = "text/plain"),
            ByteArrayInputStream(bytes),
            budget
        )

        assertEquals(VaultExtractionState.FAILED, result.state)
        assertTrue(result.blocks.isEmpty())
        assertTrue(result.warnings.single().contains("UTF-32"))
    }

    @Test fun markdownStopsBeforeAllocatingAnOversizedLine() = runBlocking {
        val result = BuiltinVaultFormatHandlers.registry().resolve("notes.md", null)!!
            .extract(source, ByteArrayInputStream("x".repeat(128).toByteArray()), budget.copy(maxLineCharacters = 16))
        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertTrue(result.blocks.isEmpty())
    }

    @Test fun extractionStopsAtInputBudget() = runBlocking {
        val result = BuiltinVaultFormatHandlers.registry().resolve("notes.md", null)!!
            .extract(source, ByteArrayInputStream("0123456789abcdef".toByteArray()), budget.copy(maxInputBytes = 8))
        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertTrue(result.inputBytesRead <= 8)
    }
}
