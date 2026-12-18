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
        assertEquals("builtin.json", registry.resolve("data.json", "application/json")?.id)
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

    @Test fun csvExtractionPreservesMultilineQuotedFieldsAndPhysicalLineProvenance() = runBlocking {
        val csv = "name,description\nAda,\"line one\nline two\"\nGrace,Engineer"
        val result = BuiltinVaultFormatHandlers.registry().resolve("people.csv", "text/csv")!!
            .extract(source.copy(displayName = "people.csv"), ByteArrayInputStream(csv.toByteArray()), budget)

        assertEquals(VaultExtractionState.COMPLETE, result.state)
        assertEquals(3, result.blocks.size)
        assertTrue(result.blocks[1].text.contains("column_2: line one\nline two"))
        assertEquals(2L, result.blocks[1].location?.lineStart)
        assertEquals(3L, result.blocks[1].location?.lineEnd)
        assertEquals(3L, result.blocks[2].location?.row)
        assertEquals(4L, result.blocks[2].location?.lineStart)
    }

    @Test fun unterminatedQuotedCsvRecordIsPartialAndDoesNotInventFinalRow() = runBlocking {
        val csv = "name,description\nAda,\"line one\nline two"
        val result = BuiltinVaultFormatHandlers.registry().resolve("people.csv", "text/csv")!!
            .extract(source.copy(displayName = "people.csv"), ByteArrayInputStream(csv.toByteArray()), budget)

        assertEquals(VaultExtractionState.PARTIAL, result.state)
        assertEquals(1, result.blocks.size)
        assertTrue(result.warnings.single().contains("unterminated"))
    }

    @Test fun csvRecordSizeIsBoundedIndependentlyOfInputSize() = runBlocking {
        val csv = "name,description\nAda," + "x".repeat(200)
        val result = BuiltinVaultFormatHandlers.registry().resolve("people.csv", "text/csv")!!
            .extract(source.copy(displayName = "people.csv"), ByteArrayInputStream(csv.toByteArray()),
                budget.copy(maxOutputCharacters = 64))

        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertEquals(1, result.blocks.size) // Header remains valid; the oversized row is not emitted.
    }


    @Test fun jsonExtractionEmitsScalarValuesWithEscapedJsonPointerProvenance() = runBlocking {
        val json = """{"profile":{"display/name":"Ada","active":true},"scores":[7,9],"empty":null}"""
        val result = BuiltinVaultFormatHandlers.registry().resolve("profile.json", "application/json")!!
            .extract(source.copy(displayName = "profile.json", mimeType = "application/json"),
                ByteArrayInputStream(json.toByteArray()), budget)

        assertEquals(VaultExtractionState.COMPLETE, result.state)
        assertTrue(result.blocks.any { it.location?.selector == "/profile/display~1name" && it.text.contains("Ada") })
        assertTrue(result.blocks.any { it.location?.selector == "/scores/1" && it.text.contains("9") })
        assertTrue(result.blocks.any { it.location?.selector == "/empty" && it.type == "json-null" })
    }

    @Test fun malformedJsonIsReportedAsInvalid() = runBlocking {
        val result = BuiltinVaultFormatHandlers.registry().resolve("bad.json", null)!!
            .extract(source.copy(displayName = "bad.json"), ByteArrayInputStream("{\"x\":}".toByteArray()), budget)
        assertEquals(VaultExtractionState.INVALID, result.state)
        assertTrue(result.warnings.isNotEmpty())
    }

    @Test fun jsonNestingBudgetStopsDeepDocuments() = runBlocking {
        val shallow = budget.copy(maxNestingDepth = 2)
        val result = BuiltinVaultFormatHandlers.registry().resolve("deep.json", null)!!
            .extract(source.copy(displayName = "deep.json"), ByteArrayInputStream("""{"a":{"b":{"c":1}}}""".toByteArray()), shallow)
        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
    }

    @Test fun markdownStopsBeforeAllocatingAnOversizedLine() = runBlocking {
        val result = BuiltinVaultFormatHandlers.registry().resolve("notes.md", null)!!
            .extract(source, ByteArrayInputStream("x".repeat(128).toByteArray()), budget.copy(maxLineCharacters = 16))
        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertTrue(result.blocks.isEmpty())
    }

    @Test fun csvHonorsConfiguredRecordCharacterBudget() = runBlocking {
        val csv = "a,b\\n" + "x".repeat(40) + ",y"
        val result = BuiltinVaultFormatHandlers.registry().resolve("data.csv", "text/csv")!!
            .extract(source.copy(displayName = "data.csv"), ByteArrayInputStream(csv.toByteArray()), budget.copy(maxLineCharacters = 16))
        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertEquals(1, result.blocks.size)
    }

    @Test fun extractionStopsAtInputBudget() = runBlocking {
        val small = budget.copy(maxInputBytes = 8)
        val result = BuiltinVaultFormatHandlers.registry().resolve("notes.md", null)!!
            .extract(source, ByteArrayInputStream("0123456789abcdef".toByteArray()), small)

        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertTrue(result.inputBytesRead <= 8)
    }
}
