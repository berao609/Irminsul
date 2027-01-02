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
import com.irminsul.codex.domain.vault.VaultContentRevision
import com.irminsul.codex.domain.vault.VaultFile
import com.irminsul.codex.domain.vault.VaultMutationReconciliation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FileNotFoundException

@RunWith(AndroidJUnit4::class)
class AndroidVaultRepositoryWriteFailureTest {
    @Test fun partialProviderWriteIsPreservedAndJournalBlocksFurtherReads() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val original = "Original vault note. Keep every byte.\n".toByteArray()
        // Exceed the pipe buffer so the provider closes the read end while the caller is still writing.
        val replacement = "Replacement text which is longer than the original.".repeat(8_192).toByteArray()
        val file = File.createTempFile("vault-partial-write-", ".md", context.cacheDir).apply { writeBytes(original) }
        val tree = "content://$AUTHORITY/tree/root"
        AndroidVaultWriteRecoveryJournal(context).clear(tree, DOCUMENT_ID)
        val provider = PartialWriteProvider(file, failAttempts = setOf(1))
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE).edit()
            .putString("selected_vault_tree_uri", tree).commit()
        val repository = AndroidVaultRepository(context, resolver, permissionChecker = { _, _ -> true })
        val note = vaultFile(original.size)

        val error = assertThrows(VaultStorageException::class.java) {
            runBlocking { repository.updateMarkdown(note, VaultContentRevision.from(original), String(replacement)) }
        }
        val partialBytes = file.readBytes()
        assertTrue(!partialBytes.contentEquals(original))
        assertTrue(AndroidVaultWriteRecoveryJournal(context).read(tree, DOCUMENT_ID) != null)
        assertThrows(VaultStorageException::class.java) {
            runBlocking { repository.readMarkdown(note) }
        }
        assertArrayEquals(partialBytes, file.readBytes())
        file.delete()
        Unit
    }

    @Test fun failedRestorationKeepsJournalAndBlocksSubsequentMutation() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val original = "Original source content must remain recoverable.".toByteArray()
        val replacement = "Replacement content is intentionally different.".toByteArray()
        val file = File.createTempFile("vault-failed-restore-", ".md", context.cacheDir).apply { writeBytes(original) }
        val tree = "content://$AUTHORITY/tree/root"
        AndroidVaultWriteRecoveryJournal(context).clear(tree, DOCUMENT_ID)
        val provider = PartialWriteProvider(file, failAttempts = setOf(1, 2))
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE).edit()
            .putString("selected_vault_tree_uri", tree).commit()
        val repository = AndroidVaultRepository(context, resolver, permissionChecker = { _, _ -> true })
        val note = vaultFile(original.size)

        assertThrows(VaultStorageException::class.java) {
            runBlocking { repository.updateMarkdown(note, VaultContentRevision.from(original), String(replacement)) }
        }
        val journal = AndroidVaultWriteRecoveryJournal(context).read(tree, DOCUMENT_ID)
        assertTrue(journal != null)
        assertThrows(VaultStorageException::class.java) {
            runBlocking { repository.readMarkdown(note) }
        }
        // The ambiguous replacement prefix is never overwritten with the before-image.
        val bytesAfterRecoveryAttempt = file.readBytes()
        assertArrayEquals(replacement.copyOfRange(0, 4), bytesAfterRecoveryAttempt)
        assertTrue(AndroidVaultWriteRecoveryJournal(context).read(tree, DOCUMENT_ID) != null)
        assertThrows(VaultStorageException::class.java) {
            runBlocking { repository.readMarkdown(note) }
        }
        assertArrayEquals(bytesAfterRecoveryAttempt, file.readBytes())
        file.delete()
        Unit
    }

    @Test fun repositoryRecreationPreservesAnAmbiguousInterruptedPartialReplacement() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val original = "Canonical note before interrupted save.\n".toByteArray()
        val replacement = "A replacement that was interrupted after a partial write.".toByteArray()
        val file = File.createTempFile("vault-process-recovery-", ".md", context.cacheDir)
        file.writeBytes(replacement.copyOfRange(0, 5))
        val tree = "content://$AUTHORITY/tree/root"
        val journal = AndroidVaultWriteRecoveryJournal(context)
        journal.clear(tree, DOCUMENT_ID)
        journal.write(
            tree,
            DOCUMENT_ID,
            VaultWriteRecoveryRecord(
                expectedRevision = VaultContentRevision.from(original),
                replacementRevision = VaultContentRevision.from(replacement),
                originalBytes = original,
                replacementBytes = replacement
            )
        )
        val provider = PartialWriteProvider(file, failAttempts = emptySet())
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE).edit()
            .putString("selected_vault_tree_uri", tree).commit()
        val repository = AndroidVaultRepository(context, resolver, permissionChecker = { _, _ -> true })

        assertThrows(VaultStorageException::class.java) {
            runBlocking { repository.readMarkdown(vaultFile(original.size)) }
        }
        assertArrayEquals(replacement.copyOfRange(0, 5), file.readBytes())
        assertTrue(journal.read(tree, DOCUMENT_ID) != null)
        file.delete()
        Unit
    }


    @Test fun moveCannotBypassAnAmbiguousInterruptedWriteJournal() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val original = "The exact original bytes.".toByteArray()
        val replacement = "The intended replacement bytes.".toByteArray()
        val ambiguous = "An external partial edit.".toByteArray()
        val file = File.createTempFile("vault-move-recovery-", ".md", context.cacheDir).apply {
            writeBytes(ambiguous)
        }
        val tree = Uri.parse("content://$AUTHORITY/tree/root")
        val moveDocumentId = "move-recovery-document"
        val journal = AndroidVaultWriteRecoveryJournal(context)
        journal.clear(tree.toString(), moveDocumentId)
        journal.write(
            tree.toString(),
            moveDocumentId,
            VaultWriteRecoveryRecord(
                expectedRevision = VaultContentRevision.from(original),
                replacementRevision = VaultContentRevision.from(replacement),
                originalBytes = original,
                replacementBytes = replacement
            )
        )
        val provider = MoveRecoveryGuardProvider(file, moveDocumentId)
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE).edit()
            .putString("selected_vault_tree_uri", tree.toString()).commit()
        val repository = AndroidVaultRepository(context, resolver, permissionChecker = { _, _ -> true })
        val note = vaultFile(ambiguous.size).copy(documentId = moveDocumentId)

        try {
            assertThrows(VaultStorageException::class.java) {
                runBlocking {
                    repository.moveMarkdown(note, VaultContentRevision.from(ambiguous), "target")
                }
            }

            assertEquals("The provider move must not run while the write journal is unresolved.", 0, provider.moveCount)
            assertArrayEquals(ambiguous, file.readBytes())
            assertTrue(journal.read(tree.toString(), moveDocumentId) != null)
        } finally {
            journal.clear(tree.toString(), moveDocumentId)
            file.delete()
        }
        Unit
    }

    @Test fun verifiedUpdateReceiptCanBeReconciledWithoutRepeatingTheWrite() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val original = "Original provider content.".toByteArray()
        val replacement = "Updated provider content.".toByteArray()
        val file = File.createTempFile("vault-reconcile-update-", ".md", context.cacheDir).apply { writeBytes(original) }
        val tree = "content://$AUTHORITY/tree/root"
        val provider = PartialWriteProvider(file, failAttempts = emptySet())
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE).edit()
            .putString("selected_vault_tree_uri", tree).commit()
        val repository = AndroidVaultRepository(context, resolver, permissionChecker = { _, _ -> true })
        val key = "reconcile-update-${System.currentTimeMillis()}"
        val note = vaultFile(original.size)

        val updated = repository.updateMarkdownIdempotently(
            note, VaultContentRevision.from(original), String(replacement), key
        )
        assertEquals(String(replacement), updated.content)
        val reconciliation = repository.reconcileMutation(key)
        assertTrue(reconciliation is VaultMutationReconciliation.ConfirmedSuccess)
        assertArrayEquals(replacement, file.readBytes())
        file.delete()
        Unit
    }

    private class MoveRecoveryGuardProvider(
        private val file: File,
        private val documentId: String
    ) : ContentProvider() {
        var moveCount = 0
            private set

        override fun onCreate() = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor {
            val columns = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                DocumentsContract.Document.COLUMN_FLAGS
            )
            if (uri.lastPathSegment == "children") {
                val parentId = uri.pathSegments.getOrNull(uri.pathSegments.lastIndex - 1)
                return MatrixCursor(columns).apply {
                    if (parentId == "root") {
                        addRow(row(documentId, "note.md", "text/markdown",
                            DocumentsContract.Document.FLAG_SUPPORTS_WRITE or
                                DocumentsContract.Document.FLAG_SUPPORTS_MOVE))
                        addRow(row("target", "target", DocumentsContract.Document.MIME_TYPE_DIR,
                            DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE))
                    }
                }
            }
            val id = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
            return MatrixCursor(columns).apply {
                when (id) {
                    "root" -> addRow(row("root", "Vault", DocumentsContract.Document.MIME_TYPE_DIR,
                        DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE))
                    "target" -> addRow(row("target", "target", DocumentsContract.Document.MIME_TYPE_DIR,
                        DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE))
                    documentId -> addRow(row(documentId, "note.md", "text/markdown",
                        DocumentsContract.Document.FLAG_SUPPORTS_WRITE or
                            DocumentsContract.Document.FLAG_SUPPORTS_MOVE))
                }
            }
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            if (mode != "r") throw FileNotFoundException("The move recovery fixture is read-only.")
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
            if (method == "android:moveDocument") moveCount++
            return null
        }

        private fun row(id: String, name: String, mime: String, flags: Int) = arrayOf<Any?>(
            id, name, mime, file.length(), file.lastModified(), flags
        )

        override fun getType(uri: Uri) = "text/markdown"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    }

    private class PartialWriteProvider(
        private val file: File,
        private val failAttempts: Set<Int>
    ) : ContentProvider() {
        private var writeAttempts = 0
        private var writer: Thread? = null

        override fun onCreate() = true

        override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
            selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
            writer?.join(5_000)
            val columns = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                DocumentsContract.Document.COLUMN_FLAGS
            )
            return MatrixCursor(columns).apply {
                addRow(arrayOf<Any?>(
                    DOCUMENT_ID, "note.md", "text/markdown", file.length(),
                    file.lastModified(), DocumentsContract.Document.FLAG_SUPPORTS_WRITE
                ))
            }
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            if (mode == "r") {
                writer?.join(5_000)
                return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            }
            if (mode == "wt" || mode == "w") {
                writer?.join(5_000)
                writeAttempts++
                val pipe = ParcelFileDescriptor.createReliablePipe()
                val readEnd = pipe[0]
                val writeEnd = pipe[1]
                val shouldFail = writeAttempts in failAttempts
                writer = Thread {
                    try {
                        FileInputStream(readEnd.fileDescriptor).use { input ->
                            if (shouldFail) {
                                val prefix = ByteArray(4)
                                val count = input.read(prefix)
                                if (count > 0) file.writeBytes(prefix.copyOf(count))
                                readEnd.closeWithError("Injected provider partial-write failure.")
                            } else {
                                val output = ByteArrayOutputStream()
                                input.copyTo(output)
                                file.writeBytes(output.toByteArray())
                                readEnd.close()
                            }
                        }
                    } catch (_: Exception) {
                        runCatching { readEnd.close() }
                    }
                }.apply { start() }
                return writeEnd
            }
            throw FileNotFoundException("Unsupported provider mode.")
        }

        override fun getType(uri: Uri) = "text/markdown"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    }

    private fun vaultFile(size: Int) = VaultFile(DOCUMENT_ID, "note.md", "note.md", size.toLong(), 1L, true)

    private companion object {
        const val AUTHORITY = "com.irminsul.test.vault-write-failure"
        const val DOCUMENT_ID = "note-document"
    }
}
