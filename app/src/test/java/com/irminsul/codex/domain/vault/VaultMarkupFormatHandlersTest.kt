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
        assertTrue(result.blocks.all { it.location?.lineStart != null })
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

    @Test fun builtInRegistryIncludesMarkupHandlers() {
        val registry = BuiltinVaultFormatHandlers.registry()
        assertEquals("builtin.html", registry.resolve("page.html", null)?.id)
        assertEquals("builtin.css", registry.resolve("theme.css", null)?.id)
    }
}
