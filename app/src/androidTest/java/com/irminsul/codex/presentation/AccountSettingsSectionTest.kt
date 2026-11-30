package com.irminsul.codex.presentation

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AccountSettingsSectionTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun selectedThemeModeIsReflectedInFilterChipState() {
        composeRule.setContent {
            MaterialTheme {
                AccountSettingsSection(
                    themeMode = ThemeMode.DARK,
                    onThemeModeChange = {},
                    uid = "",
                    cookie = "",
                    showCredentials = false,
                    onClearSavedCredentials = {},
                    onManageAccount = {},
                    onHideAccountCredentials = {}
                )
            }
        }

        composeRule.onNodeWithText("Dark").assertIsSelected()
        composeRule.onNodeWithText("System").assertIsNotSelected()
        composeRule.onNodeWithText("Light").assertIsNotSelected()
    }

    @Test
    fun selectingEachThemeModeInvokesMatchingCallback() {
        var selectedMode: ThemeMode? = null

        composeRule.setContent {
            MaterialTheme {
                AccountSettingsSection(
                    themeMode = ThemeMode.SYSTEM,
                    onThemeModeChange = { selectedMode = it },
                    uid = "",
                    cookie = "",
                    showCredentials = false,
                    onClearSavedCredentials = {},
                    onManageAccount = {},
                    onHideAccountCredentials = {}
                )
            }
        }

        listOf(
            "Light" to ThemeMode.LIGHT,
            "Dark" to ThemeMode.DARK,
            "System" to ThemeMode.SYSTEM
        ).forEach { (label, expected) ->
            composeRule.onNodeWithText(label).performClick()
            composeRule.runOnIdle { assertEquals(expected, selectedMode) }
        }
    }
}
