package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.model.StructuredData
import com.irminsul.codex.domain.agent.AgentExecutionJournal
import com.irminsul.codex.domain.agent.AgentRunLease
import com.irminsul.codex.domain.agent.AgentRun
import com.irminsul.codex.domain.agent.AgentRunStatus
import com.irminsul.codex.domain.agent.AgentRunTransition
import com.irminsul.codex.domain.agent.AgentRunOwnershipRepository
import com.irminsul.codex.domain.agent.ExpiredAgentRunOwnership
import com.irminsul.codex.domain.agent.AgentExecutionRetrySafety
import com.irminsul.codex.domain.agent.AgentExecutionStep
import com.irminsul.codex.domain.agent.AgentExecutionStepTransition
import com.irminsul.codex.domain.agent.AgentExecutionStepStatus
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantAgentOrchestratorTest {
    @Test
    fun queuedRunTransitionsToRunningUnderLeaseBeforeProviderDispatch() = runTest {
        val runId = "queued-orchestrator-run"
        val journal = FakeExecutionJournal().apply {
            seedRun(
                AgentRun(
                    id = runId,
                    agentId = "test-agent",
                    prompt = "Run a queued agent.",
                    status = AgentRunStatus.QUEUED,
                    createdAtEpochMillis = 100L
                )
            )
        }
        val transport = FakeTransport(
            success(
                AssistantConversationMessage.Assistant(text = "The queued run started safely."),
                AssistantTransportFinishReason.COMPLETED
            )
        )
        var leaseAtProvider: AgentRunLease? = null
        val result = AssistantAgentOrchestrator(
            transport,
            AssistantToolDispatcher(AssistantToolRegistry(emptyList())),
            allowedAuthorizer(),
            journal,
            Clock.fixed(Instant.ofEpochMilli(500L), ZoneOffset.UTC)
        ).run(
            AssistantAgentRequest(
                userMessage = "Start the queued agent.",
                executionRunId = runId,
                onExecutionLeaseAcquired = { leaseAtProvider = it }
            )
        )

        assertTrue(result is AssistantAgentOutcome.Completed)
        assertEquals(AgentRunStatus.RUNNING, journal.getRun(runId)?.status)
        val lease = requireNotNull(leaseAtProvider)
        assertTrue("The provider must only be called after the owner-fenced start.", journal.isCurrentRunOwner(lease, 501L))
    }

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
            AssistantAgentRequest("Hello", maxToolCalls = -1)
        }
    }


    @Test
    fun journalsExactToolArgumentsBeforeDispatchAndRecordsSuccessfulOutcome() = runTest {
        val call = AssistantToolCall(
            "provider-call-1",
            "test.select",
            StructuredData.ObjectValue(
                mapOf(
                    "z" to StructuredData.StringValue("private value"),
                    "a" to StructuredData.NumberValue("2")
                )
            )
        )
        val transport = FakeTransport(
            success(
                AssistantConversationMessage.Assistant(toolCalls = listOf(call)),
                AssistantTransportFinishReason.TOOL_CALLS
            ),
            success(
                AssistantConversationMessage.Assistant(text = "Done."),
                AssistantTransportFinishReason.COMPLETED
            )
        )
        val journal = FakeExecutionJournal()
        // Keep the test payload schema-valid: dispatcher validation rejects undeclared fields.
        val definition = AssistantToolDefinition(
            id = "test.select",
            description = "Select a supported item.",
            parameters = listOf(
                AssistantToolParameter("a", AssistantToolValueType.NUMBER),
                AssistantToolParameter("z", AssistantToolValueType.STRING)
            ),
            risk = AssistantToolRisk.REVERSIBLE
        )
        val dispatcher = AssistantToolDispatcher(
            AssistantToolRegistry(
                listOf(
                    AssistantToolRegistration(
                        definition,
                        object : AssistantDurableAsyncToolHandler {
                            override fun validateCurrentState(arguments: StructuredData.ObjectValue) =
                                AssistantToolStateValidation.Valid
                            private fun selected() = AssistantToolExecutionOutcome.Success(
                                "Selected.",
                                StructuredData.ObjectValue(mapOf("selected" to StructuredData.BooleanValue(true)))
                            )
                            override suspend fun executeAsync(arguments: StructuredData.ObjectValue) = selected()
                            override suspend fun executeAsync(
                                arguments: StructuredData.ObjectValue,
                                identity: AssistantToolExecutionIdentity
                            ) = selected()
                        }
                    )
                )
            )
        )
        val orchestrator = AssistantAgentOrchestrator(
            transport = transport,
            dispatcher = dispatcher,
            authorizer = allowedAuthorizer(),
            executionJournal = journal,
            clock = Clock.fixed(Instant.ofEpochMilli(500), ZoneOffset.UTC),
            newStepId = { "journal-step-1" }
        )

        val result = orchestrator.run(
            AssistantAgentRequest(
                userMessage = "Select.",
                actionPolicy = AssistantToolExecutionPolicy(canExecuteActions = true),
                executionRunId = "agent-run-1"
            )
        )

        assertTrue(result is AssistantAgentOutcome.Completed)
        val step = journal.listSteps("agent-run-1").single()
        assertEquals(AgentExecutionStepStatus.SUCCEEDED, step.status)
        assertEquals(AgentExecutionRetrySafety.NEVER, step.retrySafety)
        assertEquals("journaled tool-call id", "provider-call-1", step.toolCallId)
        assertEquals("journaled idempotency key", "agent-run-1:0:provider-call-1", step.idempotencyKey)
        assertEquals(
            "journaled canonical arguments",
            """{"a":2,"z":"private value"}""",
            step.argumentsJson
        )
        assertTrue(step.resultJson!!.contains("selected"))
        assertEquals(500L, step.createdAtEpochMillis)
    }


    @Test
    fun persistsApprovalCheckpointBeforeExecutingPersistentTool() = runTest {
        val call = toolCall("approved-call")
        val transport = FakeTransport(
            success(
                AssistantConversationMessage.Assistant(toolCalls = listOf(call)),
                AssistantTransportFinishReason.TOOL_CALLS
            ),
            success(
                AssistantConversationMessage.Assistant(text = "Saved."),
                AssistantTransportFinishReason.COMPLETED
            )
        )
        val journal = FakeExecutionJournal()
        val dispatcher = AssistantToolDispatcher(
            AssistantToolRegistry(
                listOf(
                    AssistantToolRegistration(
                        toolDefinition(AssistantToolRisk.PERSISTENT),
                        object : AssistantDurableAsyncToolHandler {
                            override fun validateCurrentState(arguments: StructuredData.ObjectValue) =
                                AssistantToolStateValidation.Valid
                            override fun confirmationSummary(arguments: StructuredData.ObjectValue) = "Save the exact change."
                            override suspend fun executeAsync(arguments: StructuredData.ObjectValue) =
                                AssistantToolExecutionOutcome.Success("Saved.")
                            override suspend fun executeAsync(
                                arguments: StructuredData.ObjectValue,
                                identity: AssistantToolExecutionIdentity
                            ) = AssistantToolExecutionOutcome.Success("Saved.")
                        }
                    )
                )
            )
        )
        val orchestrator = AssistantAgentOrchestrator(
            transport, dispatcher, allowedAuthorizer(),
            executionJournal = journal,
            clock = Clock.fixed(Instant.ofEpochMilli(700), ZoneOffset.UTC),
            newStepId = { "approved-step" }
        )
        val result = orchestrator.run(
            AssistantAgentRequest(
                userMessage = "Save this.",
                actionPolicy = AssistantToolExecutionPolicy(canExecuteActions = true),
                executionRunId = "agent-run-approved"
            )
        ) { proposed, preview ->
            assertEquals(AssistantToolDispatchStatus.CONFIRMATION_REQUIRED, preview.status)
            AssistantToolConfirmation.Approved(proposed.callId, proposed.arguments)
        }

        assertTrue(result is AssistantAgentOutcome.Completed)
        assertEquals(
            AgentExecutionStepStatus.SUCCEEDED,
            journal.listSteps("agent-run-approved").single().status
        )
    }

    @Test
    fun duplicateProviderToolCallIdentityIsJournaledOnceAndNeverRedispatched() = runTest {
        val duplicate = toolCall("provider-duplicate")
        val transport = FakeTransport(
            success(
                AssistantConversationMessage.Assistant(toolCalls = listOf(duplicate)),
                AssistantTransportFinishReason.TOOL_CALLS
            ),
            // Provider redelivery is a second response, not duplicate IDs in one
            // assistant message (the transport contract rejects that malformed payload).
            success(
                AssistantConversationMessage.Assistant(toolCalls = listOf(duplicate)),
                AssistantTransportFinishReason.TOOL_CALLS
            )
        )
        val journal = FakeExecutionJournal()
        var executions = 0
        val definition = toolDefinition()
        val dispatcher = AssistantToolDispatcher(
            AssistantToolRegistry(listOf(AssistantToolRegistration(
                definition,
                object : AssistantDurableAsyncToolHandler {
                    override fun validateCurrentState(arguments: StructuredData.ObjectValue) =
                        AssistantToolStateValidation.Valid
                    override fun execute(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome {
                        executions++
                        return AssistantToolExecutionOutcome.Success("done")
                    }
                    override suspend fun executeAsync(arguments: StructuredData.ObjectValue) =
                        AssistantToolExecutionOutcome.Success("done")
                    override suspend fun executeAsync(
                        arguments: StructuredData.ObjectValue,
                        identity: AssistantToolExecutionIdentity
                    ): AssistantToolExecutionOutcome {
                        executions++
                        return AssistantToolExecutionOutcome.Success("done")
                    }
                }
            )))
        )
        val result = AssistantAgentOrchestrator(
            transport, dispatcher, allowedAuthorizer(), journal
        ).run(
            AssistantAgentRequest(
                userMessage = "Run the action once.",
                actionPolicy = AssistantToolExecutionPolicy(canExecuteActions = true),
                executionRunId = "duplicate-run"
            ),
            confirmationProvider = { proposed, _ ->
                AssistantToolConfirmation.Approved(proposed.callId, proposed.arguments)
            }
        )

        assertTrue(result is AssistantAgentOutcome.ProtocolFailed)
        assertEquals(1, executions)
        assertEquals(1, journal.listSteps("duplicate-run").size)
        assertEquals(AgentExecutionStepStatus.SUCCEEDED, journal.listSteps("duplicate-run").single().status)
    }

    private class MutableClock(var nowEpochMillis: Long) : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId): Clock = this
        override fun instant() = Instant.ofEpochMilli(nowEpochMillis)
        override fun millis() = nowEpochMillis
    }

    private class FakeExecutionJournal : AgentExecutionJournal, AgentRunOwnershipRepository {
        private val steps = linkedMapOf<String, AgentExecutionStep>()
        private val runs = linkedMapOf<String, AgentRun>()
        fun seedRun(run: AgentRun) { runs[run.id] = run }
        override suspend fun getRun(runId: String): AgentRun? = runs[runId] ?: AgentRun(
            id = runId,
            agentId = "test-agent",
            prompt = "Existing test run.",
            status = AgentRunStatus.RUNNING,
            createdAtEpochMillis = 0L,
            startedAtEpochMillis = 0L
        )
        private val leases = linkedMapOf<String, AgentRunLease>()
        private val generations = linkedMapOf<String, Long>()
        override suspend fun createStep(step: AgentExecutionStep) {
            check(step.id !in steps)
            steps[step.id] = step
        }
        override suspend fun updateStep(step: AgentExecutionStep) {
            val previous = steps[step.id] ?: error("Missing step.")
            AgentExecutionStepTransition.validate(previous, step)
            steps[step.id] = step
        }
        override suspend fun createStepOwned(step: AgentExecutionStep, lease: AgentRunLease, nowEpochMillis: Long) {
            check(isCurrentRunOwner(lease, nowEpochMillis))
            createStep(step)
        }
        override suspend fun updateStepOwned(step: AgentExecutionStep, lease: AgentRunLease, nowEpochMillis: Long) {
            check(isCurrentRunOwner(lease, nowEpochMillis))
            updateStep(step)
        }
        override suspend fun updateRunOwned(run: AgentRun, lease: AgentRunLease, nowEpochMillis: Long): Boolean {
            if (!isCurrentRunOwner(lease, nowEpochMillis)) return false
            val previous = runs[run.id] ?: getRun(run.id) ?: return false
            AgentRunTransition.validate(previous, run)
            runs[run.id] = run
            if (run.status in AgentRunStatus.TERMINAL) releaseTerminalRunOwnership(run.id, nowEpochMillis)
            return true
        }
        override suspend fun getStep(id: String) = steps[id]
        override suspend fun listSteps(runId: String, limit: Int) =
            steps.values.filter { it.runId == runId }.sortedBy { it.sequence }.take(limit)
        override suspend fun recoverInterruptedSteps(runId: String, recoveredAtEpochMillis: Long) = Unit
        override suspend fun claimRunOwnership(runId: String, ownerToken: String, nowEpochMillis: Long, leaseDurationMillis: Long): AgentRunLease? {
            if (leases[runId]?.expiresAtEpochMillis?.let { it > nowEpochMillis } == true) return null
            val generation = (generations[runId] ?: 0L) + 1
            generations[runId] = generation
            return AgentRunLease(runId, ownerToken, generation, nowEpochMillis, nowEpochMillis,
                Math.addExact(nowEpochMillis, leaseDurationMillis)).also { leases[runId] = it }
        }
        override suspend fun renewRunOwnership(lease: AgentRunLease, nowEpochMillis: Long, leaseDurationMillis: Long): AgentRunLease? {
            val current = leases[lease.runId] ?: return null
            if (current.ownerToken != lease.ownerToken || current.fencingGeneration != lease.fencingGeneration ||
                current.heartbeatAtEpochMillis != lease.heartbeatAtEpochMillis ||
                current.expiresAtEpochMillis <= nowEpochMillis) return null
            return current.copy(heartbeatAtEpochMillis = nowEpochMillis,
                expiresAtEpochMillis = Math.addExact(nowEpochMillis, leaseDurationMillis)).also { leases[lease.runId] = it }
        }
        override suspend fun releaseRunOwnership(lease: AgentRunLease, releasedAtEpochMillis: Long): Boolean {
            val current = leases[lease.runId] ?: return false
            if (current.ownerToken != lease.ownerToken || current.fencingGeneration != lease.fencingGeneration ||
                current.heartbeatAtEpochMillis != lease.heartbeatAtEpochMillis ||
                current.expiresAtEpochMillis <= releasedAtEpochMillis) return false
            leases.remove(lease.runId)
            return true
        }
        override suspend fun releaseTerminalRunOwnership(runId: String, releasedAtEpochMillis: Long): Boolean {
            leases.remove(runId)
            return true
        }

        override suspend fun isCurrentRunOwner(lease: AgentRunLease, nowEpochMillis: Long): Boolean =
            leases[lease.runId]?.let { it.ownerToken == lease.ownerToken &&
                it.fencingGeneration == lease.fencingGeneration &&
                it.heartbeatAtEpochMillis == lease.heartbeatAtEpochMillis &&
                it.expiresAtEpochMillis > nowEpochMillis } == true
        override suspend fun listExpiredRunOwnership(nowEpochMillis: Long, limit: Int): List<ExpiredAgentRunOwnership> =
            leases.values.filter { it.expiresAtEpochMillis <= nowEpochMillis }.take(limit).map {
                ExpiredAgentRunOwnership(it.runId, it.fencingGeneration, it.heartbeatAtEpochMillis, it.expiresAtEpochMillis)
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
    @Test
    fun renewedLeaseIsUsedForCheckpointsAndReturnedForLifecycleFinalization() = runTest {
        val runId = "heartbeat-renewal-run"
        val journal = FakeExecutionJournal().apply {
            seedRun(
                AgentRun(
                    id = runId,
                    agentId = "test-agent",
                    prompt = "Run beyond one lease heartbeat.",
                    status = AgentRunStatus.RUNNING,
                    createdAtEpochMillis = 1_000L,
                    startedAtEpochMillis = 1_000L
                )
            )
        }
        val clock = MutableClock(1_000L)
        val call = toolCall("call-after-heartbeat")
        var providerCalls = 0
        val transport = object : AssistantTransport {
            override suspend fun send(request: AssistantTransportRequest): AssistantTransportResult {
                providerCalls++
                return if (providerCalls == 1) {
                    clock.nowEpochMillis = 21_000L
                    delay(21_000L)
                    success(
                        AssistantConversationMessage.Assistant(toolCalls = listOf(call)),
                        AssistantTransportFinishReason.TOOL_CALLS
                    )
                } else {
                    success(
                        AssistantConversationMessage.Assistant(text = "The tool completed."),
                        AssistantTransportFinishReason.COMPLETED
                    )
                }
            }
        }
        var acquiredLease: AgentRunLease? = null
        var renewedLease: AgentRunLease? = null
        val handler = object : AssistantDurableAsyncToolHandler {
            override val retrySafety = AgentExecutionRetrySafety.LOCAL_IDEMPOTENT
            override val effectAdapterId = "test.select"
            override val effectAdapterVersion = "1"
            override fun validateCurrentState(arguments: StructuredData.ObjectValue) =
                AssistantToolStateValidation.Valid
            override fun confirmationSummary(arguments: StructuredData.ObjectValue) = "Select the item."
            override fun execute(arguments: StructuredData.ObjectValue) =
                AssistantToolExecutionOutcome.DurableExecutionUnsupported
            override suspend fun executeAsync(arguments: StructuredData.ObjectValue) =
                AssistantToolExecutionOutcome.DurableExecutionUnsupported
            override suspend fun executeAsync(
                arguments: StructuredData.ObjectValue,
                identity: AssistantToolExecutionIdentity
            ) = AssistantToolExecutionOutcome.Success("Selected after heartbeat renewal.")
        }
        val dispatcher = AssistantToolDispatcher(
            AssistantToolRegistry(listOf(AssistantToolRegistration(toolDefinition(), handler)))
        )

        val result = AssistantAgentOrchestrator(
            transport, dispatcher, allowedAuthorizer(), journal, clock
        ).run(
            AssistantAgentRequest(
                userMessage = "Select the item after a long provider wait.",
                actionPolicy = AssistantToolExecutionPolicy(canExecuteActions = true),
                executionRunId = runId,
                onExecutionLeaseAcquired = { acquiredLease = it },
                onExecutionLeaseRenewed = { renewedLease = it }
            )
        )

        assertTrue(result is AssistantAgentOutcome.Completed)
        assertEquals(2, providerCalls)
        assertTrue(acquiredLease != null)
        assertTrue(renewedLease != null)
        assertTrue(renewedLease!!.heartbeatAtEpochMillis > acquiredLease!!.heartbeatAtEpochMillis)
        val step = journal.listSteps(runId, 10).single()
        assertEquals(AgentExecutionStepStatus.SUCCEEDED, step.status)
        assertFalse(journal.updateRunOwned(
            journal.getRun(runId)!!.copy(
                status = AgentRunStatus.COMPLETED,
                result = "stale lease must not finalize",
                finishedAtEpochMillis = clock.millis()
            ),
            acquiredLease!!,
            clock.millis()
        ))
        assertTrue(journal.updateRunOwned(
            journal.getRun(runId)!!.copy(
                status = AgentRunStatus.COMPLETED,
                result = "Finalized with the renewed lease.",
                finishedAtEpochMillis = clock.millis()
            ),
            renewedLease!!,
            clock.millis()
        ))
    }

    @Test
    fun authorizationRevokedDuringFinalTargetValidationBlocksOrdinaryToolDispatch() = runTest {
        val call = toolCall("call-final-authorization")
        val transport = FakeTransport(
            success(
                AssistantConversationMessage.Assistant(toolCalls = listOf(call)),
                AssistantTransportFinishReason.TOOL_CALLS
            ),
            success(
                AssistantConversationMessage.Assistant(text = "The action was blocked."),
                AssistantTransportFinishReason.COMPLETED
            )
        )
        var authorizationChecks = 0
        var stateValidations = 0
        var executions = 0
        val handler = object : AssistantDurableAsyncToolHandler {
            override val retrySafety = AgentExecutionRetrySafety.LOCAL_IDEMPOTENT
            override val effectAdapterId = "test.select"
            override val effectAdapterVersion = "1"
            override fun validateCurrentState(arguments: StructuredData.ObjectValue): AssistantToolStateValidation {
                stateValidations++
                return AssistantToolStateValidation.Valid
            }
            override fun confirmationSummary(arguments: StructuredData.ObjectValue) = "Select the item."
            override fun execute(arguments: StructuredData.ObjectValue) =
                AssistantToolExecutionOutcome.DurableExecutionUnsupported
            override suspend fun executeAsync(arguments: StructuredData.ObjectValue) =
                AssistantToolExecutionOutcome.DurableExecutionUnsupported
            override suspend fun executeAsync(
                arguments: StructuredData.ObjectValue,
                identity: AssistantToolExecutionIdentity
            ): AssistantToolExecutionOutcome {
                executions++
                return AssistantToolExecutionOutcome.Success("unexpected")
            }
        }
        val dispatcher = AssistantToolDispatcher(
            AssistantToolRegistry(listOf(AssistantToolRegistration(toolDefinition(), handler)))
        )
        val authorizer = AssistantExecutionAuthorizer {
            authorizationChecks++
            if (authorizationChecks <= 2) AssistantExecutionAuthorization.Allowed
            else AssistantExecutionAuthorization.Blocked(AssistantExecutionBlockReason.CONSENT_REQUIRED)
        }

        val result = AssistantAgentOrchestrator(transport, dispatcher, authorizer).run(
            AssistantAgentRequest(
                userMessage = "Select the item.",
                actionPolicy = AssistantToolExecutionPolicy(canExecuteActions = true)
            )
        )

        assertTrue(result is AssistantAgentOutcome.Blocked)
        assertEquals(4, authorizationChecks)
        assertEquals(2, stateValidations)
        assertEquals(0, executions)
        assertEquals(1, transport.requests.size)
        val toolResult = result.conversation.last() as AssistantConversationMessage.ToolResult
        assertEquals(AssistantToolDispatchStatus.PERMISSION_DENIED, toolResult.outcome.status)
    }

    @Test
    fun persistsLocalMutationBeforeImageBeforeDurableHandlerRuns() = runTest {
        val call = toolCall("mutation-call")
        val transport = FakeTransport(
            success(
                AssistantConversationMessage.Assistant(toolCalls = listOf(call)),
                AssistantTransportFinishReason.TOOL_CALLS
            ),
            success(
                AssistantConversationMessage.Assistant(text = "Task status updated."),
                AssistantTransportFinishReason.COMPLETED
            )
        )
        val journal = FakeExecutionJournal()
        val beforeImage = """{"resource_type":"project_task","resource_id":"task-1","status":"OPEN"}"""
        var observedBeforeDispatch = false
        val handler = object : AssistantDurableAsyncToolHandler {
            override fun validateCurrentState(arguments: StructuredData.ObjectValue) =
                AssistantToolStateValidation.Valid
            override suspend fun executeAsync(arguments: StructuredData.ObjectValue) =
                AssistantToolExecutionOutcome.Failure("A durable identity is required.")
            override suspend fun executeAsync(
                arguments: StructuredData.ObjectValue,
                identity: AssistantToolExecutionIdentity
            ): AssistantToolExecutionOutcome {
                identity.recordMutationBeforeImage(beforeImage)
                observedBeforeDispatch = journal.listSteps("mutation-run").single().mutationBeforeImageJson == beforeImage
                return AssistantToolExecutionOutcome.Success("Updated.")
            }
        }
        val dispatcher = AssistantToolDispatcher(
            AssistantToolRegistry(listOf(AssistantToolRegistration(toolDefinition(), handler)))
        )
        val orchestrator = AssistantAgentOrchestrator(
            transport, dispatcher, allowedAuthorizer(), journal,
            Clock.fixed(Instant.ofEpochMilli(900), ZoneOffset.UTC),
            newStepId = { "mutation-step" }
        )
        val result = orchestrator.run(
            AssistantAgentRequest(
                userMessage = "Update task status.",
                actionPolicy = AssistantToolExecutionPolicy(canExecuteActions = true),
                executionRunId = "mutation-run"
            )
        )
        assertTrue(result is AssistantAgentOutcome.Completed)
        assertTrue(observedBeforeDispatch)
        val step = journal.listSteps("mutation-run").single()
        assertEquals(AgentExecutionStepStatus.SUCCEEDED, step.status)
        assertEquals(beforeImage, step.mutationBeforeImageJson)
    }
}
