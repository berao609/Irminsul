package com.irminsul.codex.presentation

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AccountDataExportSectionTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun exportingStateShowsProgressAndDisablesRetrieveAction() {
        composeRule.setContent {
            MaterialTheme {
                AccountDataExportSection(
                    progress = "Retrieving character data",
                    exportStatus = null,
                    hasExport = false,
                    isExporting = true,
                    isRestoringSnapshot = false,
                    onExport = {},
                    onPreview = {},
                    onSave = {}
                )
            }
        }

        composeRule.onNodeWithText("Account Data Export").assertIsDisplayed()
        composeRule.onNodeWithText("Retrieving character data").assertIsDisplayed()
        composeRule.onNodeWithText("Extracting...").assertIsDisplayed().assertIsNotEnabled()
        composeRule.onNodeWithText("Preview JSON").assertDoesNotExist()
        composeRule.onNodeWithText("Save JSON").assertDoesNotExist()
    }

    @Test
    fun restoringSnapshotDisablesRetrieveAction() {
        composeRule.setContent {
            MaterialTheme {
                AccountDataExportSection(
                    progress = null,
                    exportStatus = null,
                    hasExport = false,
                    isExporting = false,
                    isRestoringSnapshot = true,
                    onExport = {},
                    onPreview = {},
                    onSave = {}
                )
            }
        }

        composeRule.onNodeWithText("Retrieve JSON").assertIsNotEnabled()
    }

    @Test
    fun completedExportExposesPreviewAndSaveActions() {
        var previewRequested = false
        var saveRequested = false
        var refreshRequested = false

        composeRule.setContent {
            MaterialTheme {
                AccountDataExportSection(
                    progress = null,
                    exportStatus = "Complete export (12 KB). Ready to preview or save.",
                    hasExport = true,
                    isExporting = false,
                    isRestoringSnapshot = false,
                    onExport = { refreshRequested = true },
                    onPreview = { previewRequested = true },
                    onSave = { saveRequested = true }
                )
            }
        }

        composeRule.onNodeWithText("Complete export (12 KB). Ready to preview or save.")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Refresh JSON").assertIsEnabled().performClick()
        composeRule.onNodeWithText("Preview JSON").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Save JSON").assertIsDisplayed().performClick()

        composeRule.runOnIdle {
            assertTrue(refreshRequested)
            assertTrue(previewRequested)
            assertTrue(saveRequested)
        }
    }

    @Test
    fun failedOrPartialExportStatusRemainsVisible() {
        composeRule.setContent {
            MaterialTheme {
                AccountDataExportSection(
                    progress = null,
                    exportStatus = "Partial export. Some sections are unavailable.",
                    hasExport = false,
                    isExporting = false,
                    isRestoringSnapshot = false,
                    onExport = {},
                    onPreview = {},
                    onSave = {}
                )
            }
        }

        composeRule.onNodeWithText(
            "Partial export. Some sections are unavailable."
        ).assertIsDisplayed()
        composeRule.onNodeWithText("Retrieve JSON").assertIsEnabled()
    }
}
