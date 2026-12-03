package com.irminsul.codex.presentation

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class InitialSignInSectionTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun signInActionIsAvailableWhenSessionIsReady() {
        var signInRequested = false

        composeRule.setContent {
            MaterialTheme {
                InitialSignInSection(
                    isLoading = false,
                    credentialLoadError = false,
                    errorMessage = null,
                    onSignIn = { signInRequested = true },
                    onClearSavedCredentials = {}
                )
            }
        }

        composeRule.onNodeWithText("Irminsul Codex").assertIsDisplayed()
        composeRule.onNodeWithText("Sign in with HoYoLAB")
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()

        composeRule.runOnIdle {
            assertTrue(signInRequested)
        }
    }

    @Test
    fun loadingAndCredentialErrorsAreShownWithoutEnablingSignIn() {
        var clearRequested = false

        composeRule.setContent {
            MaterialTheme {
                InitialSignInSection(
                    isLoading = true,
                    credentialLoadError = true,
                    errorMessage = "Authentication failed. Please try again.",
                    onSignIn = {},
                    onClearSavedCredentials = { clearRequested = true }
                )
            }
        }

        composeRule.onNodeWithText("Signing in...").assertIsDisplayed().assertIsNotEnabled()
        composeRule.onNodeWithText(
            "The saved session could not be unlocked. Clear it before signing in again."
        ).assertIsDisplayed()
        composeRule.onNodeWithText("Authentication failed. Please try again.")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Clear saved credentials")
            .assertIsDisplayed()
            .performClick()

        composeRule.runOnIdle {
            assertTrue(clearRequested)
        }
    }
}
