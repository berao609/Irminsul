package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.model.StructuredData
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantAgentAuthorizationBoundaryTest {
    @Test
    fun authorizationIsRecheckedBeforeEachToolExecution() = runTest {
        var authorizationChecks = 0
        var executions = 0
        val authorizer = AssistantExecutionAuthorizer {
            authorizationChecks++
            if (authorizationChecks == 2) {
                AssistantExecutionAuthorization.Blocked(AssistantExecutionBlockReason.CONSENT_REQUIRED)
            } else {
                AssistantExecutionAuthorization.Allowed
            }
        }
        val transport = TwoResponseTransport()
        val dispatcher = dispatcher { executions++ }
        val result = AssistantAgentOrchestrator(transport, dispatcher, authorizer)
            .run(AssistantAgentRequest("Run the action.", actionPolicy = AssistantToolExecutionPolicy(true)))

        assertTrue(result is AssistantAgentOutcome.Blocked)
        assertEquals(2, authorizationChecks)
        assertEquals(0, executions)
    }

    @Test
    fun authorizationIsRecheckedAfterConfirmationBeforeExecution() = runTest {
        var authorizationChecks = 0
        var executions = 0
        val authorizer = AssistantExecutionAuthorizer {
            authorizationChecks++
            if (authorizationChecks == 3) {
                AssistantExecutionAuthorization.Blocked(AssistantExecutionBlockReason.CONSENT_REQUIRED)
            } else {
                AssistantExecutionAuthorization.Allowed
            }
        }
        val dispatcher = dispatcher { executions++ }
        val result = AssistantAgentOrchestrator(TwoResponseTransport(true), dispatcher, authorizer)
            .run(
                AssistantAgentRequest("Run the action.", actionPolicy = AssistantToolExecutionPolicy(true))
            ) { call, _ -> AssistantToolConfirmation.Approved(call.callId, call.arguments) }

        assertTrue(result is AssistantAgentOutcome.Blocked)
        assertEquals(3, authorizationChecks)
        assertEquals(0, executions)
    }

    private fun dispatcher(onExecute: () -> Unit): AssistantToolDispatcher {
        val definition = AssistantToolDefinition(
            id = "test.action",
            description = "A test action.",
            parameters = emptyList(),
            risk = AssistantToolRisk.PERSISTENT
        )
        val handler = object : AssistantToolHandler {
            override fun validateCurrentState(arguments: StructuredData.ObjectValue) =
                AssistantToolStateValidation.Valid

            override fun execute(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome {
                onExecute()
                return AssistantToolExecutionOutcome.Success("Done.")
            }
        }
        return AssistantToolDispatcher(
            AssistantToolRegistry(listOf(AssistantToolRegistration(definition, handler)))
        )
    }

    private class TwoResponseTransport(
        private val persistent: Boolean = false
    ) : AssistantTransport {
        private var index = 0
        override suspend fun send(request: AssistantTransportRequest): AssistantTransportResult {
            index++
            val message = if (index == 1) {
                AssistantConversationMessage.Assistant(
                    toolCalls = listOf(
                        AssistantToolCall("call-1", "test.action", StructuredData.ObjectValue(emptyMap()))
                    )
                )
            } else {
                AssistantConversationMessage.Assistant(text = "Done.")
            }
            val reason = if (index == 1) {
                AssistantTransportFinishReason.TOOL_CALLS
            } else {
                AssistantTransportFinishReason.COMPLETED
            }
            return AssistantTransportResult.Success(AssistantTransportResponse(message, reason))
        }
    }
}
