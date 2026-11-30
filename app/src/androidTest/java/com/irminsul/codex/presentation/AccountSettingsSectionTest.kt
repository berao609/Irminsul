package com.irminsul.codex.presentation

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToLog
import androidx.compose.ui.test.performClick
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
    }

    @Test
    fun selectingEachThemeModeUpdatesSelectionAndInvokesCallback() {
        val selectedMode = mutableStateOf(ThemeMode.SYSTEM)
        var callbackMode: ThemeMode? = null

        composeRule.setContent {
            MaterialTheme {
                AccountSettingsSection(
                    themeMode = selectedMode.value,
                    onThemeModeChange = {
                        callbackMode = it
                        selectedMode.value = it
                    },
                    uid = "",
                    cookie = "",
                    showCredentials = false,
                    onClearSavedCredentials = {},
                    onManageAccount = {},
                    onHideAccountCredentials = {}
                )
            }
        }

        composeRule.onRoot().printToLog("THEME_MERGED_SEMANTICS")
        composeRule.onRoot(useUnmergedTree = true).printToLog("THEME_UNMERGED_SEMANTICS")

        listOf(
            "Light" to ThemeMode.LIGHT,
            "Dark" to ThemeMode.DARK,
            "System" to ThemeMode.SYSTEM
        ).forEach { (label, expected) ->
            composeRule.onNodeWithText(label).performClick()
            composeRule.runOnIdle {
                assertEquals(expected, callbackMode)
                assertEquals(expected, selectedMode.value)
            }
            composeRule.onNodeWithText(label).assertIsSelected()
        }
    }
}
