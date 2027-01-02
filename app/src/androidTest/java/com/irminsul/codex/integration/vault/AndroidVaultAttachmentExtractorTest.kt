package com.irminsul.codex.integration.vault

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.test.mock.MockContentResolver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.irminsul.codex.domain.vault.VaultAttachment
import com.irminsul.codex.domain.vault.VaultExtractionBudget
import com.irminsul.codex.domain.vault.VaultExtractionFormat
import com.irminsul.codex.domain.vault.VaultExtractionResult
import com.irminsul.codex.domain.vault.VaultExtractionSource
import com.irminsul.codex.domain.vault.VaultExtractionState
import com.irminsul.codex.domain.vault.VaultFormatHandler
import com.irminsul.codex.domain.vault.VaultFormatHandlerRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import java.io.InputStream
import java.util.concurrent.CancellationException

@RunWith(AndroidJUnit4::class)
class AndroidVaultAttachmentExtractorTest {
    @Test
    fun cancellationWhileOpeningProviderAttachmentPropagatesInsteadOfReturningFailure() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val provider = CancellingOpenProvider()
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        var handlerInvoked = false
        val handler = object : VaultFormatHandler {
            override val id = "test.pdf"
            override val version = "1"
            override val format = VaultExtractionFormat.PDF
            override fun supports(displayName: String, mimeType: String?) = displayName.endsWith(".pdf")
            override suspend fun extract(
                source: VaultExtractionSource,
                input: InputStream,
                budget: VaultExtractionBudget
            ): VaultExtractionResult {
                handlerInvoked = true
                error("The handler must not run when provider opening is cancelled.")
            }
        }
        val extractor = AndroidVaultAttachmentExtractor(
            context = context,
            registry = VaultFormatHandlerRegistry(listOf(handler)),
            resolver = resolver
        )
        val attachment = VaultAttachment(
            documentId = "cancelled-document",
            displayName = "lecture.pdf",
            relativePath = "lecture.pdf",
            sizeBytes = 128,
            mimeType = "application/pdf",
            contentUri = "content://$AUTHORITY/document/cancelled-document"
        )

        assertThrows(CancellationException::class.java) {
            runBlocking {
                extractor.extract(attachment, VaultExtractionBudget(1024, 1024, 10_000))
            }
        }
        assertEquals(1, provider.openCount)
        assertEquals(false, handlerInvoked)
    }

    private class CancellingOpenProvider : ContentProvider() {
        var openCount = 0
            private set

        override fun onCreate() = true

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            openCount++
            throw CancellationException("Provider attachment open cancelled by test.")
        }

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor? = null

        override fun getType(uri: Uri): String? = "application/pdf"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?
        ): Int = 0
    }

    private companion object {
        const val AUTHORITY = "com.irminsul.test.vault-attachment-cancellation"
    }
}
