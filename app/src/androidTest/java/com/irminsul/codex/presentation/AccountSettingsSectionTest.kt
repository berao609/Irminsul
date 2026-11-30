package com.irminsul.codex.presentation

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodes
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

        composeRule.onAllNodes(hasText("Dark", substring = false) and hasClickAction())[0].assertIsSelected()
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

        listOf(
            "Light" to ThemeMode.LIGHT,
            "Dark" to ThemeMode.DARK,
            "System" to ThemeMode.SYSTEM
        ).forEach { (label, expected) ->
            composeRule.onAllNodes(hasText(label, substring = false) and hasClickAction())[0].performClick()
            composeRule.runOnIdle {
                assertEquals(expected, callbackMode)
                assertEquals(expected, selectedMode.value)
            }
            composeRule.onAllNodes(hasText(label, substring = false) and hasClickAction())[0].assertIsSelected()
        }
    }
}
