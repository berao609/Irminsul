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
    fun derivedCacheBudgetsAreIndependentPerVaultAndRejectOversizedSnapshots() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cache = AndroidVaultIndexCache(context)
        val firstVault = "content://test.provider/tree/metadata-budget-a"
        val secondVault = "content://test.provider/tree/metadata-budget-b"
        cache.setBudgetBytes(firstVault, 1L * 1024 * 1024)

        assertEquals(1L * 1024 * 1024, cache.budgetBytes(firstVault))
        assertEquals(16L * 1024 * 1024, cache.budgetBytes(secondVault))

        val oversizedFiles = List(8_000) { index ->
            VaultFile("doc-$index", "N".repeat(256) + index + ".md", "folder/" + "P".repeat(80) + index,
                100, index.toLong(), false)
        }
        val oversized = VaultCachedIndex(
            firstVault,
            VaultListing(oversizedFiles, emptyList(), emptyList()),
            VaultGraphIndex(oversizedFiles, emptyList(), oversizedFiles.size, 0, 0),
            System.currentTimeMillis(),
            emptyMap()
        )
        cache.write(oversized)
        assertTrue(cache.usage(firstVault) == 0L)
        assertEquals(null, cache.read(firstVault))

        val storedWithinDefaultBudget = oversized.copy(vaultTreeUri = secondVault)
        cache.write(storedWithinDefaultBudget)
        assertTrue(cache.usage(secondVault) > 1L * 1024 * 1024)
        cache.setBudgetBytes(secondVault, 1L * 1024 * 1024)
        assertEquals(0L, cache.usage(secondVault))
        assertEquals(null, cache.read(secondVault))
    }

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
        assertEquals(200L, cache.cachedAt(treeUri))
        cache.clear(treeUri)
        assertEquals(0L, cache.usage(treeUri))
    }
}
