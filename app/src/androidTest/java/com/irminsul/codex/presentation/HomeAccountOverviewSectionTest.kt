package com.irminsul.codex.presentation

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.performClick
import com.irminsul.codex.domain.model.AccountProfileSummary
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HomeAccountOverviewSectionTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun disconnectedAccountShowsConnectGuidanceAndNoSnapshotState() {
        composeRule.setContent {
            MaterialTheme {
                HomeAccountOverviewSection(
                    uid = "",
                    accountProfile = null,
                    statusMessage = null,
                    rosterCount = null,
                    exportedAt = null,
                    hasSnapshot = false,
                    onOpenAnalysis = {}
                )
            }
        }

        composeRule.onNodeWithText("No account connected").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Connect your HoYoLAB account from Account to get started"
        ).assertIsDisplayed()
        composeRule.onNodeWithText(
            "No account snapshot yet. Retrieve your account data from Visuals to build your profile."
        ).assertIsDisplayed()
        composeRule.onAllNodesWithText("UID").assertCountEquals(0)
    }

    @Test
    fun savedAccountSnapshotDisplaysIdentityOverviewAndOpensAnalysis() {
        var analysisRequested = false

        composeRule.setContent {
            MaterialTheme {
                HomeAccountOverviewSection(
                    uid = "123456789",
                    accountProfile = null,
                    statusMessage = null,
                    rosterCount = 12,
                    exportedAt = "2026-11-30 10:30",
                    hasSnapshot = true,
                    onOpenAnalysis = { analysisRequested = true }
                )
            }
        }

        composeRule.onNodeWithText("Genshin Impact").assertIsDisplayed()
        composeRule.onNodeWithText("UID 123456789").assertIsDisplayed()
        composeRule.onNodeWithText("Asia Server").assertIsDisplayed()
        composeRule.onNodeWithText("Account snapshot").assertIsDisplayed()
        assertTrue(
            composeRule.onNodeWithText("Account snapshot")
                .fetchSemanticsNode().config.contains(SemanticsProperties.Heading)
        )
        composeRule.onNodeWithText("12").assertIsDisplayed()
        composeRule.onNodeWithText("Characters retrieved").assertIsDisplayed()
        composeRule.onNodeWithText("Last retrieved").assertIsDisplayed()
        composeRule.onNodeWithText("2026-11-30 10:30").assertIsDisplayed()

        composeRule.onNodeWithText("View analysis").performClick()
        composeRule.runOnIdle {
            assertTrue(analysisRequested)
        }
    }

    @Test
    fun profileIdentityUsesProfileUidAndServerName() {
        composeRule.setContent {
            MaterialTheme {
                HomeAccountOverviewSection(
                    uid = "800111222",
                    accountProfile = AccountProfileSummary(
                        nickname = "Traveler",
                        uid = "800333444",
                        serverName = "Asia",
                        avatarUrl = null
                    ),
                    statusMessage = null,
                    rosterCount = null,
                    exportedAt = null,
                    hasSnapshot = false,
                    onOpenAnalysis = {}
                )
            }
        }

        composeRule.onNodeWithText("Traveler").assertIsDisplayed()
        composeRule.onNodeWithText("UID 800333444").assertIsDisplayed()
        composeRule.onNodeWithText("Asia Server").assertIsDisplayed()
        composeRule.onAllNodesWithText("UID 800111222").assertCountEquals(0)
    }
}
