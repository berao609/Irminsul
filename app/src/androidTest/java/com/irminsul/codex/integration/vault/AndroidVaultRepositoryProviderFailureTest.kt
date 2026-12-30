package com.irminsul.codex.integration.vault

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.os.Bundle
import android.os.CancellationSignal
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.test.mock.MockContentResolver
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CancellationException

@RunWith(AndroidJUnit4::class)
class AndroidVaultRepositoryProviderFailureTest {
    @Test
    fun nullDirectoryCursorIsAProviderFailureNotAnEmptyVault() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val resolver = MockContentResolver(context).apply {
            addProvider(AUTHORITY, NullCursorProvider().also { provider ->
                provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
            })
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

        assertThrows(VaultStorageException::class.java) {
            runBlocking { repository.listSnapshot() }
        }
        Unit
    }

    @Test
    fun cancellationDuringBestEffortVaultMetadataLookupIsPropagated() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val resolver = MockContentResolver(context).apply {
            addProvider(AUTHORITY, CancellationQueryProvider().also { provider ->
                provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
            })
        }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .putString("selected_vault_tree_uri", "content://$AUTHORITY/tree/root")
            .commit()
        val repository = AndroidVaultRepository(
            context = context,
            resolver = resolver,
            permissionChecker = { _, _ -> true }
        )

        assertThrows(CancellationException::class.java) {
            runBlocking { repository.currentVault() }
        }
        Unit
    }

    @Test
    fun cancellationFromSafCreateCallIsPropagated() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val resolver = MockContentResolver(context).apply {
            addProvider(AUTHORITY, CancellationCreateProvider().also { provider ->
                provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
            })
        }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .putString("selected_vault_tree_uri", "content://$AUTHORITY/tree/root")
            .commit()
        val repository = AndroidVaultRepository(
            context = context,
            resolver = resolver,
            permissionChecker = { _, _ -> true }
        )

        assertThrows(CancellationException::class.java) {
            runBlocking { repository.createMarkdown("cancelled.md", "content", "") }
        }
        Unit
    }

    @Test
    fun missingRequiredDirectoryColumnsAreRejected() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val resolver = MockContentResolver(context).apply {
            addProvider(AUTHORITY, MissingColumnsProvider().also { provider ->
                provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
            })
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

        assertThrows(VaultStorageException::class.java) {
            runBlocking { repository.listSnapshot() }
        }
        Unit
    }

    @Test
    fun providerSecurityFailureIsNotConvertedIntoAnEmptyVault() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val resolver = MockContentResolver(context).apply {
            addProvider(AUTHORITY, DeniedQueryProvider().also { provider ->
                provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
            })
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

        assertThrows(SecurityException::class.java) {
            runBlocking { repository.listSnapshot() }
        }
        Unit
    }

    private open class NullCursorProvider : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
            selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?,
            selectionArgs: Array<out String>?): Int = 0
    }

    private class MissingColumnsProvider : NullCursorProvider() {
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
            selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
            return android.database.MatrixCursor(arrayOf("unexpected_column"))
        }
    }

    private class CancellationCreateProvider : NullCursorProvider() {
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
            selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
            return android.database.MatrixCursor(arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            ))
        }

        override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
            if (method == DocumentsContract.METHOD_CREATE_DOCUMENT) {
                throw CancellationException("Provider create cancelled by test.")
            }
            return super.call(method, arg, extras)
        }
    }

    private class CancellationQueryProvider : NullCursorProvider() {
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
            selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
            throw CancellationException("Provider lookup cancelled by test.")
        }
    }

    private class DeniedQueryProvider : NullCursorProvider() {
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
            selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
            throw SecurityException("Test provider permission revoked.")
        }
    }

    private companion object {
        const val AUTHORITY = "com.irminsul.test.vault-provider"
    }
}
