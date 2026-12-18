package com.irminsul.codex.domain.vault

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream

class VaultMarkupFormatHandlersTest {
    private val source = VaultExtractionSource("doc-1", "sample.html", "text/html", "rev-1", null)
    private val budget = VaultExtractionBudget(
        maxInputBytes = 4096,
        maxOutputCharacters = 2048,
        maxElapsedMillis = 2_000
    )

    @Test fun htmlExtractsVisibleTextAndOmitsExecutableOrHiddenContent() = runBlocking {
        val html = """
            <html><body>
            <h1>Hello &amp; welcome</h1>
            <script>stealCredentials()</script>
            <style>.secret { display:none }</style>
            <!-- private comment -->
            <p>Useful &lt;safe&gt; text</p>
            </body></html>
        """.trimIndent()
        val result = HtmlVaultFormatHandler().extract(source, ByteArrayInputStream(html.toByteArray()), budget)
        val extracted = result.blocks.joinToString(" ") { it.text }
        assertEquals(VaultExtractionState.COMPLETE, result.state)
        assertTrue(extracted.contains("Hello & welcome"))
        assertTrue(extracted.contains("Useful <safe> text"))
        assertFalse(extracted.contains("stealCredentials"))
        assertFalse(extracted.contains("display:none"))
        assertFalse(extracted.contains("private comment"))
        assertTrue(result.blocks.all { !it.location?.selector.isNullOrBlank() })
    }

    @Test fun htmlExtractsTitleMetadataHeadingsLinksTablesAndImageAltWithoutFetchingResources() = runBlocking {
        val html = """
            <html>
              <head><title>Portfolio</title><meta name="description" content="Quarterly report"></head>
              <body>
                <h1>Revenue</h1>
                <a href="https://example.invalid/report">Open report</a>
                <table><tr><th>Quarter</th><td>Q1</td></tr></table>
                <img src="https://example.invalid/chart.png" alt="Revenue chart">
              </body>
            </html>
        """.trimIndent()
        val result = HtmlVaultFormatHandler().extract(source, ByteArrayInputStream(html.toByteArray()), budget)
        assertEquals(VaultExtractionState.COMPLETE, result.state)
        assertTrue(result.blocks.any { it.type == "html-title" && it.text == "Portfolio" })
        assertTrue(result.blocks.any { it.type == "html-meta" && it.text.contains("Quarterly report") })
        assertTrue(result.blocks.any { it.type == "html-heading" && it.text == "Revenue" })
        assertTrue(result.blocks.any { it.type == "html-link" && it.text.contains("https://example.invalid/report") })
        assertTrue(result.blocks.any { it.type == "html-table-row" && it.text == "Quarter | Q1" })
        assertTrue(result.blocks.any { it.type == "html-image-alt" && it.text == "Revenue chart" })
        assertFalse(result.blocks.any { it.text.contains("chart.png") })
    }

    @Test fun cssRemovesCommentsButPreservesRulesAsInertSource() = runBlocking {
        val css = """
            /* credentials: do-not-index */
            .card {
              color: red; /* hidden */
              background: url(https://example.invalid/image.png);
            }
        """.trimIndent()
        val result = CssVaultFormatHandler().extract(
            source.copy(displayName = "theme.css", mimeType = "text/css"),
            ByteArrayInputStream(css.toByteArray()),
            budget
        )
        val extracted = result.blocks.joinToString("\n") { it.text }
        assertEquals(VaultExtractionState.COMPLETE, result.state)
        assertTrue(extracted.contains(".card {"))
        assertTrue(extracted.contains("color: red;"))
        assertTrue(extracted.contains("background: url("))
        assertFalse(extracted.contains("credentials"))
        assertFalse(extracted.contains("hidden"))
    }

    @Test fun htmlStopsAtConfiguredInputBudget() = runBlocking {
        val result = HtmlVaultFormatHandler().extract(
            source,
            ByteArrayInputStream("<p>12345678901234567890</p>".toByteArray()),
            budget.copy(maxInputBytes = 8)
        )
        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertTrue(result.inputBytesRead <= 8)
    }

    @Test fun cssStopsBeforeAllocatingAnOversizedLine() = runBlocking {
        val css = ".card { " + "x".repeat(128) + " }"
        val result = CssVaultFormatHandler().extract(
            source.copy(displayName = "theme.css", mimeType = "text/css"),
            ByteArrayInputStream(css.toByteArray()),
            budget.copy(maxLineCharacters = 16)
        )
        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertTrue(result.blocks.isEmpty())
    }

    @Test fun builtInRegistryIncludesMarkupHandlers() {
        val registry = BuiltinVaultFormatHandlers.registry()
        assertEquals("builtin.html", registry.resolve("page.html", null)?.id)
        assertEquals("builtin.css", registry.resolve("theme.css", null)?.id)
    }

    @Test fun cssCommentMarkersInsideQuotedValuesRemainInertSourceText() = runBlocking {
        val css = """
            .card::after {
              content: "literal /* not a comment */ and \"quoted\"";
              background: url("https://example.invalid/a/*b*/c.png");
            }
        """.trimIndent()
        val result = CssVaultFormatHandler().extract(
            source.copy(displayName = "theme.css", mimeType = "text/css"),
            ByteArrayInputStream(css.toByteArray()),
            budget
        )
        val extracted = result.blocks.joinToString("\\n") { it.text }
        assertEquals(VaultExtractionState.COMPLETE, result.state)
        assertTrue(extracted.contains("/* not a comment */"))
        assertTrue(extracted.contains("https://example.invalid/a/*b*/c.png"))
    }

    @Test fun cssMultilineCommentsAreRemovedAcrossPhysicalLines() = runBlocking {
        val css = """
            .card {
              color: red;
              /* hidden
                 credentials and private values
              */
              border: 0;
            }
        """.trimIndent()
        val result = CssVaultFormatHandler().extract(
            source.copy(displayName = "theme.css", mimeType = "text/css"),
            ByteArrayInputStream(css.toByteArray()),
            budget
        )
        val extracted = result.blocks.joinToString("\\n") { it.text }
        assertEquals(VaultExtractionState.COMPLETE, result.state)
        assertTrue(extracted.contains("color: red;"))
        assertTrue(extracted.contains("border: 0;"))
        assertFalse(extracted.contains("credentials"))
        assertFalse(extracted.contains("private values"))
    }

    @Test fun cssUnterminatedCommentIsReportedAsPartialRatherThanComplete() = runBlocking {
        val css = ".card { color: red; /* unfinished"
        val result = CssVaultFormatHandler().extract(
            source.copy(displayName = "theme.css", mimeType = "text/css"),
            ByteArrayInputStream(css.toByteArray()),
            budget
        )
        assertEquals(VaultExtractionState.PARTIAL, result.state)
        assertTrue(result.blocks.any { it.text.contains("color: red;") })
    }

}
