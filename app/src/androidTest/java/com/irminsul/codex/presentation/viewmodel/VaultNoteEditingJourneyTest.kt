package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.irminsul.codex.domain.vault.VaultAttachment
import com.irminsul.codex.domain.vault.VaultFile
import com.irminsul.codex.domain.vault.VaultFolder
import com.irminsul.codex.domain.vault.VaultLocation
import com.irminsul.codex.domain.vault.VaultNote
import com.irminsul.codex.domain.vault.VaultRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import java.security.MessageDigest

@RunWith(AndroidJUnit4::class)
class VaultNoteEditingJourneyTest {
    @Test
    fun createEditSaveCloseAndReopenPreservesExactMarkdownSource() = runBlocking {
        val repository = InMemoryVaultRepository()
        val store = ViewModelStore()
        lateinit var viewModel: VaultViewModel

        try {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                viewModel = VaultViewModel(repository)
                store.put("vault-note-editing-journey", viewModel)
            }
            withTimeout(10_000) {
                viewModel.uiState.first {
                    !it.isLoading && !it.isRefreshing &&
                        it.providerStatus == VaultProviderStatus.AVAILABLE
                }
            }

            val initial = "# Cell biology\n\nMitochondria produce ATP."
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                viewModel.createNote("Cell biology.md", initial)
            }
            withTimeout(10_000) {
                viewModel.uiState.first {
                    !it.isCreating && it.selectedNote?.content == initial
                }
            }
            val createdFile = requireNotNull(viewModel.uiState.value.selectedNote).file
            assertEquals("Cell biology.md", createdFile.displayName)
            assertEquals(initial, repository.readMarkdown(createdFile).content)

            val dollar = 36.toChar()
            val edited = listOf(
                "# Cell biology",
                "",
                "Inline formula \\(x^2 + y^2\\).",
                "",
                dollar.toString() + dollar + "E = mc^2" + dollar + dollar
            ).joinToString("\n")
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                viewModel.saveNote(edited)
            }
            withTimeout(10_000) {
                viewModel.uiState.first {
                    !it.isSaving && it.selectedNote?.content == edited
                }
            }
            assertEquals(edited, repository.readMarkdown(createdFile).content)

            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                viewModel.closeNote()
            }
            withTimeout(10_000) {
                viewModel.uiState.first { it.selectedNote == null }
            }
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                viewModel.openNote(createdFile)
            }
            withTimeout(10_000) {
                viewModel.uiState.first { it.selectedNote?.content == edited }
            }

            assertEquals(edited, viewModel.uiState.value.selectedNote?.content)
            assertNotNull(viewModel.uiState.value.selectedDocument)
            assertEquals(edited, repository.readMarkdown(createdFile).content)
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                store.clear()
            }
        }
    }

    private class InMemoryVaultRepository : VaultRepository {
        private val notes = linkedMapOf<String, VaultNote>()
        private var nextId = 0
        private var modifiedAt = 1L

        override suspend fun currentVault() =
            VaultLocation("content://vault/note-editing", "Note editing journey", true, true)

        override suspend fun selectVault(treeUri: String) = Unit
        override suspend fun clearVault() = Unit
        override suspend fun listMarkdownFiles(): List<VaultFile> = notes.values.map { it.file }
        override suspend fun listFolders(): List<VaultFolder> = emptyList()
        override suspend fun listAttachments(): List<VaultAttachment> = emptyList()

        override suspend fun readMarkdown(file: VaultFile): VaultNote =
            notes[file.documentId] ?: error("The exact note no longer exists.")

        override suspend fun updateMarkdown(
            file: VaultFile,
            expectedRevision: String,
            content: String
        ): VaultNote {
            val current = notes[file.documentId] ?: error("The exact note no longer exists.")
            check(current.revision == expectedRevision) { "The note changed outside Irminsul." }
            val updatedFile = current.file.copy(
                sizeBytes = content.toByteArray(Charsets.UTF_8).size.toLong(),
                lastModifiedMillis = ++modifiedAt
            )
            val updated = VaultNote(updatedFile, content, revision(content))
            notes[file.documentId] = updated
            return updated
        }

        override suspend fun createMarkdown(
            name: String,
            content: String,
            parentRelativePath: String
        ): VaultFile {
            require(parentRelativePath.isEmpty())
            require(name.endsWith(".md", ignoreCase = true))
            val file = VaultFile(
                documentId = "note-" + ++nextId,
                displayName = name,
                relativePath = name,
                sizeBytes = content.toByteArray(Charsets.UTF_8).size.toLong(),
                lastModifiedMillis = ++modifiedAt,
                isWritable = true
            )
            notes[file.documentId] = VaultNote(file, content, revision(content))
            return file
        }

        override suspend fun renameMarkdown(
            file: VaultFile,
            expectedRevision: String,
            newName: String
        ): VaultFile = error("Not used")

        override suspend fun deleteMarkdown(file: VaultFile, expectedRevision: String) {
            error("Not used")
        }

        private fun revision(content: String): String =
            MessageDigest.getInstance("SHA-256")
                .digest(content.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
