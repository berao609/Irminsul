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
