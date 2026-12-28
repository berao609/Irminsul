package com.irminsul.codex.presentation

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.irminsul.codex.domain.vault.VaultFile
import org.junit.Rule
import org.junit.Test

class VaultNoteRestorationStateTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val note = VaultFile(
        documentId = "provider-document-17",
        displayName = "Saved answer.md",
        relativePath = "Assistant/Saved answer.md",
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
}
