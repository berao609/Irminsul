package com.irminsul.codex.presentation

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.irminsul.codex.domain.assistant.AssistantConversationMessage
import com.irminsul.codex.domain.assistant.AssistantConversationService
import com.irminsul.codex.domain.assistant.AssistantConversationResult
import com.irminsul.codex.presentation.viewmodel.AssistantChatViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AssistantScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun userCanSendTextAndOptIntoLocalMemoryForOneTurn() {
        val service = FakeConversationService()
        val viewModel = AssistantChatViewModel(service)
        viewModel.setIncludeRelevantLocalMemory(true)

        composeRule.setContent {
            MaterialTheme {
                AssistantScreen(viewModel)
            }
        }

        composeRule.onNodeWithText("Start a conversation").fetchSemanticsNode()
        composeRule.onNodeWithText(
            "Your messages stay in this screen's memory for now. Conversation history is not yet saved."
        ).fetchSemanticsNode()
        composeRule.onNode(hasSetTextAction()).performTextInput("What did I decide?")
        composeRule.onNodeWithText("Send").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            viewModel.uiState.value.messages.size == 2 && !viewModel.uiState.value.isSending
        }

        assertTrue(service.includeRelevantLocalMemory)
        assertEquals(
            listOf(
                AssistantConversationMessage.User("What did I decide?"),
                AssistantConversationMessage.Assistant("A grounded answer.")
            ),
            viewModel.uiState.value.messages
        )
        composeRule.onNodeWithText("A grounded answer.").fetchSemanticsNode()
        assertEquals(false, viewModel.uiState.value.includeRelevantLocalMemory)
    }

    @Test
    fun toolActivityHasDistinctPresentationInTheActiveConversation() {
        val service = object : AssistantConversationService {
            override suspend fun send(
                messages: List<AssistantConversationMessage>,
                includeRelevantLocalMemory: Boolean
            ) = AssistantConversationResult.Success(
                listOf(
                    AssistantConversationMessage.ToolActivity("memory.search · success: Found 2 matching records."),
                    AssistantConversationMessage.Assistant("The decision was to keep local-first storage.")
                )
            )
        }
        val viewModel = AssistantChatViewModel(service)

        composeRule.setContent {
            MaterialTheme {
                AssistantScreen(viewModel)
            }
        }

        composeRule.onNode(hasSetTextAction()).performTextInput("Find my decision")
        composeRule.onNodeWithText("Send").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            viewModel.uiState.value.messages.size == 3 && !viewModel.uiState.value.isSending
        }

        composeRule.onNodeWithText("Tool activity").fetchSemanticsNode()
        composeRule.onNodeWithText("memory.search · success: Found 2 matching records.").fetchSemanticsNode()
        composeRule.onNodeWithText("The decision was to keep local-first storage.").fetchSemanticsNode()
    }

    private class FakeConversationService : AssistantConversationService {
        var includeRelevantLocalMemory = false

        override suspend fun send(
            messages: List<AssistantConversationMessage>,
            includeRelevantLocalMemory: Boolean
        ): AssistantConversationResult {
            this.includeRelevantLocalMemory = includeRelevantLocalMemory
            return AssistantConversationResult.Success(
                listOf(AssistantConversationMessage.Assistant("A grounded answer."))
            )
        }
    }
}
