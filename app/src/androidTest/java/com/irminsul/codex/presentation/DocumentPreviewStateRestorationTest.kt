package com.irminsul.codex.presentation

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test

class DocumentPreviewStateRestorationTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun restoresOpenDocumentAndExactCitedPassageIdentity() {
        val restorationTester = StateRestorationTester(composeRule)
        restorationTester.setContent {
            MaterialTheme {
                val state = rememberDocumentPreviewState()
                Column {
                    Button(onClick = {
                        state.previewDocumentId.value = "document-42"
                        state.highlightedPassageOrdinal.value = 7
                    }) {
                        Text("Open cited passage")
                    }
                    Text(
                        "document=${state.previewDocumentId.value};passage=${state.highlightedPassageOrdinal.value}"
                    )
                }
            }
        }

        composeRule.onNodeWithText("Open cited passage").performClick()
        composeRule.onNodeWithText("document=document-42;passage=7").assertExists()

        restorationTester.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithText("document=document-42;passage=7").assertExists()
    }

    @Test
    fun emptyPreviewRestoresAsEmptyRatherThanInventingASelection() {
        val restorationTester = StateRestorationTester(composeRule)
        restorationTester.setContent {
            MaterialTheme {
                val state = rememberDocumentPreviewState()
                Text(
                    "document=${state.previewDocumentId.value};passage=${state.highlightedPassageOrdinal.value}"
                )
            }
        }

        restorationTester.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithText("document=null;passage=null").assertExists()
    }
}
