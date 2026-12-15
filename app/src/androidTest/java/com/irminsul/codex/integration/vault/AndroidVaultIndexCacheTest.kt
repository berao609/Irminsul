package com.irminsul.codex.integration.vault

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.irminsul.codex.domain.vault.VaultCachedIndex
import com.irminsul.codex.domain.vault.VaultFile
import com.irminsul.codex.domain.vault.VaultGraphIndex
import com.irminsul.codex.domain.vault.VaultListing
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidVaultIndexCacheTest {
    @Test
    fun offlineContentUsageTracksSavedCopiesAndClearRemovesOnlyCacheFiles() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cache = AndroidVaultOfflineContentCache(context)
        val treeUri = "content://test.provider/tree/offline-usage-test"
        val content = "offline note"
        val file = VaultFile("offline-doc", "offline.md", "offline.md", content.length.toLong(), 1, false)
        val note = com.irminsul.codex.domain.vault.VaultNote(
            file, content, com.irminsul.codex.domain.vault.VaultContentRevision.from(content.toByteArray())
        )

        cache.write(treeUri, note)
        val usage = cache.usage(treeUri)
        assertTrue(usage.first > 0)
        assertEquals(1, usage.second)
        cache.clearTree(treeUri)
        assertEquals(0L to 0, cache.usage(treeUri))
    }

    @Test
    fun encryptedCacheRoundTripPreservesExactSourceRevisions() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cache = AndroidVaultIndexCache(context)
        val treeUri = "content://test.provider/tree/cache-test"
        val file = VaultFile("doc-1", "note.md", "note.md", 9, 100, true)
        val revision = "0123456789abcdef".repeat(4)
        val expected = VaultCachedIndex(
            vaultTreeUri = treeUri,
            listing = VaultListing(listOf(file), emptyList(), emptyList()),
            graph = VaultGraphIndex(listOf(file), emptyList(), 1, 0, 0),
            cachedAtMillis = 200,
            contentRevisions = mapOf(file.documentId to revision)
        )

        cache.write(expected)
        val actual = cache.read(treeUri)

        assertNotNull(actual)
        assertEquals(expected, actual)
        assertTrue(cache.usage(treeUri) > 0)
        cache.clear(treeUri)
        assertEquals(0L, cache.usage(treeUri))
    }
}
