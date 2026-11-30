package com.irminsul.codex.presentation

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assert
import org.junit.Rule
import org.junit.Test
import com.irminsul.codex.domain.model.DataValue
import com.irminsul.codex.domain.model.StructuredData
import com.irminsul.codex.domain.model.StygianOnslaughtSnapshot

class ChronicleSectionsTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun spiralAbyssCycleSelectorSwitchesCurrentAndPrevious() {
        composeRule.setContent {
            MaterialTheme {
                ChronicleSpiralAbyssSection(
                    current = DataValue.Missing,
                    previous = DataValue.Missing,
                    roster = emptyList()
                )
            }
        }

        composeRule.onNodeWithText("Current Cycle").assertIsSelected()
        composeRule.onNodeWithText("Not included in this account export.").assertIsDisplayed()

        composeRule.onNodeWithText("Previous Cycle").performClick().assertIsSelected()
        composeRule.onNodeWithText("Current Cycle").assert {
            androidx.compose.ui.test.assertIsNotSelected()
        }
        composeRule.onNodeWithText("Not included in this account export.").assertIsDisplayed()
    }

    @Test
    fun theaterSectionShowsMissingExportState() {
        composeRule.setContent {
            MaterialTheme {
                ChronicleRecordSection(
                    title = "Imaginarium Theater",
                    value = DataValue.Missing,
                    mode = ChronicleRecordMode.IMAGINARIUM_THEATER
                )
            }
        }

        composeRule.onNodeWithText("Current Cycle").assertIsDisplayed()
        composeRule.onNodeWithText("Not included in this account export.").assertIsDisplayed()
    }

    @Test
    fun stygianOnslaughtShowsFailureReason() {
        composeRule.setContent {
            MaterialTheme {
                ChronicleStygianOnslaughtSection(
                    value = DataValue.Failed("Stygian data failed for test")
                )
            }
        }

        composeRule.onNodeWithText("Stygian Onslaught").assertIsDisplayed()
        composeRule.onNodeWithText("Stygian data failed for test").assertIsDisplayed()
    }
}
