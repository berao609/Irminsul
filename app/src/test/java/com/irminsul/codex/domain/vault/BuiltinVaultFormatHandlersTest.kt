package com.irminsul.codex.domain.vault

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream

class BuiltinVaultFormatHandlersTest {
    private val source = VaultExtractionSource(
        documentId = "doc-1",
        displayName = "notes.md",
        mimeType = "text/markdown",
        revision = "revision-1",
        sizeBytes = 100
    )
    private val budget = VaultExtractionBudget(
        maxInputBytes = 1024,
        maxOutputCharacters = 4096,
        maxElapsedMillis = 5_000
    )

    @Test fun registryResolvesMarkdownTextCsvAndTsv() {
        val registry = BuiltinVaultFormatHandlers.registry()
        assertEquals("builtin.markdown", registry.resolve("notes.md", null)?.id)
        assertEquals("builtin.text", registry.resolve("readme.txt", "text/plain")?.id)
        assertEquals("builtin.csv", registry.resolve("data.csv", "text/csv")?.id)
        assertEquals("builtin.tsv", registry.resolve("data.tsv", null)?.id)
        assertNull(registry.resolve("data.json", "application/json"))
    }

    @Test fun markdownExtractionPreservesLinesAndLineProvenance() = runBlocking {
        val result = BuiltinVaultFormatHandlers.registry().resolve("notes.md", null)!!
            .extract(source, ByteArrayInputStream("# Heading\n\nA paragraph".toByteArray()), budget)

        assertEquals(VaultExtractionState.COMPLETE, result.state)
        assertEquals(listOf("# Heading", "A paragraph"), result.blocks.map { it.text })
        assertEquals(1L, result.blocks.first().location?.lineStart)
        assertEquals(3L, result.blocks.last().location?.lineStart)
        assertEquals(22L, result.inputBytesRead)
    }

    @Test fun csvExtractionHandlesQuotedDelimitersAndEscapedQuotes() = runBlocking {
        val csv = "name,description\nAda,\"Analytical, engine\"\nGrace,\"She said \"\"hello\"\"\""
        val result = BuiltinVaultFormatHandlers.registry().resolve("people.csv", "text/csv")!!
            .extract(source.copy(displayName = "people.csv"), ByteArrayInputStream(csv.toByteArray()), budget)

        assertEquals(VaultExtractionState.COMPLETE, result.state)
        assertEquals(3, result.blocks.size)
        assertTrue(result.blocks[1].text.contains("column_2: Analytical, engine"))
        assertTrue(result.blocks[2].text.contains("She said \"hello\""))
        assertEquals(2L, result.blocks[1].location?.row)
    }

    @Test fun malformedMultilineQuotedCsvStopsAsPartialRatherThanInventingRows() = runBlocking {
        val csv = "name,description\nAda,\"line one\nline two\""
        val result = BuiltinVaultFormatHandlers.registry().resolve("people.csv", "text/csv")!!
            .extract(source.copy(displayName = "people.csv"), ByteArrayInputStream(csv.toByteArray()), budget)

        assertEquals(VaultExtractionState.PARTIAL, result.state)
        assertEquals(1, result.blocks.size)
        assertTrue(result.warnings.single().contains("multiline"))
    }

    @Test fun extractionStopsAtInputBudget() = runBlocking {
        val small = budget.copy(maxInputBytes = 8)
        val result = BuiltinVaultFormatHandlers.registry().resolve("notes.md", null)!!
            .extract(source, ByteArrayInputStream("0123456789abcdef".toByteArray()), small)

        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertTrue(result.inputBytesRead <= 8)
    }
}
