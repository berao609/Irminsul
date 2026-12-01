package com.irminsul.codex.presentation

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AccountDataJsonPreviewDialogTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun previewShowsTitleLineCountAndReadOnlyJsonContent() {
        composeRule.setContent {
            MaterialTheme {
                AccountDataJsonPreviewDialog(
                    json = "{\n  \"uid\": \"123456789\"\n}",
                    onDismiss = {},
                    onCopy = {}
                )
            }
        }

        composeRule.onNodeWithText("Account JSON Preview").assertIsDisplayed()
        composeRule.onNodeWithText("3 lines · read-only preview").assertIsDisplayed()
        composeRule.onNodeWithText("{").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("  \"uid\": \"123456789\"").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("}").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun copyActionInvokesFullJsonCallback() {
        val json = "{\"uid\":\"123456789\"}"
        var copied = false

        composeRule.setContent {
            MaterialTheme {
                AccountDataJsonPreviewDialog(
                    json = json,
                    onDismiss = {},
                    onCopy = { copied = true }
                )
            }
        }

        composeRule.onNodeWithText("Copy full JSON").performClick()
        composeRule.runOnIdle { assertTrue(copied) }
    }

    @Test
    fun closeActionInvokesDismissCallback() {
        var dismissed = false

        composeRule.setContent {
            MaterialTheme {
                AccountDataJsonPreviewDialog(
                    json = "{}",
                    onDismiss = { dismissed = true },
                    onCopy = {}
                )
            }
        }

        composeRule.onNodeWithText("Close").performClick()
        composeRule.runOnIdle { assertTrue(dismissed) }
    }
}
