package com.irminsul.codex.domain.assistant

/**
 * One user invocation. The caller supplies a freshly compiled context and an explicit
 * action policy; this class does not capture UI or account state itself.
 */
data class AssistantAgentRequest(
    val userMessage: String,
    val history: List<AssistantConversationMessage> = emptyList(),
    val context: AssistantContextEnvelope? = null,
    val actionPolicy: AssistantToolExecutionPolicy = AssistantToolExecutionPolicy(
        canExecuteActions = false
    ),
    val maxToolCalls: Int = AssistantTransportRequest.DEFAULT_MAX_TOOL_CALLS
) {
    init {
        require(userMessage.isNotBlank()) { "User message must not be blank." }
        require(history.size < AssistantTransportRequest.MAX_MESSAGES) {
            "Conversation history leaves no room for the current user message."
        }
        require(maxToolCalls in 1..AssistantTransportRequest.MAX_MAX_TOOL_CALLS) {
            "Tool call limit is outside the supported range."
        }
    }
}

/** Result of one bounded agent invocation. Conversation history is retained for UI rendering. */
sealed interface AssistantAgentOutcome {
    val conversation: List<AssistantConversationMessage>
    val executedToolCalls: Int

    data class Blocked(
        val reason: AssistantExecutionBlockReason,
        override val conversation: List<AssistantConversationMessage>,
        override val executedToolCalls: Int = 0
    ) : AssistantAgentOutcome

    data class Completed(
        val response: AssistantTransportResponse,
        override val conversation: List<AssistantConversationMessage>,
        override val executedToolCalls: Int
    ) : AssistantAgentOutcome

    data class ToolCallLimitReached(
        override val conversation: List<AssistantConversationMessage>,
        override val executedToolCalls: Int
    ) : AssistantAgentOutcome

    data class TransportFailed(
        val failure: AssistantTransportFailure,
        override val conversation: List<AssistantConversationMessage>,
        override val executedToolCalls: Int
    ) : AssistantAgentOutcome

    data class ProtocolFailed(
        val message: String,
        override val conversation: List<AssistantConversationMessage>,
        override val executedToolCalls: Int
    ) : AssistantAgentOutcome
}

/**
 * Provider-neutral tool-calling loop. The provider can propose only registered tools.
 * Every proposal passes through AssistantToolDispatcher, and every outcome is returned
 * to the provider as a correlated tool result. Authorization is rechecked at each
 * execution boundary, including after any user confirmation delay.
 */
class AssistantAgentOrchestrator(
    private val transport: AssistantTransport,
    private val dispatcher: AssistantToolDispatcher,
    private val authorizer: AssistantExecutionAuthorizer
) {
    suspend fun run(
        request: AssistantAgentRequest,
        confirmationProvider: suspend (
            call: AssistantToolCall,
            preview: AssistantToolDispatchResult
        ) -> AssistantToolConfirmation = { _, _ -> AssistantToolConfirmation.NotProvided },
        onTextDelta: (String) -> Unit = {}
    ): AssistantAgentOutcome {
        val conversation = request.history.toMutableList().apply {
            add(AssistantConversationMessage.User(request.userMessage))
        }
        var executedToolCalls = 0
        val definitions = dispatcher.definitions()

        while (true) {
            val requestAuthorization = authorizer.authorize()
            if (requestAuthorization is AssistantExecutionAuthorization.Blocked) {
                return AssistantAgentOutcome.Blocked(
                    requestAuthorization.reason,
                    conversation.toList(),
                    executedToolCalls
                )
            }
            val remainingCalls = request.maxToolCalls - executedToolCalls
            val transportResult = transport.sendStreaming(
                AssistantTransportRequest(
                    messages = conversation.toList(),
                    context = request.context,
                    tools = definitions,
                    maxToolCalls = remainingCalls
                ),
                onTextDelta
            )

            when (transportResult) {
                is AssistantTransportResult.Failure -> {
                    return AssistantAgentOutcome.TransportFailed(
                        failure = transportResult.failure,
                        conversation = conversation.toList(),
                        executedToolCalls = executedToolCalls
                    )
                }

                is AssistantTransportResult.Success -> {
                    val response = transportResult.response
                    val assistantMessage = response.assistantMessage
                    val toolCalls = assistantMessage.toolCalls
                    conversation += assistantMessage

                    if (toolCalls.isEmpty()) {
                        if (response.finishReason == AssistantTransportFinishReason.TOOL_CALLS) {
                            return protocolFailure(
                                "The provider reported tool calls but returned no tool-call payload.",
                                conversation,
                                executedToolCalls
                            )
                        }
                        return AssistantAgentOutcome.Completed(
                            response = response,
                            conversation = conversation.toList(),
                            executedToolCalls = executedToolCalls
                        )
                    }

                    if (response.finishReason != AssistantTransportFinishReason.TOOL_CALLS) {
                        return protocolFailure(
                            "The provider returned tool calls with an incompatible finish reason.",
                            conversation,
                            executedToolCalls
                        )
                    }

                    for (call in toolCalls) {
                        if (executedToolCalls >= request.maxToolCalls) {
                            return AssistantAgentOutcome.ToolCallLimitReached(
                                conversation = conversation.toList(),
                                executedToolCalls = executedToolCalls
                            )
                        }

                        val previewAuthorization = authorizer.authorize()
                        if (previewAuthorization is AssistantExecutionAuthorization.Blocked) {
                            return AssistantAgentOutcome.Blocked(
                                previewAuthorization.reason,
                                conversation.toList(),
                                executedToolCalls
                            )
                        }

                        val initialResult = dispatcher.dispatchAsync(
                            call = call,
                            policy = request.actionPolicy
                        )
                        val finalResult = if (
                            initialResult.status == AssistantToolDispatchStatus.CONFIRMATION_REQUIRED
                        ) {
                            val confirmation = confirmationProvider(call, initialResult)
                            val executionAuthorization = authorizer.authorize()
                            if (executionAuthorization is AssistantExecutionAuthorization.Blocked) {
                                return AssistantAgentOutcome.Blocked(
                                    executionAuthorization.reason,
                                    conversation.toList(),
                                    executedToolCalls
                                )
                            }
                            dispatcher.dispatchAsync(
                                call = call,
                                policy = request.actionPolicy,
                                confirmation = confirmation
                            )
                        } else {
                            initialResult
                        }

                        conversation += AssistantConversationMessage.ToolResult(
                            callId = call.callId,
                            toolId = call.toolId,
                            outcome = finalResult
                        )
                        executedToolCalls++
                    }
                }
            }
        }
    }

    private fun protocolFailure(
        message: String,
        conversation: List<AssistantConversationMessage>,
        executedToolCalls: Int
    ) = AssistantAgentOutcome.ProtocolFailed(
        message = message,
        conversation = conversation.toList(),
        executedToolCalls = executedToolCalls
    )
}
