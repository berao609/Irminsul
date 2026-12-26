package com.irminsul.codex.integration.retrieval

import com.irminsul.codex.domain.retrieval.RetrievalQuery
import com.irminsul.codex.domain.retrieval.RetrievalSource
import com.irminsul.codex.domain.vault.VaultAttachment
import com.irminsul.codex.domain.vault.VaultContentRevision
import com.irminsul.codex.domain.vault.VaultFile
import com.irminsul.codex.domain.vault.VaultFolder
import com.irminsul.codex.domain.vault.VaultLocation
import com.irminsul.codex.domain.vault.VaultNote
import com.irminsul.codex.domain.vault.VaultRepository
import com.irminsul.codex.domain.vault.VaultReadLimitException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultRetrievalProviderTest {
    @Test
    fun exactVaultSelectionReadsOnlySelectedNoteIds() = runTest {
        val repository = FakeVaultRepository().apply {
            files = listOf(
                VaultFile("selected-note", "selected.md", "selected.md", 80, 1, false),
                VaultFile("other-note", "other.md", "other.md", 80, 2, false)
            )
        }
        val results = VaultRetrievalProvider(repository).retrieve(
            RetrievalQuery(
                "architecture",
                setOf(RetrievalSource.VAULT),
                selectedRecordIdsBySource = mapOf(
                    RetrievalSource.VAULT to setOf(
                        VaultContentRevision.from("selected-note".toByteArray(Charsets.UTF_8))
                    )
                )
            )
        )
        assertEquals(1, repository.reads)
        assertEquals(1, results.size)
        assertTrue(results.single().provenance.contains("selected.md"))
    }

    @Test
    fun returnsPathRevisionAndMatchedFieldsAsProvenance() = runTest {
        val repository = FakeVaultRepository()
        val evidence = VaultRetrievalProvider(repository).retrieve(
            RetrievalQuery("architecture", setOf(RetrievalSource.VAULT))
        ).single()

        assertEquals("VAULT", evidence.source.name)
        assertEquals(VaultContentRevision.from("note-1".toByteArray(Charsets.UTF_8)), evidence.sourceRecordId)
        assertEquals("Projects/architecture.md", evidence.payload!!.fields["relative_path"]?.let {
            (it as com.irminsul.codex.domain.model.StructuredData.StringValue).value
        })
        assertTrue(evidence.provenance.contains("revision-1"))
        assertEquals(1, repository.reads)
    }

    @Test
    fun limitsCandidateReadsAndSkipsUnknownOrOversizedFiles() = runTest {
        val repository = FakeVaultRepository().apply {
            files = buildList {
                add(VaultFile("unknown", "unknown.md", "unknown.md", null, 1, false))
                add(VaultFile("large", "large.md", "large.md", 300_000, 1, false))
                repeat(110) { index ->
                    add(VaultFile("note-$index", "note-$index.md", "note-$index.md", 40, index.toLong(), false))
                }
            }
        }
        VaultRetrievalProvider(repository).retrieve(
            RetrievalQuery("architecture", setOf(RetrievalSource.VAULT), limit = 50)
        )
        assertEquals(98, repository.reads)
    }

    @Test
    fun skipsFilesWhoseReportedSizeUnderstatesTheirActualSize() = runTest {
        val repository = FakeVaultRepository().apply {
            files = listOf(
                VaultFile("underreported", "oversized.md", "oversized.md", 20, 1, false),
                VaultFile("normal", "architecture.md", "architecture.md", 80, 2, false)
            )
        }
        val results = VaultRetrievalProvider(repository).retrieve(
            RetrievalQuery("architecture", setOf(RetrievalSource.VAULT))
        )
        assertEquals(1, results.size)
        assertEquals(2, repository.reads)
    }

    @Test
    fun doesNotReadWhenNoVaultIsSelected() = runTest {
        val repository = FakeVaultRepository().apply { location = null }
        assertTrue(
            VaultRetrievalProvider(repository).retrieve(
                RetrievalQuery("architecture", setOf(RetrievalSource.VAULT))
            ).isEmpty()
        )
        assertEquals(0, repository.reads)
    }

    private class FakeVaultRepository : VaultRepository {
        var reads = 0
        var location: VaultLocation? = VaultLocation("content://tree/root", "Vault", true, true)
        var files = listOf(VaultFile("note-1", "architecture.md", "Projects/architecture.md", 80, 1, false))
        override suspend fun currentVault() = location
        override suspend fun selectVault(treeUri: String) = Unit
        override suspend fun clearVault() = Unit
        override suspend fun listMarkdownFiles() = files
        override suspend fun listFolders(): List<VaultFolder> = emptyList()
        override suspend fun listAttachments(): List<VaultAttachment> = emptyList()
        override suspend fun readMarkdown(file: VaultFile): VaultNote {
            reads++
            val content = if (file.documentId == "underreported") {
                "x".repeat(300_000)
            } else {
                "# Architecture\nThe architecture supports local retrieval."
            }
            return VaultNote(file, content, "revision-1")
        }
        override suspend fun updateMarkdown(file: VaultFile, expectedRevision: String, content: String): VaultNote =
            error("Not used")
        override suspend fun createMarkdown(name: String, content: String, parentRelativePath: String): VaultFile = error("Not used")
        override suspend fun renameMarkdown(file: VaultFile, expectedRevision: String, newName: String): VaultFile = error("Not used")
        override suspend fun deleteMarkdown(file: VaultFile, expectedRevision: String) = error("Not used")
    }
}
