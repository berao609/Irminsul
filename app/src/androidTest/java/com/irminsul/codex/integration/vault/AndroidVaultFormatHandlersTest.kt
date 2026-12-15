package com.irminsul.codex.integration.vault

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import com.irminsul.codex.domain.vault.VaultExtractionFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidVaultFormatHandlersTest {
    @Test fun platformRegistryAddsPdfAndImageOcrWithoutReplacingTextHandlers() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val registry = AndroidVaultFormatHandlers.registry(context)

        assertEquals(
            "android.mlkit.pdf-ocr",
            registry.resolve("scan.pdf", "application/pdf")?.id
        )
        assertEquals(
            "android.mlkit.image-ocr",
            registry.resolve("scan.png", "image/png")?.id
        )
        assertEquals(
            "builtin.json",
            registry.resolve("data.json", "application/json")?.id
        )
        assertEquals(
            "builtin.xlsx",
            registry.resolve("budget.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")?.id
        )
        assertEquals(
            VaultExtractionFormat.PDF,
            registry.resolve("scan.pdf", null)?.format
        )
        assertNotNull(registry.resolve("photo.bmp", "image/bmp"))
    }
}
