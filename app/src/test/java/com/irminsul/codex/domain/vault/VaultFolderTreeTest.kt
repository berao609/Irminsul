package com.irminsul.codex.domain.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VaultFolderTreeTest {
    private fun file(path: String): VaultFile {
        val name = path.substringAfterLast('/')
        return VaultFile(
            documentId = path,
            displayName = name,
            relativePath = path,
            sizeBytes = 12,
            lastModifiedMillis = 1,
            isWritable = true
        )
    }

    @Test
    fun rootShowsOnlyDirectFilesAndFoldersIncludingEmptyFolders() {
        val result = VaultFolderTree.browse(
            allFiles = listOf(file("Home.md"), file("Projects/Plan.md"), file("Projects/Research/Paper.md")),
            currentPath = "",
            allFolders = listOf(VaultFolder("Archive", "Archive"), VaultFolder("Projects", "Projects"),
                VaultFolder("Projects/Research", "Research"))
        )

        assertEquals(listOf("Archive", "Projects"), result.folders.map { it.relativePath })
        assertEquals(listOf("Home.md"), result.files.map { it.relativePath })
    }

    @Test
    fun nestedFolderShowsItsDirectChildrenOnly() {
        val result = VaultFolderTree.browse(
            allFiles = listOf(file("Projects/Plan.md"), file("Projects/Research/Paper.md"),
                file("Projects/Research/Notes/Idea.md")),
            currentPath = "Projects",
            allFolders = listOf(VaultFolder("Projects/Research", "Research"),
                VaultFolder("Projects/Research/Notes", "Notes"))
        )

        assertEquals(listOf("Projects/Research"), result.folders.map { it.relativePath })
        assertEquals(listOf("Projects/Plan.md"), result.files.map { it.relativePath })
    }

    @Test
    fun nestedFolderCanBeOpenedAndReturnedToParent() {
        assertEquals("Projects/Research", VaultFolderTree.normalize("Projects/Research"))
        assertEquals("Projects", VaultFolderTree.parent("Projects/Research"))
        assertEquals("", VaultFolderTree.parent("Projects"))
    }

    @Test
    fun rejectsAbsoluteTraversalAndMalformedFolderPaths() {
        listOf("../private", "Projects/../private", "/absolute", "Projects//Research", "Projects/").forEach { path ->
            assertThrows(IllegalArgumentException::class.java) { VaultFolderTree.normalize(path) }
        }
    }

    @Test
    fun infersFoldersWhenExplicitFolderMetadataIsUnavailable() {
        val result = VaultFolderTree.browse(
            allFiles = listOf(file("Notes/Ideas/Graph.md")),
            currentPath = ""
        )

        assertEquals(listOf("Notes"), result.folders.map { it.relativePath })
        assertEquals(emptyList<VaultFile>(), result.files)
    }
}
