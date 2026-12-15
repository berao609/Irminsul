package com.irminsul.codex.domain.vault

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream

class VaultExtractionContractTest {
    private class Handler(
        override val id: String,
        private val extension: String
    ) : VaultFormatHandler {
        override val version = "1"
        override val format = VaultExtractionFormat.OTHER
        override fun supports(displayName: String, mimeType: String?) =
            displayName.endsWith(extension, ignoreCase = true)
        override suspend fun extract(
            source: VaultExtractionSource,
            input: java.io.InputStream,
            budget: VaultExtractionBudget
        ) = VaultExtractionResult(source, format, id, version, VaultExtractionState.COMPLETE,
            listOf(VaultExtractedBlock("text", input.readBytes().decodeToString())), 0)
    }

    @Test fun registryResolvesByRegisteredHandlerWithoutExecutingContent() {
        val registry = VaultFormatHandlerRegistry(listOf(Handler("json", ".json"), Handler("html", ".html")))
        assertEquals("json", registry.resolve("DATA.JSON", "application/octet-stream")?.id)
        assertEquals("html", registry.resolve("page.html", null)?.id)
        assertNull(registry.resolve("archive.bin", null))
    }

    @Test fun registryRejectsDuplicateIds() {
        try {
            VaultFormatHandlerRegistry(listOf(Handler("same", ".json"), Handler("same", ".csv")))
            fail("duplicate IDs must be rejected")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun extractionBudgetRejectsUnboundedOrInvalidValues() {
        try {
            VaultExtractionBudget(maxInputBytes = 0, maxOutputCharacters = 10, maxElapsedMillis = 10)
            fail("zero input budget must be rejected")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun provenanceSupportsStructuredAndVisualLocations() {
        val location = VaultSourceLocation(page = 3, sheet = "Summary", cell = "B4", row = 4,
            lineStart = 10, lineEnd = 12, selector = "main h1",
            regionLeft = 1, regionTop = 2, regionRight = 30, regionBottom = 40)
        assertEquals(3, location.page)
        assertEquals("B4", location.cell)
        assertEquals("main h1", location.selector)
        assertEquals(0.75, VaultExtractedBlock("ocr", "sample", confidence = 0.75).confidence!!, 0.0)
    }
}
