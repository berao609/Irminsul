package com.irminsul.codex.integration.vault

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import com.irminsul.codex.domain.vault.VaultExtractionFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidVaultFormatHandlersTest {
    @Test fun platformRegistryAddsPdfAndImageOcrAndRejectsRetiredFormats() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val registry = AndroidVaultFormatHandlers.registry(context)
        assertEquals("android.mlkit.pdf-ocr", registry.resolve("scan.pdf", "application/pdf")?.id)
        assertEquals("android.mlkit.image-ocr", registry.resolve("scan.png", "image/png")?.id)
        assertEquals(VaultExtractionFormat.PDF, registry.resolve("scan.pdf", null)?.format)
        assertNotNull(registry.resolve("photo.bmp", "image/bmp"))
        for (name in listOf("rows.csv", "rows.tsv", "book.xlsx", "data.json", "events.jsonl", "page.html", "theme.css")) {
            assertNull("Retired extractor must not be registered for $name", registry.resolve(name, null))
        }
    }
}
