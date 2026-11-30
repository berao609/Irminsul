package com.irminsul.codex.presentation

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class CodexBottomNavigationBarTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun primaryDestinationsRenderAndSelectionUpdates() {
        val selectedTab = mutableStateOf(CodexTab.HOME)
        var openedAiAssistant = false

        composeRule.setContent {
            MaterialTheme {
                CodexBottomNavigationBar(
                    selectedTab = selectedTab.value,
                    onTabSelected = { selectedTab.value = it },
                    onOpenAi = { openedAiAssistant = true }
                )
            }
        }

        composeRule.onNodeWithText("Home").assertExists().assertIsSelected()
        composeRule.onNodeWithText("Visuals").assertExists().assertIsNotSelected()
        composeRule.onNodeWithText("Tools").assertExists()
        composeRule.onNodeWithText("Account").assertExists()

        composeRule.onNodeWithText("Visuals").performClick()
        composeRule.runOnIdle {
            assertEquals(CodexTab.VISUALS, selectedTab.value)
        }
        composeRule.onNodeWithText("Visuals").assertIsSelected()

        composeRule.onNodeWithText("Tools").performClick()
        composeRule.runOnIdle {
            assertEquals(CodexTab.TOOLS, selectedTab.value)
        }

        composeRule.onNodeWithText("Account").performClick()
        composeRule.runOnIdle {
            assertEquals(CodexTab.ACCOUNT, selectedTab.value)
        }

        composeRule.onNodeWithContentDescription("Open AI assistant")
            .assertExists()
            .performClick()
        composeRule.runOnIdle {
            assertEquals(true, openedAiAssistant)
        }
    }
}
