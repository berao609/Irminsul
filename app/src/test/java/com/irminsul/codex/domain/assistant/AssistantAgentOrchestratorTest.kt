package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.model.StructuredData
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantAgentOrchestratorTest {
    @Test
    fun executesRegisteredToolReturnsResultAndRequestsFinalAnswer() = runTest {
        val call = toolCall("call-1")
        val transport = FakeTransport(
            success(
                AssistantConversationMessage.Assistant(toolCalls = listOf(call)),
                AssistantTransportFinishReason.TOOL_CALLS
            ),
            success(
                AssistantConversationMessage.Assistant(text = "The project workspace is ready."),
                AssistantTransportFinishReason.COMPLETED
            )
        )
        var executions = 0
        val orchestrator = orchestrator(transport) {
            executions++
            AssistantToolExecutionOutcome.Success("Selection updated.")
        }

        val result = orchestrator.run(
            AssistantAgentRequest(
                userMessage = "Select this item.",
                actionPolicy = AssistantToolExecutionPolicy(canExecuteActions = true),
                maxToolCalls = 2
            )
        )

        assertTrue(result is AssistantAgentOutcome.Completed)
        assertEquals(1, executions)
        assertEquals(1, result.executedToolCalls)
        assertEquals(2, transport.requests.size)
        assertEquals(3, transport.requests[1].messages.size)
        assertTrue(transport.requests[1].messages.last() is AssistantConversationMessage.ToolResult)
        assertEquals(1, transport.requests[1].maxToolCalls)
    }

    @Test
    fun finalAnswerCanBeRequestedAfterTheToolCallLimitIsReached() = runTest {
        val firstCall = toolCall("call-1")
        val transport = FakeTransport(
            success(
                AssistantConversationMessage.Assistant(toolCalls = listOf(firstCall)),
                AssistantTransportFinishReason.TOOL_CALLS
            ),
            success(
                AssistantConversationMessage.Assistant(text = "The action is complete."),
                AssistantTransportFinishReason.COMPLETED
            )
        )
        val result = orchestrator(transport).run(
            AssistantAgentRequest(
                userMessage = "Run one action.",
                actionPolicy = AssistantToolExecutionPolicy(canExecuteActions = true),
                maxToolCalls = 1
            )
        )

        assertTrue(result is AssistantAgentOutcome.Completed)
        assertEquals(1, result.executedToolCalls)
        assertEquals(0, transport.requests.last().maxToolCalls)
    }

    @Test
    fun refusesAdditionalToolCallsAfterLimitWithoutDispatchingThem() = runTest {
        val transport = FakeTransport(
            success(
                AssistantConversationMessage.Assistant(toolCalls = listOf(toolCall("call-1"))),
                AssistantTransportFinishReason.TOOL_CALLS
            ),
            success(
                AssistantConversationMessage.Assistant(toolCalls = listOf(toolCall("call-2"))),
                AssistantTransportFinishReason.TOOL_CALLS
            )
        )
        var executions = 0
        val result = orchestrator(transport) {
            executions++
            AssistantToolExecutionOutcome.Success("done")
        }.run(
            AssistantAgentRequest(
                userMessage = "Do at most one action.",
                actionPolicy = AssistantToolExecutionPolicy(canExecuteActions = true),
                maxToolCalls = 1
            )
        )

        assertTrue(result is AssistantAgentOutcome.ToolCallLimitReached)
        assertEquals(1, executions)
        assertEquals(1, result.executedToolCalls)
        assertEquals(2, transport.requests.size)
    }

    @Test
    fun actionPermissionIsEnforcedAndFailureIsReturnedToProvider() = runTest {
        val transport = FakeTransport(
            success(
                AssistantConversationMessage.Assistant(toolCalls = listOf(toolCall("call-1"))),
                AssistantTransportFinishReason.TOOL_CALLS
            ),
            success(
                AssistantConversationMessage.Assistant(text = "The action was not permitted."),
                AssistantTransportFinishReason.COMPLETED
            )
        )
        var executions = 0
        val result = orchestrator(transport) {
            executions++
            AssistantToolExecutionOutcome.Success("unexpected")
        }.run(
            AssistantAgentRequest(
                userMessage = "Try the action.",
                actionPolicy = AssistantToolExecutionPolicy(canExecuteActions = false)
            )
        )

        assertTrue(result is AssistantAgentOutcome.Completed)
        assertEquals(0, executions)
        val toolResult = transport.requests[1].messages.last() as AssistantConversationMessage.ToolResult
        assertEquals(AssistantToolDispatchStatus.PERMISSION_DENIED, toolResult.outcome.status)
    }

    @Test
    fun transportFailureStopsTheLoopWithoutDispatching() = runTest {
        val transport = FakeTransport(
            AssistantTransportResult.Failure(
                AssistantTransportFailure(
                    AssistantTransportFailureKind.NETWORK,
                    "Network unavailable."
                )
            )
        )
        val result = orchestrator(transport).run(AssistantAgentRequest("Hello"))

        assertTrue(result is AssistantAgentOutcome.TransportFailed)
        assertEquals(0, result.executedToolCalls)
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun incompatibleFinishReasonForToolCallsIsRejected() = runTest {
        val transport = FakeTransport(
            success(
                AssistantConversationMessage.Assistant(toolCalls = listOf(toolCall("call-1"))),
                AssistantTransportFinishReason.COMPLETED
            )
        )
        val result = orchestrator(transport).run(AssistantAgentRequest("Hello"))

        assertTrue(result is AssistantAgentOutcome.ProtocolFailed)
        assertEquals(0, result.executedToolCalls)
    }

    @Test
    fun emptyToolCallPayloadWithToolCallFinishReasonIsRejected() = runTest {
        val transport = FakeTransport(
            success(
                AssistantConversationMessage.Assistant(text = "No call payload."),
                AssistantTransportFinishReason.TOOL_CALLS
            )
        )
        val result = orchestrator(transport).run(AssistantAgentRequest("Hello"))

        assertTrue(result is AssistantAgentOutcome.ProtocolFailed)
    }

    @Test
    fun confirmationRequiredUsesProvidedConfirmationAndRevalidates() = runTest {
        val transport = FakeTransport(
            success(
                AssistantConversationMessage.Assistant(toolCalls = listOf(toolCall("call-1"))),
                AssistantTransportFinishReason.TOOL_CALLS
            ),
            success(
                AssistantConversationMessage.Assistant(text = "Saved."),
                AssistantTransportFinishReason.COMPLETED
            )
        )
        var validations = 0
        var executions = 0
        val dispatcher = AssistantToolDispatcher(
            AssistantToolRegistry(
                listOf(
                    AssistantToolRegistration(
                        definition = toolDefinition(AssistantToolRisk.PERSISTENT),
                        handler = object : AssistantToolHandler {
                            override fun validateCurrentState(
                                arguments: StructuredData.ObjectValue
                            ): AssistantToolStateValidation {
                                validations++
                                return AssistantToolStateValidation.Valid
                            }

                            override fun confirmationSummary(
                                arguments: StructuredData.ObjectValue
                            ) = "Save this setting."

                            override fun execute(
                                arguments: StructuredData.ObjectValue
                            ): AssistantToolExecutionOutcome {
                                executions++
                                return AssistantToolExecutionOutcome.Success("Saved.")
                            }
                        }
                    )
                )
            )
        )
        val result = AssistantAgentOrchestrator(transport, dispatcher, allowedAuthorizer()).run(
            AssistantAgentRequest(
                userMessage = "Save this setting.",
                actionPolicy = AssistantToolExecutionPolicy(canExecuteActions = true)
            )
        ) { call, preview ->
            assertEquals(AssistantToolDispatchStatus.CONFIRMATION_REQUIRED, preview.status)
            AssistantToolConfirmation.Approved(call.callId, call.arguments)
        }

        assertTrue(result is AssistantAgentOutcome.Completed)
        assertEquals(3, validations)
        assertEquals(1, executions)
    }

    @Test
    fun missingConfirmationProviderFailsClosedWithoutExecutingConsequentialTool() = runTest {
        val call = toolCall("call-no-approval")
        val transport = FakeTransport(
            success(
                AssistantConversationMessage.Assistant(toolCalls = listOf(call)),
                AssistantTransportFinishReason.TOOL_CALLS
            ),
            success(
                AssistantConversationMessage.Assistant(text = "The action was not approved."),
                AssistantTransportFinishReason.COMPLETED
            )
        )
        var executions = 0
        val dispatcher = AssistantToolDispatcher(
            AssistantToolRegistry(
                listOf(
                    AssistantToolRegistration(
                        toolDefinition(AssistantToolRisk.DESTRUCTIVE),
                        object : AssistantToolHandler {
                            override fun validateCurrentState(arguments: StructuredData.ObjectValue) =
                                AssistantToolStateValidation.Valid
                            override fun confirmationSummary(arguments: StructuredData.ObjectValue) =
                                "Delete the selected record."
                            override fun execute(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome {
                                executions++
                                return AssistantToolExecutionOutcome.Success("deleted")
                            }
                        }
                    )
                )
            )
        )

        val result = AssistantAgentOrchestrator(transport, dispatcher, allowedAuthorizer())
            .run(
                AssistantAgentRequest(
                    userMessage = "Delete the record.",
                    actionPolicy = AssistantToolExecutionPolicy(canExecuteActions = true)
                )
            )

        assertTrue(result is AssistantAgentOutcome.Completed)
        assertEquals(0, executions)
        val toolResult = transport.requests[1].messages.last() as AssistantConversationMessage.ToolResult
        assertEquals(AssistantToolDispatchStatus.CONFIRMATION_REQUIRED, toolResult.outcome.status)
    }

    @Test
    fun authorizationIsRecheckedAfterApprovalAndCanStillBlockExecution() = runTest {
        val call = toolCall("call-revoked")
        val transport = FakeTransport(
            success(
                AssistantConversationMessage.Assistant(toolCalls = listOf(call)),
                AssistantTransportFinishReason.TOOL_CALLS
            )
        )
        var authorizationChecks = 0
        var executions = 0
        val authorizer = AssistantExecutionAuthorizer {
            authorizationChecks++
            if (authorizationChecks <= 2) {
                AssistantExecutionAuthorization.Allowed
            } else {
                AssistantExecutionAuthorization.Blocked(AssistantExecutionBlockReason.CONSENT_REQUIRED)
            }
        }
        val dispatcher = AssistantToolDispatcher(
            AssistantToolRegistry(
                listOf(
                    AssistantToolRegistration(
                        toolDefinition(AssistantToolRisk.CONSEQUENTIAL),
                        object : AssistantToolHandler {
                            override fun validateCurrentState(arguments: StructuredData.ObjectValue) =
                                AssistantToolStateValidation.Valid
                            override fun confirmationSummary(arguments: StructuredData.ObjectValue) =
                                "Publish the selected update."
                            override fun execute(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome {
                                executions++
                                return AssistantToolExecutionOutcome.Success("published")
                            }
                        }
                    )
                )
            )
        )

        val result = AssistantAgentOrchestrator(transport, dispatcher, authorizer).run(
            AssistantAgentRequest(
                userMessage = "Publish the update.",
                actionPolicy = AssistantToolExecutionPolicy(canExecuteActions = true)
            )
        ) { approvedCall, preview ->
            assertEquals(AssistantToolDispatchStatus.CONFIRMATION_REQUIRED, preview.status)
            AssistantToolConfirmation.Approved(approvedCall.callId, approvedCall.arguments)
        }

        assertTrue(result is AssistantAgentOutcome.Blocked)
        assertEquals(AssistantExecutionBlockReason.CONSENT_REQUIRED, (result as AssistantAgentOutcome.Blocked).reason)
        assertEquals(3, authorizationChecks)
        assertEquals(0, executions)
    }

    @Test
    fun transportCancellationPropagates() = runTest {
        val transport = object : AssistantTransport {
            override suspend fun send(request: AssistantTransportRequest): AssistantTransportResult {
                throw java.util.concurrent.CancellationException("cancel")
            }
        }
        val dispatcher = AssistantToolDispatcher(AssistantToolRegistry(emptyList()))
        var propagated = false
        try {
            AssistantAgentOrchestrator(transport, dispatcher, allowedAuthorizer()).run(AssistantAgentRequest("Hello"))
        } catch (_: java.util.concurrent.CancellationException) {
            propagated = true
        }

        assertTrue(propagated)
    }

    @Test
    fun preservesPriorConversationMessagesWhenRunningTools() = runTest {
        val history = listOf(
            AssistantConversationMessage.User("Earlier question"),
            AssistantConversationMessage.Assistant("Earlier answer")
        )
        val transport = FakeTransport(
            success(
                AssistantConversationMessage.Assistant(text = "Current answer."),
                AssistantTransportFinishReason.COMPLETED
            )
        )

        val result = orchestrator(transport).run(
            AssistantAgentRequest(
                userMessage = "Follow-up question",
                history = history
            )
        )

        assertTrue(result is AssistantAgentOutcome.Completed)
        assertEquals(history + AssistantConversationMessage.User("Follow-up question"), transport.requests.single().messages)
    }
    @Test
    fun requestRejectsInvalidToolCallLimit() {
        expectIllegalArgument {
            AssistantAgentRequest("Hello", maxToolCalls = 0)
        }
    }

    private class FakeTransport(
        vararg responses: AssistantTransportResult
    ) : AssistantTransport {
        private val pending = ArrayDeque(responses.toList())
        val requests = mutableListOf<AssistantTransportRequest>()

        override suspend fun send(request: AssistantTransportRequest): AssistantTransportResult {
            requests += request
            return pending.removeFirst()
        }
    }

    private fun orchestrator(
        transport: FakeTransport,
        execute: () -> AssistantToolExecutionOutcome = {
            AssistantToolExecutionOutcome.Success("done")
        }
    ): AssistantAgentOrchestrator {
        val definition = toolDefinition()
        val handler = object : AssistantToolHandler {
            override fun validateCurrentState(
                arguments: StructuredData.ObjectValue
            ) = AssistantToolStateValidation.Valid

            override fun execute(
                arguments: StructuredData.ObjectValue
            ): AssistantToolExecutionOutcome = execute()
        }
        return AssistantAgentOrchestrator(
            transport,
            AssistantToolDispatcher(
                AssistantToolRegistry(listOf(AssistantToolRegistration(definition, handler)))
            ),
            allowedAuthorizer()
        )
    }

    private fun allowedAuthorizer() = AssistantExecutionAuthorizer {
        AssistantExecutionAuthorization.Allowed
    }

    @Test
    fun blocksProviderAndToolExecutionWhenConsentIsMissing() = runTest {
        val transport = FakeTransport(
            success(
                AssistantConversationMessage.Assistant(toolCalls = listOf(toolCall("call-blocked"))),
                AssistantTransportFinishReason.TOOL_CALLS
            )
        )
        var executions = 0
        val dispatcher = AssistantToolDispatcher(
            AssistantToolRegistry(
                listOf(AssistantToolRegistration(
                    toolDefinition(),
                    object : AssistantToolHandler {
                        override fun validateCurrentState(arguments: StructuredData.ObjectValue) =
                            AssistantToolStateValidation.Valid
                        override fun execute(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome {
                            executions++
                            return AssistantToolExecutionOutcome.Success("unexpected")
                        }
                    }
                ))
            )
        )
        val authorizer = AssistantExecutionAuthorizer {
            AssistantExecutionAuthorization.Blocked(AssistantExecutionBlockReason.CONSENT_REQUIRED)
        }
        val result = AssistantAgentOrchestrator(transport, dispatcher, authorizer)
            .run(AssistantAgentRequest("Do not send without consent."))

        assertTrue(result is AssistantAgentOutcome.Blocked)
        assertEquals(AssistantExecutionBlockReason.CONSENT_REQUIRED, (result as AssistantAgentOutcome.Blocked).reason)
        assertEquals(0, transport.requests.size)
        assertEquals(0, executions)
    }

    private fun toolDefinition(risk: AssistantToolRisk = AssistantToolRisk.REVERSIBLE) =
        AssistantToolDefinition(
            id = "test.select",
            description = "Select a supported item.",
            parameters = emptyList(),
            risk = risk
        )

    private fun toolCall(id: String) =
        AssistantToolCall(id, "test.select", StructuredData.ObjectValue(emptyMap()))

    private fun success(
        message: AssistantConversationMessage.Assistant,
        finishReason: AssistantTransportFinishReason
    ) = AssistantTransportResult.Success(AssistantTransportResponse(message, finishReason))

    private fun expectIllegalArgument(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected IllegalArgumentException.")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }
}
