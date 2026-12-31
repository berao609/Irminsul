package com.irminsul.codex.integration.vault

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.irminsul.codex.domain.vault.VaultContentRevision
import com.irminsul.codex.domain.vault.VaultFile
import com.irminsul.codex.domain.vault.VaultNote
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidVaultRepositoryDisconnectFailureTest {
    @Test
    fun failedVaultSelectionCommitDoesNotReportDisconnectOrClearCanonicalSelection() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val backing = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val previousTree = backing.getString(SELECTED_TREE, null)
        val selectedTree = "content://com.irminsul.test.disconnect/tree/root"
        backing.edit().putString(SELECTED_TREE, selectedTree).commit()
        val repository = AndroidVaultRepository(
            context = context,
            preferences = CommitFailingPreferences(backing)
        )
        val file = VaultFile("offline-note", "note.md", "note.md", 6, 1, true)
        val offlineContent = "cached"
        try {
            repository.cacheOfflineMarkdown(
                selectedTree,
                VaultNote(file, offlineContent, VaultContentRevision.from(offlineContent.toByteArray()))
            )

            assertThrows(VaultStorageException::class.java) {
                runBlocking { repository.clearVault() }
            }
            assertEquals(selectedTree, backing.getString(SELECTED_TREE, null))
            assertEquals(true, repository.hasOfflineMarkdown(selectedTree, file))
        } finally {
            repository.clearOfflineCopies(selectedTree)
            backing.edit().apply {
                if (previousTree == null) remove(SELECTED_TREE) else putString(SELECTED_TREE, previousTree)
            }.commit()
        }
    }

    private class CommitFailingPreferences(
        private val backing: SharedPreferences
    ) : SharedPreferences by backing {
        override fun edit(): SharedPreferences.Editor = CommitFailingEditor(backing.edit())
    }

    private class CommitFailingEditor(
        private val backing: SharedPreferences.Editor
    ) : SharedPreferences.Editor by backing {
        override fun remove(key: String): SharedPreferences.Editor {
            backing.remove(key)
            return this
        }

        override fun commit(): Boolean = false

        override fun apply() = Unit
    }

    private companion object {
        const val PREFERENCES = "vault_preferences"
        const val SELECTED_TREE = "selected_vault_tree_uri"
    }
}
