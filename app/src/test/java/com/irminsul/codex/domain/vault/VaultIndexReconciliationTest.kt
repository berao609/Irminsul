package com.irminsul.codex.domain.vault

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultIndexReconciliationTest {
    private val file = VaultFile("doc-1", "note.md", "folder/note.md", 12, 100, true)
    private val graph = VaultGraphIndex(emptyList(), emptyList(), 0, 0, 0)

    private fun cached(revisions: Map<String, String> = mapOf("doc-1" to "revision-a")) =
        VaultCachedIndex("tree", VaultListing(listOf(file), emptyList(), emptyList()), graph, 1, revisions)

    @Test
    fun sameListingAndExactContentRevisionCanReuseGraph() {
        assertTrue(VaultIndexReconciliation.isCurrent(
            cached(), VaultListing(listOf(file), emptyList(), emptyList()), mapOf("doc-1" to "revision-a")
        ))
    }

    @Test
    fun sameSizeAndTimestampExternalEditInvalidatesGraph() {
        assertFalse(VaultIndexReconciliation.isCurrent(
            cached(), VaultListing(listOf(file), emptyList(), emptyList()), mapOf("doc-1" to "revision-b")
        ))
    }

    @Test
    fun moveRenameReplacementAndDeletionInvalidateGraph() {
        val changedListings = listOf(
            VaultListing(listOf(file.copy(relativePath = "other/note.md")), emptyList(), emptyList()),
            VaultListing(listOf(file.copy(displayName = "renamed.md", relativePath = "folder/renamed.md")), emptyList(), emptyList()),
            VaultListing(listOf(file.copy(documentId = "doc-2")), emptyList(), emptyList()),
            VaultListing(emptyList(), emptyList(), emptyList())
        )
        changedListings.forEach { live ->
            assertFalse(VaultIndexReconciliation.isCurrent(cached(), live, mapOf("doc-1" to "revision-a")))
        }
    }

    @Test
    fun cacheWithoutContentRevisionsIsAlwaysInvalidated() {
        assertFalse(VaultIndexReconciliation.isCurrent(
            cached(emptyMap()), VaultListing(listOf(file), emptyList(), emptyList()), emptyMap()
        ))
    }
}
