package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.model.StructuredData
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantTransportContractTest {
    @Test
    fun userAndAssistantMessagesAcceptTextOrToolCalls() {
        val user = AssistantConversationMessage.User("Help me plan an upgrade.")
        val assistantText = AssistantConversationMessage.Assistant(text = "I can help.")
        val assistantCall = AssistantConversationMessage.Assistant(
            toolCalls = listOf(AssistantToolCall("call-1", "calculator.clear_selection", objectValue()))
        )

        assertEquals("Help me plan an upgrade.", user.text)
        assertEquals("I can help.", assistantText.text)
        assertEquals("call-1", assistantCall.toolCalls.single().callId)
    }

    @Test
    fun assistantMessageRejectsEmptyContent() {
        expectIllegalArgument { AssistantConversationMessage.Assistant() }
    }

    @Test
    fun assistantMessageRejectsDuplicateToolCallIds() {
        expectIllegalArgument {
            AssistantConversationMessage.Assistant(toolCalls = listOf(
                toolCall("same"),
                toolCall("same")
            ))
        }
    }

    @Test
    fun requestRejectsEmptyOrExcessiveMessageHistory() {
        expectIllegalArgument { AssistantTransportRequest(emptyList()) }
        expectIllegalArgument {
            AssistantTransportRequest(List(AssistantTransportRequest.MAX_MESSAGES + 1) {
                AssistantConversationMessage.User("message")
            })
        }
    }

    @Test
    fun requestRequiresUserOrToolResultAsLastMessage() {
        expectIllegalArgument {
            AssistantTransportRequest(listOf(AssistantConversationMessage.Assistant(text = "No continuation.")))
        }
    }

    @Test
    fun requestRejectsOutOfRangeToolCallLimit() {
        expectIllegalArgument {
            AssistantTransportRequest(
                messages = listOf(AssistantConversationMessage.User("test")),
                maxToolCalls = AssistantTransportRequest.MAX_MAX_TOOL_CALLS + 1
            )
        }
    }

    @Test
    fun requestRequiresToolsForContinuationToolCalls() {
        val toolCallMessage = AssistantConversationMessage.Assistant(
            toolCalls = listOf(toolCall("call-1"))
        )
        expectIllegalArgument {
            AssistantTransportRequest(
                messages = listOf(toolCallMessage, AssistantConversationMessage.User("Continue")),
                tools = emptyList()
            )
        }
        val definition = AssistantToolDefinition(
            id = "calculator.clear_selection",
            description = "Clear calculator selection.",
            parameters = emptyList(),
            risk = AssistantToolRisk.REVERSIBLE
        )
        AssistantTransportRequest(
            messages = listOf(toolCallMessage, AssistantConversationMessage.User("Continue")),
            tools = listOf(definition)
        )
        AssistantTransportRequest(
            messages = listOf(
                toolCallMessage,
                AssistantConversationMessage.ToolResult(
                    "call-1",
                    "calculator.clear_selection",
                    AssistantToolDispatchResult(
                        status = AssistantToolDispatchStatus.SUCCESS,
                        message = "Done",
                        trace = AssistantToolExecutionTrace(
                            callId = "call-1",
                            toolId = "calculator.clear_selection",
                            status = AssistantToolDispatchStatus.SUCCESS,
                            completedAt = Instant.parse("2026-12-01T12:00:00Z")
                        )
                    )
                )
            ),
            tools = listOf(definition),
            maxToolCalls = 0
        )
    }

    @Test
    fun responseRejectsErrorFinishReason() {
        expectIllegalArgument {
            AssistantTransportResponse(
                AssistantConversationMessage.Assistant(text = "failure"),
                AssistantTransportFinishReason.ERROR
            )
        }
    }

    @Test
    fun toolResultMustMatchCallIdentity() {
        val dispatch = AssistantToolDispatchResult(
            status = AssistantToolDispatchStatus.SUCCESS,
            message = "Done",
            trace = AssistantToolExecutionTrace(
                callId = "call-1",
                toolId = "calculator.clear_selection",
                status = AssistantToolDispatchStatus.SUCCESS,
                completedAt = Instant.parse("2026-12-01T12:00:00Z")
            ),
            output = null
        )
        val valid = AssistantConversationMessage.ToolResult("call-1", "calculator.clear_selection", dispatch)
        assertEquals("call-1", valid.callId)
        expectIllegalArgument {
            AssistantConversationMessage.ToolResult("call-2", "calculator.clear_selection", dispatch)
        }
    }

    @Test
    fun failureKindsAreProviderIndependentAndSafeMessageIsRequired() {
        val failure = AssistantTransportFailure(
            AssistantTransportFailureKind.NETWORK,
            "Network unavailable."
        )
        assertEquals(AssistantTransportFailureKind.NETWORK, failure.kind)
        assertTrue(failure.message.isNotBlank())
        expectIllegalArgument {
            AssistantTransportFailure(AssistantTransportFailureKind.TIMEOUT, " ")
        }
    }

    private fun toolCall(id: String) =
        AssistantToolCall(id, "calculator.clear_selection", objectValue())

    private fun objectValue() = StructuredData.ObjectValue(emptyMap())

    private fun expectIllegalArgument(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected IllegalArgumentException.")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }
}
