package com.irminsul.codex.integration.vault

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.test.mock.MockContentResolver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.irminsul.codex.domain.vault.VaultCreateResult
import com.irminsul.codex.domain.vault.VaultMutationReconciliation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AndroidVaultRepositoryDurableCreateTest {
    @Test
    fun duplicateDeliveryReturnsSameDocumentAndNeverCreatesASecondFile() = runBlocking {
        val fixture = Fixture()
        val key = UUID.randomUUID().toString()

        val first = fixture.repository.createMarkdownIdempotently("durable.md", "canonical body", "", key)
        val retry = fixture.repository.createMarkdownIdempotently("durable.md", "canonical body", "", key)

        assertTrue(first is VaultCreateResult.Created)
        assertTrue(retry is VaultCreateResult.AlreadyCreated)
        assertEquals((first as VaultCreateResult.Created).file.documentId,
            (retry as VaultCreateResult.AlreadyCreated).file.documentId)
        assertEquals(1, fixture.provider.createCalls)
        assertEquals(1, fixture.provider.children.size)
    }

    @Test
    fun sameKeyWithDifferentContentIsRejectedWithoutProviderMutation() = runBlocking {
        val fixture = Fixture()
        val key = UUID.randomUUID().toString()
        val first = fixture.repository.createMarkdownIdempotently("same-key.md", "first", "", key)
        val conflicting = fixture.repository.createMarkdownIdempotently("same-key.md", "different", "", key)

        assertTrue(first is VaultCreateResult.Created)
        assertEquals(VaultCreateResult.Conflict, conflicting)
        assertEquals(1, fixture.provider.createCalls)
        assertEquals("first", fixture.provider.contentFor("note-1"))
    }

    @Test
    fun lostCreateResponseIsOutcomeUnknownAndRetryDoesNotCreateAgain() = runBlocking {
        val fixture = Fixture()
        fixture.provider.failCreateResponseAfterCommit = true
        val key = UUID.randomUUID().toString()

        val first = fixture.repository.createMarkdownIdempotently("uncertain.md", "body", "", key)
        val retry = fixture.repository.createMarkdownIdempotently("uncertain.md", "body", "", key)

        assertEquals(VaultCreateResult.OutcomeUnknown, first)
        assertEquals(VaultCreateResult.OutcomeUnknown, retry)
        assertEquals(1, fixture.provider.createCalls)
        assertEquals(1, fixture.provider.children.size)
    }

    @Test
    fun interruptedContentWriteCanResumeOnlyAfterDocumentIdentityWasRecorded() = runBlocking {
        val fixture = Fixture()
        fixture.provider.failFirstWrite = true
        val key = UUID.randomUUID().toString()

        val first = fixture.repository.createMarkdownIdempotently("resume.md", "recover me", "", key)
        val retry = fixture.repository.createMarkdownIdempotently("resume.md", "recover me", "", key)

        assertEquals(VaultCreateResult.OutcomeUnknown, first)
        assertTrue(retry is VaultCreateResult.AlreadyCreated)
        assertEquals(1, fixture.provider.createCalls)
        assertEquals("recover me", fixture.provider.contentFor("note-1"))
    }

    @Test
    fun providerReturningAnExistingDocumentIdNeverOverwritesThatDocument() = runBlocking {
        val fixture = Fixture()
        fixture.provider.addExisting("existing.md", "owner data")
        fixture.provider.returnExistingIdOnCreate = true

        val key = UUID.randomUUID().toString()
        val result = fixture.repository.createMarkdownIdempotently(
            "new-name.md", "must not overwrite", "", key
        )
        val retry = fixture.repository.createMarkdownIdempotently(
            "new-name.md", "must not overwrite", "", key
        )

        assertEquals(VaultCreateResult.Conflict, result)
        assertEquals(VaultCreateResult.Conflict, retry)
        assertEquals("owner data", fixture.provider.contentFor("existing-1"))
        assertEquals(1, fixture.provider.createCalls)
    }

    @Test
    fun existingNameIsAConflictAndIsNeverOverwritten() = runBlocking {
        val fixture = Fixture()
        fixture.provider.addExisting("existing.md", "user content")
        val result = fixture.repository.createMarkdownIdempotently(
            "existing.md", "replacement attempt", "", UUID.randomUUID().toString()
        )

        assertEquals(VaultCreateResult.Conflict, result)
        assertEquals(0, fixture.provider.createCalls)
        assertEquals("user content", fixture.provider.contentFor("existing-1"))
    }


    @Test
    fun verifiedCreateReceiptCanBeReconciledWithoutProviderReplay() = runBlocking {
        val fixture = Fixture()
        val key = UUID.randomUUID().toString()
        val created = fixture.repository.createMarkdownIdempotently("reconcile.md", "verified body", "", key)
        assertTrue(created is VaultCreateResult.Created)

        val reconciliation = fixture.repository.reconcileMutation(key)
        assertTrue(reconciliation is VaultMutationReconciliation.ConfirmedSuccess)
        assertEquals(1, fixture.provider.createCalls)
        assertEquals("verified body", fixture.provider.contentFor("note-1"))
    }

    @Test
    fun lostCreateResponseRemainsUnknownAndReconciliationNeverCreatesAgain() = runBlocking {
        val fixture = Fixture()
        fixture.provider.failCreateResponseAfterCommit = true
        val key = UUID.randomUUID().toString()
        assertEquals(
            VaultCreateResult.OutcomeUnknown,
            fixture.repository.createMarkdownIdempotently("lost-response.md", "body", "", key)
        )

        val reconciliation = fixture.repository.reconcileMutation(key)
        assertTrue(reconciliation is VaultMutationReconciliation.StillUnknown)
        assertEquals(1, fixture.provider.createCalls)
        assertEquals(1, fixture.provider.children.size)
    }

    @Test
    fun partiallyCreatedDocumentIsNotMisreportedAsConfirmedSuccess() = runBlocking {
        val fixture = Fixture()
        fixture.provider.failFirstWrite = true
        val key = UUID.randomUUID().toString()
        assertEquals(
            VaultCreateResult.OutcomeUnknown,
            fixture.repository.createMarkdownIdempotently("partial.md", "body", "", key)
        )

        val reconciliation = fixture.repository.reconcileMutation(key)
        assertTrue(reconciliation is VaultMutationReconciliation.StillUnknown)
        assertEquals(1, fixture.provider.createCalls)
        assertEquals("", fixture.provider.contentFor("note-1"))
    }

    private class Fixture {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tree = Uri.parse("content://$AUTHORITY/tree/root")
        val provider = DurableCreateProvider(tree, context)
        private val resolver = MockContentResolver(context).apply {
            provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
            addProvider(AUTHORITY, provider)
        }
        val repository = run {
            context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
                .edit().putString("selected_vault_tree_uri", tree.toString()).commit()
            AndroidVaultRepository(context, resolver, permissionChecker = { _, _ -> true })
        }
    }

    private class DurableCreateProvider(
        private val treeUri: Uri,
        private val appContext: Context
    ) : ContentProvider() {
        val children = linkedMapOf<String, String>()
        private val files = linkedMapOf<String, File>()
        var createCalls = 0
        var failCreateResponseAfterCommit = false
        var returnExistingIdOnCreate = false
        var failFirstWrite = false
        private var writeAttempts = 0

        override fun onCreate() = true

        fun addExisting(name: String, content: String) {
            val id = "existing-1"
            children[id] = name
            val file = File(appContext.cacheDir, "durable-create-$id").apply { writeText(content) }
            files[id] = file
        }

        fun contentFor(id: String): String = files[id]?.readText().orEmpty()

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor {
            val cursor = MatrixCursor(DOCUMENT_COLUMNS)
            if (uri.pathSegments.lastOrNull() == "children") {
                children.forEach { (id, name) -> cursor.addRow(row(id, name)) }
                return cursor
            }
            val id = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
            if (id == "root") {
                cursor.addRow(row("root", "Vault", DocumentsContract.Document.MIME_TYPE_DIR,
                    DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE))
            } else if (id != null) {
                children[id]?.let { name -> cursor.addRow(row(id, name)) }
            }
            return cursor
        }

        override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
            if (method != METHOD_CREATE_DOCUMENT) return super.call(method, arg, extras)
            createCalls++
            val name = extras?.getString(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                ?: throw IllegalArgumentException("Missing requested display name.")
            if (returnExistingIdOnCreate) {
                return Bundle().apply {
                    putParcelable(EXTRA_URI, DocumentsContract.buildDocumentUriUsingTree(treeUri, "existing-1"))
                }
            }
            val id = "note-$createCalls"
            children[id] = name
            files[id] = File(appContext.cacheDir, "durable-create-$id").apply { writeBytes(byteArrayOf()) }
            if (failCreateResponseAfterCommit) {
                failCreateResponseAfterCommit = false
                throw IllegalStateException("Simulated lost provider response after commit.")
            }
            return Bundle().apply {
                putParcelable(EXTRA_URI, DocumentsContract.buildDocumentUriUsingTree(treeUri, id))
            }
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            val id = DocumentsContract.getDocumentId(uri)
            val file = files[id] ?: throw FileNotFoundException(id)
            if (mode.contains("w")) {
                writeAttempts++
                if (failFirstWrite && writeAttempts == 1) {
                    throw FileNotFoundException("Simulated interrupted first content write.")
                }
                return ParcelFileDescriptor.open(
                    file,
                    ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE or
                        ParcelFileDescriptor.MODE_WRITE_ONLY
                )
            }
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        private fun row(
            id: String,
            name: String,
            mimeType: String = "text/markdown",
            flags: Int = DocumentsContract.Document.FLAG_SUPPORTS_WRITE
        ) = arrayOf<Any?>(
            id, name, mimeType, files[id]?.length() ?: 0L, 1L, flags
        )

        override fun getType(uri: Uri) = "text/markdown"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(
            uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?
        ): Int = 0

        private companion object {
            const val METHOD_CREATE_DOCUMENT = "android:createDocument"
            const val EXTRA_URI = "uri"
            const val AUTHORITY = "com.irminsul.test.vault-durable-create"
            val DOCUMENT_COLUMNS = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                DocumentsContract.Document.COLUMN_FLAGS
            )
        }
    }

    private companion object {
        const val AUTHORITY = "com.irminsul.test.vault-durable-create"
    }
}
