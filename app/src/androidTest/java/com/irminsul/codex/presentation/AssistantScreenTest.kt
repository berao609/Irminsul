package com.irminsul.codex.presentation

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasToggleableState
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNode
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.waitUntil
import androidx.compose.ui.state.ToggleableState
import com.irminsul.codex.domain.assistant.AssistantConversationMessage
import com.irminsul.codex.domain.assistant.AssistantConversationService
import com.irminsul.codex.domain.assistant.AssistantTransportFinishReason
import com.irminsul.codex.domain.assistant.AssistantTransportResponse
import com.irminsul.codex.domain.assistant.AssistantTransportResult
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

        composeRule.setContent {
            MaterialTheme {
                AssistantScreen(viewModel)
            }
        }

        composeRule.onNodeWithText("Start a conversation").assertExists()
        composeRule.onNodeWithText("Your messages stay in this screen's memory for now. Conversation history is not yet saved.")
            .assertExists()
        composeRule.onNode(hasToggleableState(ToggleableState.Off)).performClick()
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
        composeRule.onNodeWithText("A grounded answer.").assertExists()
    }

    private class FakeConversationService : AssistantConversationService {
        var includeRelevantLocalMemory = false

        override suspend fun send(
            messages: List<AssistantConversationMessage>,
            includeRelevantLocalMemory: Boolean
        ): AssistantTransportResult {
            this.includeRelevantLocalMemory = includeRelevantLocalMemory
            return AssistantTransportResult.Success(
                AssistantTransportResponse(
                    AssistantConversationMessage.Assistant("A grounded answer."),
                    AssistantTransportFinishReason.COMPLETED
                )
            )
        }
    }
}
