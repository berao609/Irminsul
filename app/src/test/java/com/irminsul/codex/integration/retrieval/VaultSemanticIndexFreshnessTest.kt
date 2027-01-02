package com.irminsul.codex.integration.retrieval

import com.irminsul.codex.domain.vault.VaultFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class VaultSemanticIndexFreshnessTest {
    @Test
    fun renameChangesSemanticRevisionEvenWhenNoteBytesDoNotChange() {
        val original = VaultFile(
            documentId = "document-1",
            displayName = "Old title.md",
            relativePath = "Old title.md",
            sizeBytes = 42,
            lastModifiedMillis = 100L,
            isWritable = true
        )
        val renamed = original.copy(displayName = "New title.md", relativePath = "New title.md")

        val originalRevision = vaultSemanticRevision(original, "same-content-sha256")
        val renamedRevision = vaultSemanticRevision(renamed, "same-content-sha256")

        assertNotEquals(originalRevision, renamedRevision)
        assertEquals(originalRevision, vaultSemanticRevision(original, "same-content-sha256"))
    }
}
