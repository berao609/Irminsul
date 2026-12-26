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
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.FileNotFoundException

@RunWith(AndroidJUnit4::class)
class AndroidVaultRepositoryNameRaceTest {
    @Test
    fun createRechecksProviderChildrenAndDeletesOnlyTheNewFileAfterConcurrentDuplicateAppears() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tree = Uri.parse("content://$AUTHORITY/tree/root")
        val provider = DuplicateAppearingProvider(tree)
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit().putString("selected_vault_tree_uri", tree.toString()).commit()
        val repository = AndroidVaultRepository(
            context = context,
            resolver = resolver,
            permissionChecker = { _, _ -> true }
        )

        val error = assertThrows(VaultStorageException::class.java) {
            runBlocking { repository.createMarkdown("note.md", "must not be written") }
        }

        assertTrue(error.message.orEmpty().contains("appeared during creation"))
        assertEquals("race-existing", provider.remainingChildren.single().first)
        assertEquals("NOTE.MD", provider.remainingChildren.single().second)
        assertEquals(0, provider.outputOpenCount)
        assertEquals(1, provider.deleteCount)
    }

    private class DuplicateAppearingProvider(
        private val treeUri: Uri
    ) : ContentProvider() {
        private val children = linkedMapOf<String, String>()
        var outputOpenCount = 0
            private set
        var deleteCount = 0
            private set
        private var childQueries = 0
        val remainingChildren: List<Pair<String, String>>
            get() = children.map { it.key to it.value }

        override fun onCreate() = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor {
            val columns = DOCUMENT_COLUMNS
            val cursor = MatrixCursor(columns)
            if (uri.pathSegments.lastOrNull() == "children") {
                childQueries++
                children.forEach { (id, name) ->
                    cursor.addRow(row(id, name))
                }
                return cursor
            }
            val id = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
            val name = id?.let(children::get)
            if (id != null && name != null) cursor.addRow(row(id, name))
            else if (id == "root") cursor.addRow(row("root", "Vault", DocumentsContract.Document.MIME_TYPE_DIR, DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE))
            return cursor
        }

        override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
            return when (method) {
                METHOD_CREATE_DOCUMENT -> {
                    val requestedName = extras?.getString(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                        ?: throw IllegalArgumentException("Missing display name.")
                    val newId = "new-note"
                    children[newId] = requestedName
                    // Simulate another provider client creating a case-insensitive duplicate
                    // after our preflight query but before our post-create verification.
                    children["race-existing"] = requestedName.uppercase()
                    Bundle().apply {
                        putParcelable(
                            EXTRA_URI,
                            DocumentsContract.buildDocumentUriUsingTree(treeUri, newId)
                        )
                    }
                }
                METHOD_DELETE_DOCUMENT -> {
                    val documentUri = extras?.getParcelable<Uri>(EXTRA_URI)
                    val id = documentUri?.let { runCatching { DocumentsContract.getDocumentId(it) }.getOrNull() }
                        ?: "new-note"
                    deleteCount++
                    val removed = children.remove(id) != null
                    Bundle().apply { putBoolean(EXTRA_RESULT, removed) }
                }
                else -> super.call(method, arg, extras)
            }
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            outputOpenCount++
            throw FileNotFoundException("The race test must never open a file for writing.")
        }

        private fun row(
            id: String,
            name: String,
            mimeType: String = "text/markdown",
            flags: Int = DocumentsContract.Document.FLAG_SUPPORTS_WRITE
        ) = arrayOf<Any?>(
            id,
            name,
            mimeType,
            0L,
            1L,
            flags
        )

        override fun getType(uri: Uri): String = "text/markdown"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?,
            selectionArgs: Array<out String>?): Int = 0
    }

    private companion object {
        const val METHOD_CREATE_DOCUMENT = "android:createDocument"
        const val METHOD_DELETE_DOCUMENT = "android:deleteDocument"
        const val EXTRA_URI = "uri"
        const val EXTRA_RESULT = "result"
        const val AUTHORITY = "com.irminsul.test.vault-name-race"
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
