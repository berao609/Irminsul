package com.irminsul.codex.presentation

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.irminsul.codex.domain.assistant.SavedAnswerCitationReference
import com.irminsul.codex.domain.assistant.SavedAnswerCitationStatus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SavedAnswerCitationListTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun changedSourceCanOpenExactPassageButMissingSourceCannot() {
        var openedTarget: Pair<String, Int>? = null
        val citations = listOf(
            SavedAnswerCitationReference(
                documentId = "doc-changed",
                passageOrdinal = 2,
                documentTitle = "Changed source",
                status = SavedAnswerCitationStatus.SOURCE_REVISION_CHANGED_SINCE_SAVE,
                pageAtSave = 3,
                selectorAtSave = "page[3]/block[2]"
            ),
            SavedAnswerCitationReference(
                documentId = "doc-missing",
                passageOrdinal = 4,
                documentTitle = null,
                status = SavedAnswerCitationStatus.DOCUMENT_MISSING
            ),
            SavedAnswerCitationReference(
                documentId = "doc-unavailable",
                passageOrdinal = 5,
                documentTitle = "Unavailable source",
                status = SavedAnswerCitationStatus.LOOKUP_UNAVAILABLE
            )
        )

        composeRule.setContent {
            MaterialTheme {
                SavedAnswerCitationList(
                    citations = citations,
                    isEditing = false,
                    isMutating = false,
                    onOpenLibrarySource = { id, ordinal -> openedTarget = id to ordinal }
                )
            }
        }

        composeRule.onNodeWithText("Saved source location: page 3 · page[3]/block[2]").assertExists()
        composeRule.onNodeWithText(
            "The source changed after this note was saved. The exact cited passage still exists, but the saved snapshot no longer matches the current source."
        ).assertExists()
        composeRule.onNodeWithText("Original Library document is missing. This reference is stale.")
            .assertExists()
        composeRule.onNodeWithText("Could not check this reference. It is not being treated as valid.")
            .assertExists()
        assertEquals(1, composeRule.onAllNodesWithText("Open current source passage").fetchSemanticsNodes().size)
        composeRule.onNodeWithText("Open current source passage").performClick()

        assertEquals("doc-changed" to 2, openedTarget)
    }

    @Test
    fun editingDisablesSourceNavigationWithoutHidingCitationStatus() {
        composeRule.setContent {
            MaterialTheme {
                SavedAnswerCitationList(
                    citations = listOf(
                        SavedAnswerCitationReference(
                            documentId = "doc-1",
                            passageOrdinal = 0,
                            documentTitle = "Source",
                            status = SavedAnswerCitationStatus.SOURCE_REVISION_MATCHES_SAVE_SNAPSHOT
                        )
                    ),
                    isEditing = true,
                    isMutating = false,
                    onOpenLibrarySource = { _, _ -> }
                )
            }
        }

        composeRule.onNodeWithText(
            "The current source revision matches the snapshot taken when this note was saved. This does not prove which revision the provider saw when it generated the answer."
        ).assertExists()
        composeRule.onNodeWithText("Open current source passage").assertIsNotEnabled()
    }

    @Test
    fun emptyCitationListExplainsThatNoVerifiedDocumentCitationWasFound() {
        composeRule.setContent {
            MaterialTheme {
                SavedAnswerCitationList(
                    citations = emptyList(),
                    isEditing = false,
                    isMutating = false,
                    onOpenLibrarySource = { _, _ -> }
                )
            }
        }

        composeRule.onNodeWithText(
            "No recognized verified-document citations are available in this note."
        ).assertExists()
        composeRule.onNodeWithText("Open current source passage").assertDoesNotExist()
    }
}
