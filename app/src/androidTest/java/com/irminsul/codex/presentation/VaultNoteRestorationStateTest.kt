package com.irminsul.codex.presentation

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.irminsul.codex.domain.vault.VaultFile
import com.irminsul.codex.domain.vault.VaultRepository
import com.irminsul.codex.domain.vault.VaultLocation
import com.irminsul.codex.domain.vault.VaultNote
import com.irminsul.codex.domain.vault.VaultContentRevision
import com.irminsul.codex.domain.vault.VaultAttachment
import com.irminsul.codex.presentation.viewmodel.VaultViewModel
import com.irminsul.codex.presentation.viewmodel.VaultProviderStatus
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class VaultNoteRestorationStateTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val note = VaultFile(
        documentId = "provider-document-17",
        displayName = "Saved answer.md",
        relativePath = "Saved answer.md",
        sizeBytes = 512L,
        lastModifiedMillis = 42L,
        isWritable = true
    )

    @Test
    fun restoresOnlyExactNoteIdentityForTheSameVault() {
        val restorationTester = StateRestorationTester(composeRule)

        restorationTester.setContent {
            MaterialTheme {
                val state = rememberVaultNoteRestorationState()
                Column {
                    Button(onClick = { state.remember(note, "content://vault/one") }) {
                        Text("Open note")
                    }
                    Text(
                        state.resolve(
                            "content://vault/one",
                            listOf(note)
                        )?.relativePath ?: "not-restored"
                    )
                    Text(
                        state.resolve(
                            "content://vault/two",
                            listOf(note)
                        )?.relativePath ?: "wrong-vault"
                    )
                }
            }
        }

        composeRule.onNodeWithText("Open note").performClick()
        composeRule.waitForIdle()
        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(note.relativePath).assertExists()
        composeRule.onNodeWithText("wrong-vault").assertExists()
    }

    @Test
    fun missingOrMovedProviderFileDoesNotResolveToAnotherNote() {
        val restorationTester = StateRestorationTester(composeRule)
        restorationTester.setContent {
            MaterialTheme {
                val state = rememberVaultNoteRestorationState()
                Column {
                    Button(onClick = { state.remember(note, "content://vault/one") }) {
                        Text("Open note")
                    }
                    Text(
                        state.resolve(
                            "content://vault/one",
                            listOf(note.copy(relativePath = "Assistant/Renamed.md"))
                        )?.relativePath ?: "missing-exact-file"
                    )
                    Text(
                        state.resolve("content://vault/two", listOf(note))?.relativePath
                            ?: "different-vault"
                    )
                }
            }
        }
        composeRule.onNodeWithText("Open note").performClick()
        composeRule.waitForIdle()
        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.onNodeWithText("missing-exact-file").assertExists()
        composeRule.onNodeWithText("different-vault").assertExists()
    }


    @Test
    fun vaultScreenReopensSavedAnswerFromNewViewModelAfterSavedStateRestoration() {
        val file = note.copy(
            displayName = "Saved answer.md",
            relativePath = "Assistant/Saved answer.md",
            sizeBytes = 96L
        )
        val repository = FakeVaultRepository(file, "# Saved answer\n\nRestored answer body\n\nSource provenance is preserved.")
        var viewModel = VaultViewModel(repository)
        val restorationTester = StateRestorationTester(composeRule)
        restorationTester.setContent {
            MaterialTheme {
                VaultScreen(viewModel = viewModel)
            }
        }

        composeRule.waitUntil(10_000) {
            viewModel.uiState.value.providerStatus == VaultProviderStatus.AVAILABLE &&
                !viewModel.uiState.value.isRefreshing
        }
        // The vault header and cache controls precede the folder rows in the lazy list.
        // Scroll the virtualized list to the actual folder item before clicking it.
        composeRule.onNodeWithTag("vault-browser-list").performScrollToNode(hasText("Assistant"))
        composeRule.onNodeWithText("Assistant").performClick()
        composeRule.waitUntil(10_000) {
            viewModel.uiState.value.currentFolderPath == "Assistant"
        }
        composeRule.onNodeWithText(file.displayName).performClick()
        composeRule.waitUntil(10_000) {
            viewModel.uiState.value.selectedNote?.file?.documentId == file.documentId
        }
        composeRule.onNodeWithText("Restored answer body", substring = true).assertExists()
        val readsBeforeRecreation = repository.readCount

        // A fresh ViewModel simulates the app-side repository/session recreation. Compose
        // saved-instance-state must restore only the note identity, then reload provider bytes.
        viewModel = VaultViewModel(repository)
        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.waitUntil(10_000) {
            viewModel.uiState.value.selectedNote?.file?.documentId == file.documentId
        }

        composeRule.onNodeWithText("Restored answer body", substring = true).assertExists()
        composeRule.onNodeWithText(file.relativePath).assertExists()
        assertTrue(repository.readCount > readsBeforeRecreation)
    }

    @Test
    fun ambiguousDuplicateProviderIdentityFailsClosed() {
        val restorationTester = StateRestorationTester(composeRule)
        val duplicate = note.copy(displayName = "Different label.md")
        restorationTester.setContent {
            MaterialTheme {
                val state = rememberVaultNoteRestorationState()
                Column {
                    Button(onClick = { state.remember(note, "content://vault/one") }) {
                        Text("Open note")
                    }
                    Text(
                        state.resolve(
                            "content://vault/one",
                            listOf(note, duplicate)
                        )?.relativePath ?: "ambiguous-identity"
                    )
                }
            }
        }
        composeRule.onNodeWithText("Open note").performClick()
        composeRule.waitForIdle()
        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.onNodeWithText("ambiguous-identity").assertExists()
    }

    @Test
    fun clearingIdentityPreventsReopeningAfterUserClosesNote() {
        val restorationTester = StateRestorationTester(composeRule)
        restorationTester.setContent {
            MaterialTheme {
                val state = rememberVaultNoteRestorationState()
                Column {
                    Button(onClick = { state.remember(note, "content://vault/one") }) {
                        Text("Open note")
                    }
                    Button(onClick = state::clear) { Text("Close note") }
                    Text(if (state.hasIdentity()) "identity-present" else "identity-cleared")
                    Text(
                        state.resolve("content://vault/one", listOf(note))?.relativePath
                            ?: "not-restored"
                    )
                }
            }
        }
        composeRule.onNodeWithText("Open note").performClick()
        composeRule.onNodeWithText("Close note").performClick()
        composeRule.waitForIdle()
        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.onNodeWithText("identity-cleared").assertExists()
        composeRule.onNodeWithText("not-restored").assertExists()
    }
    private class FakeVaultRepository(
        private val file: VaultFile,
        private var content: String
    ) : VaultRepository {
        var readCount: Int = 0
            private set
        private var vault: VaultLocation? = VaultLocation(
            treeUri = "content://vault/one",
            displayName = "Test Vault",
            isAvailable = true,
            isWritable = true
        )

        override suspend fun currentVault(): VaultLocation? = vault
        override suspend fun selectVault(treeUri: String) {
            vault = VaultLocation(treeUri, "Test Vault", true, true)
        }
        override suspend fun clearVault() { vault = null }
        override suspend fun listMarkdownFiles(): List<VaultFile> = listOf(file)
        override suspend fun listFolders(): List<com.irminsul.codex.domain.vault.VaultFolder> = listOf(
            com.irminsul.codex.domain.vault.VaultFolder(relativePath = "Assistant", displayName = "Assistant")
        )
        override suspend fun listAttachments(): List<VaultAttachment> = emptyList()
        override suspend fun readMarkdown(file: VaultFile): VaultNote {
            check(file.documentId == this.file.documentId)
            readCount++
            return VaultNote(file, content, VaultContentRevision.from(content.toByteArray(Charsets.UTF_8)))
        }
        override suspend fun updateMarkdown(file: VaultFile, expectedRevision: String, content: String): VaultNote {
            this.content = content
            return readMarkdown(file)
        }
        override suspend fun createMarkdown(name: String, content: String, parentRelativePath: String): VaultFile =
            file.copy(displayName = name, relativePath = if (parentRelativePath.isBlank()) name else "$parentRelativePath/$name")
        override suspend fun renameMarkdown(file: VaultFile, expectedRevision: String, newName: String): VaultFile =
            file.copy(displayName = newName, relativePath = newName)
        override suspend fun deleteMarkdown(file: VaultFile, expectedRevision: String) = Unit
    }
}
