package com.irminsul.codex.integration.vault

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.test.mock.MockContentResolver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.irminsul.codex.domain.vault.VaultConflictException
import com.irminsul.codex.domain.vault.VaultContentRevision
import com.irminsul.codex.domain.vault.VaultFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileNotFoundException
import java.nio.charset.StandardCharsets

@RunWith(AndroidJUnit4::class)
class AndroidVaultRepositoryConflictTest {
    @Test
    fun externalEditBetweenRevisionReadsBlocksOverwriteAndPreservesExternalBytes() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val original = "same-size-old".toByteArray(StandardCharsets.UTF_8)
        val external = "same-size-new".toByteArray(StandardCharsets.UTF_8)
        assertEquals(original.size, external.size)
        val backingFile = File.createTempFile("vault-conflict-", ".md", context.cacheDir).apply {
            writeBytes(original)
        }
        val provider = RevisionChangingProvider(backingFile, external)
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply {
            addProvider(AUTHORITY, provider)
        }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit()
            .putString("selected_vault_tree_uri", "content://$AUTHORITY/tree/root")
            .apply()
        val repository = AndroidVaultRepository(
            context = context,
            resolver = resolver,
            permissionChecker = { _, _ -> true }
        )
        val file = VaultFile(
            documentId = DOCUMENT_ID,
            displayName = "note.md",
            relativePath = "note.md",
            sizeBytes = original.size.toLong(),
            lastModifiedMillis = 1L,
            isWritable = true
        )

        assertThrows<VaultConflictException>(VaultConflictException::class.java) {
            runBlocking {
                repository.updateMarkdown(
                    file,
                    VaultContentRevision.from(original),
                    "Irminsul replacement"
                )
            }
        }
        assertArrayEquals(external, backingFile.readBytes())
        assertEquals(2, provider.readCount)
        backingFile.delete()
        Unit
    }

    @Test
    fun revokedWritePermissionAfterRevisionReadsBlocksDestructiveMutation() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val original = "stable-source".toByteArray(StandardCharsets.UTF_8)
        val backingFile = File.createTempFile("vault-permission-", ".md", context.cacheDir).apply {
            writeBytes(original)
        }
        var writePermission = true
        val provider = RevisionChangingProvider(
            backingFile,
            original,
            onSecondRead = { writePermission = false }
        )
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit().putString("selected_vault_tree_uri", "content://$AUTHORITY/tree/root").apply()
        val repository = AndroidVaultRepository(
            context = context,
            resolver = resolver,
            permissionChecker = { _, write -> !write || writePermission }
        )
        val file = VaultFile(
            DOCUMENT_ID, "note.md", "note.md", original.size.toLong(), 1L, true
        )

        assertThrows(VaultStorageException::class.java) {
            runBlocking {
                repository.updateMarkdown(file, VaultContentRevision.from(original), "replacement")
            }
        }
        assertArrayEquals(original, backingFile.readBytes())
        assertEquals(0, provider.writeOpenCount)
        backingFile.delete()
        Unit
    }

    @Test
    fun externalEditImmediatelyBeforeDeleteBlocksDeletionAndPreservesBytes() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val original = "same-size-old".toByteArray(StandardCharsets.UTF_8)
        val external = "same-size-new".toByteArray(StandardCharsets.UTF_8)
        assertEquals(original.size, external.size)
        val backingFile = File.createTempFile("vault-delete-conflict-", ".md", context.cacheDir).apply {
            writeBytes(original)
        }
        val provider = RevisionChangingProvider(backingFile, external)
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit().putString("selected_vault_tree_uri", "content://$AUTHORITY/tree/root").commit()
        val repository = AndroidVaultRepository(
            context = context,
            resolver = resolver,
            permissionChecker = { _, _ -> true }
        )
        val file = VaultFile(DOCUMENT_ID, "note.md", "note.md", original.size.toLong(), 1L, true)

        assertThrows(VaultConflictException::class.java) {
            runBlocking { repository.deleteMarkdown(file, VaultContentRevision.from(original)) }
        }
        assertArrayEquals(external, backingFile.readBytes())
        assertEquals(2, provider.readCount)
        assertEquals(0, provider.deleteCount)
        backingFile.delete()
        Unit
    }

    @Test
    fun revokedWritePermissionAtDeleteBoundaryPreventsProviderMutation() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val original = "stable-source".toByteArray(StandardCharsets.UTF_8)
        val backingFile = File.createTempFile("vault-delete-permission-", ".md", context.cacheDir).apply {
            writeBytes(original)
        }
        var writePermission = true
        val provider = RevisionChangingProvider(backingFile, original) {
            writePermission = false
        }
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit().putString("selected_vault_tree_uri", "content://$AUTHORITY/tree/root").commit()
        val repository = AndroidVaultRepository(
            context = context,
            resolver = resolver,
            permissionChecker = { _, write -> !write || writePermission }
        )
        val file = VaultFile(DOCUMENT_ID, "note.md", "note.md", original.size.toLong(), 1L, true)

        assertThrows(VaultStorageException::class.java) {
            runBlocking { repository.deleteMarkdown(file, VaultContentRevision.from(original)) }
        }
        assertArrayEquals(original, backingFile.readBytes())
        assertEquals(2, provider.readCount)
        assertEquals(0, provider.deleteCount)
        backingFile.delete()
        Unit
    }

    private class RevisionChangingProvider(
        private val file: File,
        private val externalBytes: ByteArray,
        private val onSecondRead: () -> Unit = {}
    ) : ContentProvider() {
        var readCount: Int = 0
            private set
        var writeOpenCount: Int = 0
            private set
        var deleteCount: Int = 0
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
            return MatrixCursor(columns).apply {
                addRow(arrayOf<Any?>(
                    DOCUMENT_ID,
                    "note.md",
                    "text/markdown",
                    file.length(),
                    file.lastModified(),
                    DocumentsContract.Document.FLAG_SUPPORTS_WRITE
                ))
            }
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            if (mode == "r") {
                readCount++
                if (readCount == 2) {
                    file.writeBytes(externalBytes)
                    onSecondRead()
                }
                return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            }
            if (mode == "wt" || mode == "w") {
                writeOpenCount++
                return ParcelFileDescriptor.open(
                    file,
                    ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_TRUNCATE
                )
            }
            throw FileNotFoundException("Unsupported test mode: $mode")
        }

        override fun getType(uri: Uri): String = "text/markdown"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
            deleteCount++
            return if (file.exists()) {
                file.delete()
                1
            } else 0
        }
        override fun update(uri: Uri, values: ContentValues?, selection: String?,
            selectionArgs: Array<out String>?): Int = 0
    }

    private companion object {
        const val AUTHORITY = "com.irminsul.test.vault-conflict"
        const val DOCUMENT_ID = "note-document"
    }
}
