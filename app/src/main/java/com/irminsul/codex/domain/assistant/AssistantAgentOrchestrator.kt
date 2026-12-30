package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.agent.AgentExecutionJournal
import com.irminsul.codex.domain.agent.AgentExecutionRetrySafety
import com.irminsul.codex.domain.agent.AgentExecutionStep
import com.irminsul.codex.domain.agent.AgentExecutionStepStatus
import com.irminsul.codex.domain.agent.AgentRunLease
import com.irminsul.codex.domain.agent.AgentRunStatus
import com.irminsul.codex.domain.agent.AgentRunOwnershipRepository
import com.irminsul.codex.domain.model.StructuredData
import java.time.Clock
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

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
    val maxToolCalls: Int = AssistantTransportRequest.DEFAULT_MAX_TOOL_CALLS,
    /** Existing QUEUED or RUNNING AgentRun to which tool checkpoints should be attached. */
    val executionRunId: String? = null,
    /** Optional lease claimed by the lifecycle owner before handing off this run. */
    val initialExecutionLease: AgentRunLease? = null,
    /** Lets the lifecycle owner finalize the run under the exact lease acquired here. */
    val onExecutionLeaseAcquired: ((AgentRunLease) -> Unit)? = null,
    /** Publishes the refreshed fencing token whenever the orchestrator renews its lease. */
    val onExecutionLeaseRenewed: ((AgentRunLease) -> Unit)? = null
) {
    init {
        require(userMessage.isNotBlank()) { "User message must not be blank." }
        require(history.size < AssistantTransportRequest.MAX_MESSAGES) {
            "Conversation history leaves no room for the current user message."
        }
        require(executionRunId == null || executionRunId.isNotBlank()) {
            "Execution run ID must not be blank."
        }
        require(initialExecutionLease == null || initialExecutionLease.runId == executionRunId) {
            "The initial execution lease must belong to the supplied run."
        }
        require(onExecutionLeaseRenewed == null || onExecutionLeaseAcquired != null) {
            "A renewed lease callback requires the initial lease callback."
        }
        require(maxToolCalls in 0..AssistantTransportRequest.MAX_MAX_TOOL_CALLS) {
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
    private val authorizer: AssistantExecutionAuthorizer,
    private val executionJournal: AgentExecutionJournal? = null,
    private val clock: Clock = Clock.systemUTC(),
    private val newStepId: () -> String = { UUID.randomUUID().toString() }
) {
    suspend fun run(
        request: AssistantAgentRequest,
        onTextDelta: (String) -> Unit = {},
        confirmationProvider: suspend (
            call: AssistantToolCall,
            preview: AssistantToolDispatchResult
        ) -> AssistantToolConfirmation = { _, _ -> AssistantToolConfirmation.NotProvided }
    ): AssistantAgentOutcome {
        val conversation = request.history.toMutableList().apply {
            add(AssistantConversationMessage.User(request.userMessage))
        }
        var executedToolCalls = 0
        val definitions = dispatcher.definitions()
        val executionRunId = request.executionRunId
        require(executionRunId == null || executionJournal != null) {
            "An execution journal is required when an execution run ID is supplied."
        }
        val ownershipRepository = if (executionRunId != null) {
            executionJournal as? AgentRunOwnershipRepository
                ?: return AssistantAgentOutcome.ProtocolFailed(
                    "Durable execution ownership is unavailable; tool execution was blocked.",
                    conversation = request.history,
                    executedToolCalls = 0
                )
        } else null
        var executionLease: AgentRunLease? = if (executionRunId != null) {
            val now = clock.millis().coerceAtLeast(0)
            val suppliedLease = request.initialExecutionLease
            if (suppliedLease != null) {
                if (ownershipRepository!!.isCurrentRunOwner(suppliedLease, now)) {
                    suppliedLease
                } else {
                    return AssistantAgentOutcome.ProtocolFailed(
                        "The lifecycle owner's execution lease is no longer current; tool execution was blocked.",
                        conversation = request.history,
                        executedToolCalls = 0
                    )
                }
            } else {
                ownershipRepository!!.claimRunOwnership(
                    executionRunId,
                    UUID.randomUUID().toString().replace("-", "").padEnd(32, '0'),
                    now,
                    EXECUTION_LEASE_DURATION_MILLIS
                ) ?: return AssistantAgentOutcome.ProtocolFailed(
                    "Another worker owns this run or the run is not eligible for execution.",
                    conversation = request.history,
                    executedToolCalls = 0
                )
            }
        } else null
        val executionLeaseMutex = Mutex()
        suspend fun <T> withCurrentExecutionLease(block: suspend (AgentRunLease) -> T): T {
            executionLeaseMutex.lock()
            try {
                return block(checkNotNull(executionLease) { "The durable execution lease is no longer available." })
            } finally {
                executionLeaseMutex.unlock()
            }
        }
        suspend fun releaseCurrentExecutionLease() {
            executionLeaseMutex.lock()
            try {
                val current = executionLease ?: return
                ownershipRepository?.releaseRunOwnership(
                    current,
                    clock.millis().coerceAtLeast(current.heartbeatAtEpochMillis)
                )
                executionLease = null
            } finally {
                executionLeaseMutex.unlock()
            }
        }
        val heartbeatJob = if (executionLease != null) {
            CoroutineScope(currentCoroutineContext()).launch {
                while (isActive) {
                    delay(EXECUTION_LEASE_HEARTBEAT_INTERVAL_MILLIS)
                    val renewed = withCurrentExecutionLease { current ->
                        val next = ownershipRepository!!.renewRunOwnership(
                            current,
                            clock.millis().coerceAtLeast(current.heartbeatAtEpochMillis),
                            EXECUTION_LEASE_DURATION_MILLIS
                        )
                        if (next != null) {
                            executionLease = next
                            (request.onExecutionLeaseRenewed ?: request.onExecutionLeaseAcquired)?.invoke(next)
                        }
                        next
                    }
                    check(renewed != null) {
                        "Durable execution lease was lost; this worker can no longer advance the run."
                    }
                }
            }
        } else null
        var failed = false
        try {
        if (executionRunId != null) {
            val persistedRun = executionJournal!!.getRun(executionRunId)
                ?: error("The durable execution run no longer exists.")
            when (persistedRun.status) {
                AgentRunStatus.QUEUED -> {
                    val running = persistedRun.copy(
                        status = AgentRunStatus.RUNNING,
                        startedAtEpochMillis = maxOf(clock.millis().coerceAtLeast(0), persistedRun.createdAtEpochMillis)
                    )
                    withCurrentExecutionLease { lease ->
                        check(ownershipRepository!!.updateRunOwned(
                            running, lease, clock.millis().coerceAtLeast(lease.heartbeatAtEpochMillis)
                        )) {
                            "The run lost its fencing lease before entering RUNNING."
                        }
                    }
                }
                AgentRunStatus.RUNNING -> Unit
                else -> error("Only a queued or already-running run can enter the provider execution loop.")
            }
        }
        if (executionLease != null) {
            withCurrentExecutionLease { lease -> request.onExecutionLeaseAcquired?.invoke(lease) }
        }
        var nextStepSequence = if (executionRunId != null) {
            executionJournal!!.listSteps(executionRunId, AgentExecutionJournal.MAX_PAGE_SIZE)
                .maxOfOrNull { it.sequence + 1 } ?: 0
        } else 0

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
                    if (definitions.isEmpty()) {
                        return protocolFailure(
                            "The provider requested a tool call, but no tools are available for this turn.",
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

                        // Provider retries can redeliver a tool-call ID after a timeout or
                        // transport reconnect. Never create a second checkpoint or dispatch the
                        // same provider identity again. A terminal receipt may be reconciled by
                        // a future explicit resume path; until then, fail closed.
                        if (executionRunId != null) {
                            val prior = executionJournal!!.listSteps(
                                executionRunId,
                                AgentExecutionJournal.MAX_PAGE_SIZE
                            ).firstOrNull { it.toolCallId == call.callId }
                            if (prior != null) {
                                val sameRequest = prior.toolName == call.toolId &&
                                    prior.argumentsJson == encodeArguments(call.arguments)
                                return protocolFailure(
                                    if (sameRequest) {
                                        "The provider redelivered an already journaled tool call; execution was not repeated."
                                    } else {
                                        "The provider reused a tool-call identity with different arguments; execution was blocked."
                                    },
                                    conversation,
                                    executedToolCalls
                                )
                            }
                        }

                        var checkpoint: AgentExecutionStep? = null
                        val definition = definitions.firstOrNull { it.id == call.toolId }
                        val requiresApproval = definition?.risk?.requiresConfirmation == true
                        if (executionRunId != null) {
                            val now = clock.millis()
                            val step = AgentExecutionStep(
                                id = newStepId(),
                                runId = executionRunId,
                                sequence = nextStepSequence++,
                                toolCallId = call.callId,
                                idempotencyKey = "$executionRunId:${nextStepSequence - 1}:${call.callId}",
                                toolName = call.toolId,
                                argumentsJson = encodeArguments(call.arguments),
                                status = AgentExecutionStepStatus.PREPARED,
                                retrySafety = dispatcher.retrySafety(call.toolId),
                                effectAdapterId = dispatcher.effectAdapterId(call.toolId),
                                effectAdapterVersion = dispatcher.effectAdapterVersion(call.toolId),
                                resourceIdentitySha256 = dispatcher.effectResourceIdentitySha256(call.toolId, call.arguments),
                                providerConfigurationFingerprintSha256 = response.providerConfigurationFingerprintSha256,
                                credentialGenerationReference = response.credentialGenerationReference,
                                createdAtEpochMillis = now,
                                updatedAtEpochMillis = now
                            )
                            withCurrentExecutionLease { lease ->
                                executionJournal!!.createStepOwned(
                                    step, lease, clock.millis().coerceAtLeast(lease.heartbeatAtEpochMillis)
                                )
                            }
                            checkpoint = step
                            if (requiresApproval) {
                                checkpoint = advanceStep(step, AgentExecutionStepStatus.AWAITING_APPROVAL)
                                withCurrentExecutionLease { lease ->
                                    executionJournal!!.updateStepOwned(
                                        checkpoint!!, lease, clock.millis().coerceAtLeast(lease.heartbeatAtEpochMillis)
                                    )
                                }
                            } else {
                                checkpoint = advanceStep(step, AgentExecutionStepStatus.APPROVED)
                                withCurrentExecutionLease { lease ->
                                    executionJournal!!.updateStepOwned(
                                        checkpoint!!,
                                        lease,
                                        clock.millis().coerceAtLeast(lease.heartbeatAtEpochMillis)
                                    )
                                }
                                checkpoint = advanceStep(checkpoint!!, AgentExecutionStepStatus.EXECUTING)
                                withCurrentExecutionLease { lease ->
                                    executionJournal!!.updateStepOwned(
                                        checkpoint!!,
                                        lease,
                                        clock.millis().coerceAtLeast(lease.heartbeatAtEpochMillis)
                                    )
                                }
                            }
                        }

                        val executionIdentity = checkpoint?.let { step ->
                            AssistantToolExecutionIdentity(
                                runId = step.runId,
                                stepId = step.id,
                                callId = step.toolCallId,
                                idempotencyKey = step.idempotencyKey,
                                resourceIdentitySha256 = step.resourceIdentitySha256,
                                argumentsSha256 = MessageDigest.getInstance("SHA-256")
                                    .digest(step.argumentsJson.toByteArray(Charsets.UTF_8))
                                    .joinToString("") { "%02x".format(it) },
                                providerConfigurationFingerprintSha256 = step.providerConfigurationFingerprintSha256,
                                credentialGenerationReference = step.credentialGenerationReference
                            ) { beforeImage ->
                                withCurrentExecutionLease { currentLease ->
                                    executionJournal!!.recordMutationBeforeImageOwned(
                                        step.id,
                                        beforeImage,
                                        clock.millis().coerceAtLeast(currentLease.heartbeatAtEpochMillis),
                                        currentLease,
                                        clock.millis().coerceAtLeast(currentLease.heartbeatAtEpochMillis)
                                    )
                                }
                            }
                        }
                        val initialResult = dispatcher.dispatchAsync(
                            call = call,
                            policy = request.actionPolicy,
                            executionIdentity = executionIdentity,
                            preDispatchGuard = {
                                authorizer.authorize() is AssistantExecutionAuthorization.Allowed
                            }
                        )
                        val finalResult = if (
                            initialResult.status == AssistantToolDispatchStatus.CONFIRMATION_REQUIRED
                        ) {
                            val confirmation = confirmationProvider(call, initialResult)
                            val executionAuthorization = authorizer.authorize()
                            if (executionAuthorization is AssistantExecutionAuthorization.Blocked) {
                                checkpoint?.let {
                                    val cancelled = advanceStep(it, AgentExecutionStepStatus.CANCELLED)
                                    withCurrentExecutionLease { lease ->
                                        executionJournal?.updateStepOwned(
                                            cancelled,
                                            lease,
                                            clock.millis().coerceAtLeast(lease.heartbeatAtEpochMillis)
                                        )
                                    }
                                }
                                return AssistantAgentOutcome.Blocked(
                                    executionAuthorization.reason,
                                    conversation.toList(),
                                    executedToolCalls
                                )
                            }
                            if (confirmation is AssistantToolConfirmation.Approved) {
                                checkpoint?.let {
                                    val approved = advanceStep(it, AgentExecutionStepStatus.APPROVED)
                                    withCurrentExecutionLease { lease ->
                                            executionJournal?.updateStepOwned(
                                                approved,
                                                lease,
                                                clock.millis().coerceAtLeast(lease.heartbeatAtEpochMillis)
                                            )
                                        }
                                    val executing = advanceStep(approved, AgentExecutionStepStatus.EXECUTING)
                                    withCurrentExecutionLease { lease ->
                                            executionJournal?.updateStepOwned(
                                                executing,
                                                lease,
                                                clock.millis().coerceAtLeast(lease.heartbeatAtEpochMillis)
                                            )
                                        }
                                    checkpoint = executing
                                }
                            }
                            val dispatched = dispatcher.dispatchAsync(
                                call = call,
                                policy = request.actionPolicy,
                                confirmation = confirmation,
                                executionIdentity = executionIdentity,
                                preDispatchGuard = {
                                    authorizer.authorize() is AssistantExecutionAuthorization.Allowed
                                }
                            )
                            if (confirmation is AssistantToolConfirmation.Denied) {
                                checkpoint?.let {
                                    val rejected = advanceStep(it, AgentExecutionStepStatus.REJECTED)
                                    withCurrentExecutionLease { lease ->
                                            executionJournal?.updateStepOwned(
                                                rejected,
                                                lease,
                                                clock.millis().coerceAtLeast(lease.heartbeatAtEpochMillis)
                                            )
                                        }
                                }
                                checkpoint = null
                            }
                            dispatched
                        } else {
                            initialResult
                        }

                        checkpoint?.let { step ->
                            // A handler may persist a before-image during execution. Reload the
                            // CAS-owned checkpoint so the terminal update cannot erase that image.
                            val latestStep = executionJournal?.getStep(step.id) ?: step
                            when {
                                latestStep.status == AgentExecutionStepStatus.AWAITING_APPROVAL &&
                                    finalResult.status == AssistantToolDispatchStatus.CONFIRMATION_REQUIRED -> Unit
                                latestStep.status == AgentExecutionStepStatus.EXECUTING -> {
                                    val (status, resultJson, failureReason) = when (finalResult.status) {
                                        AssistantToolDispatchStatus.SUCCESS -> Triple(
                                            AgentExecutionStepStatus.SUCCEEDED,
                                            encodeDispatchResult(finalResult),
                                            null
                                        )
                                        AssistantToolDispatchStatus.OUTCOME_UNKNOWN -> Triple(
                                            AgentExecutionStepStatus.OUTCOME_UNKNOWN,
                                            null,
                                            finalResult.message
                                        )
                                        AssistantToolDispatchStatus.EXECUTION_FAILED -> Triple(
                                            AgentExecutionStepStatus.FAILED,
                                            null,
                                            finalResult.message
                                        )
                                        else -> Triple(
                                            AgentExecutionStepStatus.FAILED,
                                            null,
                                            finalResult.message
                                        )
                                    }
                                    withCurrentExecutionLease { lease ->
                                        executionJournal?.updateStepOwned(
                                            advanceStep(latestStep, status, resultJson, failureReason),
                                            lease,
                                            clock.millis().coerceAtLeast(lease.heartbeatAtEpochMillis)
                                        )
                                    }
                                }
                                else -> {
                                    withCurrentExecutionLease { lease ->
                                        executionJournal?.updateStepOwned(
                                            advanceStep(latestStep, AgentExecutionStepStatus.FAILED,
                                                failureReason = finalResult.message),
                                            lease,
                                            clock.millis().coerceAtLeast(lease.heartbeatAtEpochMillis)
                                        )
                                    }
                                }
                            }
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
        } catch (failure: Throwable) {
            failed = true
            throw failure
        } finally {
            val parentActive = currentCoroutineContext().isActive
            withContext(NonCancellable) {
                heartbeatJob?.cancelAndJoin()
                if (failed || !parentActive ||
                    (request.onExecutionLeaseAcquired == null && request.onExecutionLeaseRenewed == null)
                ) {
                    releaseCurrentExecutionLease()
                }
            }
        }
    }

    companion object {
        private const val EXECUTION_LEASE_DURATION_MILLIS = 60_000L
        private const val EXECUTION_LEASE_HEARTBEAT_INTERVAL_MILLIS = 20_000L
    }

    private fun advanceStep(
        step: AgentExecutionStep,
        status: AgentExecutionStepStatus,
        resultJson: String? = null,
        failureReason: String? = null
    ) = step.copy(
        status = status,
        resultJson = resultJson,
        failureReason = failureReason?.take(AgentExecutionStep.MAX_FAILURE_CHARS),
        updatedAtEpochMillis = maxOf(clock.millis(), step.updatedAtEpochMillis + 1)
    )

    private fun encodeArguments(value: StructuredData.ObjectValue): String = encodeStructuredData(value)

    private fun encodeDispatchResult(result: AssistantToolDispatchResult): String =
        """{"status":"${result.status.name}","message":${quoteJson(result.message)},"output":${result.output?.let(::encodeStructuredData) ?: "null"}}"""

    private fun encodeStructuredData(value: StructuredData): String = when (value) {
        is StructuredData.ObjectValue -> value.fields.toSortedMap().entries.joinToString(
            prefix = "{", postfix = "}", separator = ","
        ) { (key, item) -> "${quoteJson(key)}:${encodeStructuredData(item)}" }
        is StructuredData.ArrayValue -> value.items.joinToString(
            prefix = "[", postfix = "]", separator = ","
        ) { encodeStructuredData(it) }
        is StructuredData.StringValue -> quoteJson(value.value)
        is StructuredData.NumberValue -> value.value.toBigDecimalOrNull()?.toPlainString()
            ?: throw IllegalArgumentException("Tool arguments contain an invalid number.")
        is StructuredData.BooleanValue -> value.value.toString()
        StructuredData.NullValue -> "null"
    }

    private fun quoteJson(value: String): String = buildString {
        append('"')
        value.forEach { character ->
            when (character) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (character.code < 0x20) {
                    append("\\u")
                    append(character.code.toString(16).padStart(4, '0'))
                } else append(character)
            }
        }
        append('"')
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
