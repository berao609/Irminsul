package com.irminsul.codex.presentation

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.irminsul.codex.domain.model.AccountDailyNote
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class HomeDailyNoteSectionTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun loadingWithoutCachedNoteDoesNotShowUnavailablePrompt() {
        composeRule.setContent {
            MaterialTheme {
                HomeDailyNoteSection(
                    note = null,
                    statusMessage = null,
                    isLoading = true,
                    canSync = true,
                    isExporting = false,
                    onRefresh = {}
                )
            }
        }

        composeRule.onNodeWithText("Daily activity not loaded").assertIsNotDisplayed()
        composeRule.onNodeWithText("Sync Daily Note").assertIsNotDisplayed()
    }

    @Test
    fun unavailableDailyNoteShowsFailureAndAllowsRetry() {
        var refreshCount = 0
        composeRule.setContent {
            MaterialTheme {
                HomeDailyNoteSection(
                    note = null,
                    statusMessage = "Daily Note is unavailable.",
                    isLoading = false,
                    canSync = true,
                    isExporting = false,
                    onRefresh = { refreshCount++ }
                )
            }
        }

        composeRule.onNodeWithText("Daily activity not loaded").assertIsDisplayed()
        composeRule.onNodeWithText("Daily Note is unavailable.").assertIsDisplayed()
        composeRule.onNodeWithText("Sync Daily Note").assertIsEnabled().performClick()
        composeRule.runOnIdle { assertEquals(1, refreshCount) }
    }

    @Test
    fun availableDailyNoteRendersMetricsAndRefreshAction() {
        var refreshCount = 0
        val note = AccountDailyNote(
            currentResin = 120,
            maxResin = 200,
            resinRecoveryTime = 3_600L,
            finishedTaskNum = 4,
            totalTaskNum = 4,
            isExtraTaskRewardReceived = true,
            remainResinDiscountNum = 3,
            resinDiscountNumLimit = 3,
            currentHomeCoin = 1_200,
            maxHomeCoin = 2_400,
            currentExpeditionNum = 5,
            maxExpeditionNum = 5,
            transformerObtained = true,
            transformerRecoveryTimeSeconds = 0L,
            transformerReached = true
        )

        composeRule.setContent {
            MaterialTheme {
                HomeDailyNoteSection(
                    note = note,
                    statusMessage = null,
                    isLoading = false,
                    canSync = true,
                    isExporting = false,
                    onRefresh = { refreshCount++ }
                )
            }
        }

        composeRule.onNodeWithText("Real-Time Notes").assertIsDisplayed()
        composeRule.onNodeWithText("ORIGINAL RESIN").assertIsDisplayed()
        composeRule.onNodeWithText("120").assertIsDisplayed()
        composeRule.onNodeWithText("/ 200").assertIsDisplayed()
        composeRule.onNodeWithText("Expeditions").assertIsDisplayed()
        composeRule.onNodeWithText("5/5").assertIsDisplayed()
        composeRule.onNodeWithText("Realm Currency").assertIsDisplayed()
        composeRule.onNodeWithText("1200/2400").assertIsDisplayed()
        composeRule.onNodeWithText("Daily Commissions").assertIsDisplayed()
        composeRule.onNodeWithText("All claimed").assertIsDisplayed()
        composeRule.onNodeWithText("Parametric Transformer").assertIsDisplayed()
        composeRule.onNodeWithText("Ready").assertIsDisplayed()

        composeRule.onNodeWithText("Refresh").assertIsEnabled().performClick()
        composeRule.runOnIdle { assertEquals(1, refreshCount) }
    }

    @Test
    fun cachedDailyNoteShowsStaleWarningAndDisablesRefreshWhileLoading() {
        var refreshCount = 0
        val note = AccountDailyNote(
            currentResin = 80,
            maxResin = 200,
            resinRecoveryTime = 7_200L,
            finishedTaskNum = null,
            totalTaskNum = null,
            isExtraTaskRewardReceived = null,
            remainResinDiscountNum = null,
            resinDiscountNumLimit = null,
            currentHomeCoin = null,
            maxHomeCoin = null,
            currentExpeditionNum = null,
            maxExpeditionNum = null,
            transformerObtained = null,
            transformerRecoveryTimeSeconds = null,
            transformerReached = null
        )

        composeRule.setContent {
            MaterialTheme {
                HomeDailyNoteSection(
                    note = note,
                    statusMessage = "Refresh failed. Showing the last successful Daily Note.",
                    isLoading = true,
                    canSync = true,
                    isExporting = false,
                    onRefresh = { refreshCount++ }
                )
            }
        }

        composeRule.onNodeWithText(
            "Refresh failed. Showing the last successful Daily Note."
        ).assertIsDisplayed()
        composeRule.onNodeWithText("80").assertIsDisplayed()
        composeRule.onNodeWithText("Refreshing…").assertIsNotEnabled()
        composeRule.runOnIdle { assertEquals(0, refreshCount) }
    }
}
