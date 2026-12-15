package com.irminsul.codex.integration.vault

import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.irminsul.codex.domain.vault.VaultExtractionBudget
import com.irminsul.codex.domain.vault.VaultExtractionSource
import com.irminsul.codex.domain.vault.VaultExtractionState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream

class AndroidOcrExtractionAdapterTest {
    private val source = VaultExtractionSource(
        documentId = "image-1",
        displayName = "scan.png",
        mimeType = "image/png",
        revision = "provider-revision",
        sizeBytes = null
    )

    @Test fun rejectsSourceBeforeDecodingWhenInputBudgetIsExceeded() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val adapter = AndroidOcrExtractionAdapter(context)
        val budget = VaultExtractionBudget(
            maxInputBytes = 16,
            maxOutputCharacters = 1024,
            maxElapsedMillis = 10_000
        )

        val result = adapter.extract(source, ByteArrayInputStream(ByteArray(128)), budget)

        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertEquals(16L, result.inputBytesRead)
        assertEquals(0, result.blocks.size)
    }

    @Test fun invalidImageReturnsTypedFailureInsteadOfCrashing() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val adapter = AndroidOcrExtractionAdapter(context)
        val budget = VaultExtractionBudget(
            maxInputBytes = 1024,
            maxOutputCharacters = 1024,
            maxElapsedMillis = 10_000
        )

        val result = adapter.extract(source, ByteArrayInputStream("not an image".toByteArray()), budget)

        assertEquals(VaultExtractionState.INVALID, result.state)
        assertEquals(0, result.blocks.size)
    }
}
