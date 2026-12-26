package com.irminsul.codex.presentation

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.irminsul.codex.domain.assistant.AssistantConversationMessage
import com.irminsul.codex.domain.assistant.AssistantConversationService
import com.irminsul.codex.domain.assistant.AssistantConversationResult
import com.irminsul.codex.domain.assistant.AssistantToolCall
import com.irminsul.codex.domain.assistant.AssistantToolConfirmation
import com.irminsul.codex.domain.assistant.AssistantToolDispatchResult
import com.irminsul.codex.domain.assistant.AssistantToolDispatchStatus
import com.irminsul.codex.domain.assistant.AssistantToolExecutionTrace
import com.irminsul.codex.domain.model.StructuredData
import com.irminsul.codex.presentation.viewmodel.AssistantChatViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant

class AssistantScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun mcpServerManagementHasDedicatedSettingsScreen() {
        val viewModel = AssistantChatViewModel(FakeConversationService())

        composeRule.setContent {
            MaterialTheme {
                AssistantMcpServersSettingsScreen(viewModel)
            }
        }

        composeRule.onNodeWithText("MCP servers").fetchSemanticsNode()
        composeRule.onNodeWithText("Manage remote MCP endpoints, network grants, and protected credentials. New servers remain disabled until you explicitly grant access. Each external tool call still requires its own confirmation.").fetchSemanticsNode()
        composeRule.onNodeWithText("Server ID").fetchSemanticsNode()
        composeRule.onNodeWithText("HTTPS endpoint").fetchSemanticsNode()
        composeRule.onNodeWithText("Add disabled server").fetchSemanticsNode()
    }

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

        composeRule.onNodeWithText("What can I help you with?").fetchSemanticsNode()
        composeRule.onNodeWithText(
            "Conversation history is not enabled. This chat stays in memory while the screen is open."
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
    fun retrievalPermissionsStayOutOfTheChatUntilContextIsOpened() {
        val viewModel = AssistantChatViewModel(FakeConversationService())
        composeRule.setContent {
            MaterialTheme {
                AssistantScreen(viewModel)
            }
        }

        composeRule.onNodeWithText("Context").fetchSemanticsNode()
        composeRule.onNodeWithText("Allow local memory access for this turn").assertDoesNotExist()
        composeRule.onNodeWithText("Context").performClick()
        composeRule.onNodeWithText("Turn context").fetchSemanticsNode()
        composeRule.onNodeWithText("Allow local memory access for this turn").fetchSemanticsNode()
        composeRule.onNodeWithText("Allow knowledge graph access for this turn").fetchSemanticsNode()
        composeRule.onNodeWithText("Done").performClick()
        composeRule.onNodeWithText("Allow local memory access for this turn").assertDoesNotExist()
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

        composeRule.onNodeWithTag("assistant-message-list")
            .performScrollToNode(hasText("Tool activity"))
        composeRule.onNodeWithText("Tool activity").fetchSemanticsNode()
        composeRule.onNodeWithTag("assistant-message-list")
            .performScrollToNode(hasText("memory.search · success: Found 2 matching records."))
        composeRule.onNodeWithText("memory.search · success: Found 2 matching records.").fetchSemanticsNode()
        composeRule.onNodeWithTag("assistant-message-list")
            .performScrollToNode(hasText("The decision was to keep local-first storage."))
        composeRule.onNodeWithText("The decision was to keep local-first storage.").fetchSemanticsNode()
    }

    @Test
    fun consequentialActionRequiresVisibleApprovalAndCanBeDenied() {
        val call = AssistantToolCall(
            callId = "delete-1",
            toolId = "memory.delete",
            arguments = StructuredData.ObjectValue(
                mapOf("recordId" to StructuredData.StringValue("record-1"))
            )
        )
        var capturedConfirmation: AssistantToolConfirmation? = null
        val service = object : AssistantConversationService {
            override suspend fun send(
                messages: List<AssistantConversationMessage>,
                includeRelevantLocalMemory: Boolean
            ) = AssistantConversationResult.Success(
                listOf(AssistantConversationMessage.Assistant("Unexpected fallback."))
            )

            override suspend fun sendWithConfirmation(
                messages: List<AssistantConversationMessage>,
                includeRelevantLocalMemory: Boolean,
                confirmationProvider: suspend (
                    call: AssistantToolCall,
                    preview: AssistantToolDispatchResult
                ) -> AssistantToolConfirmation
            ): AssistantConversationResult {
                capturedConfirmation = confirmationProvider(
                    call,
                    AssistantToolDispatchResult(
                        status = AssistantToolDispatchStatus.CONFIRMATION_REQUIRED,
                        message = "Review and confirm this action before it can run.",
                        trace = AssistantToolExecutionTrace(
                            callId = call.callId,
                            toolId = call.toolId,
                            status = AssistantToolDispatchStatus.CONFIRMATION_REQUIRED,
                            completedAt = Instant.parse("2026-12-07T00:00:00Z")
                        ),
                        confirmationSummary = "Permanently delete the selected memory record."
                    )
                )
                return AssistantConversationResult.Success(
                    listOf(AssistantConversationMessage.Assistant("The action was not approved."))
                )
            }
        }
        val viewModel = AssistantChatViewModel(service)

        composeRule.setContent {
            MaterialTheme {
                AssistantScreen(viewModel)
            }
        }

        composeRule.onNode(hasSetTextAction()).performTextInput("Delete this note")
        composeRule.onNodeWithText("Send").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            viewModel.uiState.value.pendingToolConfirmation != null
        }

        composeRule.onNodeWithText("Approve assistant action?").fetchSemanticsNode()
        composeRule.onNodeWithText("Permanently delete the selected memory record.").fetchSemanticsNode()
        composeRule.onNodeWithText("Deny").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            !viewModel.uiState.value.isSending && capturedConfirmation != null
        }
        assertEquals(
            AssistantToolConfirmation.Denied(call.callId, call.arguments),
            capturedConfirmation
        )
        composeRule.onNodeWithText("The action was not approved.").fetchSemanticsNode()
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
