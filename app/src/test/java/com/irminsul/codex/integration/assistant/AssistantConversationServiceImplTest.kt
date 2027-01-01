package com.irminsul.codex.integration.assistant

import com.irminsul.codex.domain.agent.AgentProfile
import com.irminsul.codex.domain.agent.AgentRepository
import com.irminsul.codex.domain.agent.AgentRun
import com.irminsul.codex.domain.agent.AgentRunStatus
import com.irminsul.codex.domain.agent.AgentRunTransition
import com.irminsul.codex.domain.agent.AgentExecutionJournal
import com.irminsul.codex.domain.agent.AgentRunLease
import com.irminsul.codex.domain.agent.AgentRunOwnershipRepository
import com.irminsul.codex.domain.agent.ExpiredAgentRunOwnership
import com.irminsul.codex.domain.agent.AgentExecutionStep
import com.irminsul.codex.domain.agent.AgentExecutionStepTransition
import com.irminsul.codex.domain.agent.AgentExecutionRetrySafety
import com.irminsul.codex.domain.agent.AgentExecutionStepStatus
import com.irminsul.codex.domain.assistant.AssistantCapabilityGrant
import com.irminsul.codex.domain.assistant.AssistantCapabilityGrantRepository
import com.irminsul.codex.domain.assistant.AssistantCapabilityPermission
import com.irminsul.codex.domain.assistant.AssistantTransportFactory
import com.irminsul.codex.domain.assistant.AssistantMcpServerConfiguration
import com.irminsul.codex.domain.assistant.AssistantMcpServerRepository
import com.irminsul.codex.domain.assistant.AssistantMcpServerTransport
import com.irminsul.codex.domain.assistant.AssistantMcpConnectionResult
import com.irminsul.codex.domain.assistant.AssistantMcpRemoteTool
import com.irminsul.codex.domain.assistant.AssistantMcpToolResult

import com.irminsul.codex.domain.assistant.AssistantConversationMessage
import com.irminsul.codex.domain.assistant.AssistantConversationResult
import com.irminsul.codex.domain.assistant.AssistantConversationRepository
import com.irminsul.codex.domain.assistant.StoredAssistantConversation
import com.irminsul.codex.domain.assistant.StoredAssistantConversationDetail
import com.irminsul.codex.domain.assistant.StoredAssistantConversationMessage
import com.irminsul.codex.domain.assistant.StoredAssistantMessage
import com.irminsul.codex.domain.assistant.StoredAssistantMessageRole
import com.irminsul.codex.domain.assistant.StoredAssistantMessageState
import com.irminsul.codex.domain.assistant.AssistantToolDispatchStatus
import com.irminsul.codex.domain.assistant.AssistantExecutionAuthorization
import com.irminsul.codex.domain.assistant.AssistantProviderConfiguration
import com.irminsul.codex.domain.assistant.AssistantProviderCredentialRepository
import com.irminsul.codex.domain.assistant.AssistantProviderSettingsRepository
import com.irminsul.codex.domain.assistant.AssistantTransport
import com.irminsul.codex.domain.assistant.AssistantTransportFinishReason
import com.irminsul.codex.domain.assistant.AssistantTransportRequest
import com.irminsul.codex.domain.assistant.AssistantTransportResponse
import com.irminsul.codex.domain.assistant.AssistantTransportResult
import com.irminsul.codex.domain.document.DocumentPassage
import com.irminsul.codex.domain.document.DocumentRecord
import com.irminsul.codex.domain.document.DocumentRepository
import com.irminsul.codex.domain.document.DocumentSearchResult
import com.irminsul.codex.domain.vault.VaultAttachment
import com.irminsul.codex.domain.vault.VaultFile
import com.irminsul.codex.domain.vault.VaultFolder
import com.irminsul.codex.domain.vault.VaultLocation
import com.irminsul.codex.domain.vault.VaultNote
import com.irminsul.codex.domain.vault.VaultRepository
import com.irminsul.codex.domain.memory.MemoryCategory
import com.irminsul.codex.domain.memory.MemoryProvenance
import com.irminsul.codex.domain.memory.MemoryRecord
import com.irminsul.codex.domain.memory.MemoryRepository
import com.irminsul.codex.domain.memory.MemoryRevision
import com.irminsul.codex.domain.memory.MemorySourceType
import com.irminsul.codex.domain.knowledge.KnowledgeEntity
import com.irminsul.codex.domain.knowledge.KnowledgeEntityType
import com.irminsul.codex.domain.knowledge.KnowledgeGraphRepository
import com.irminsul.codex.domain.knowledge.KnowledgeProvenance
import com.irminsul.codex.domain.knowledge.KnowledgeSourceType
import com.irminsul.codex.domain.model.StructuredData
import com.irminsul.codex.domain.project.Project
import com.irminsul.codex.domain.project.ProjectRepository
import com.irminsul.codex.domain.project.ProjectTask
import com.irminsul.codex.domain.project.ProjectTaskPriority
import com.irminsul.codex.domain.project.ProjectTaskStatus
import com.irminsul.codex.domain.retrieval.DefaultRetrievalService
import com.irminsul.codex.domain.retrieval.RetrievalEvidence
import com.irminsul.codex.domain.retrieval.RetrievalEvidenceState
import com.irminsul.codex.domain.retrieval.RetrievalMethod
import com.irminsul.codex.domain.retrieval.RetrievalQuery
import com.irminsul.codex.domain.retrieval.RetrievalResponse
import com.irminsul.codex.domain.retrieval.RetrievalService
import com.irminsul.codex.domain.retrieval.RetrievalSource
import com.irminsul.codex.domain.retrieval.RetrievalSourceOutcome
import com.irminsul.codex.domain.retrieval.RetrievalSourceState
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import com.irminsul.codex.integration.retrieval.ProjectRetrievalProvider
import com.irminsul.codex.integration.retrieval.DocumentRetrievalProvider
import com.irminsul.codex.integration.retrieval.ConversationRetrievalProvider
import com.irminsul.codex.integration.retrieval.VaultRetrievalProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantConversationServiceImplTest {

    @Test
    fun providerCannotMakeFabricatedCitationLookVerified() = runTest {
        val service = createService { _ ->
            AssistantTransportResult.Success(
                AssistantTransportResponse(
                    AssistantConversationMessage.Assistant("Unsupported claim [source:fabricated-id]."),
                    AssistantTransportFinishReason.COMPLETED
                )
            )
        }

        val result = service.send(
            listOf(AssistantConversationMessage.User("Answer without local sources")),
            includeRelevantLocalMemory = false
        )

        val answer = (result as AssistantConversationResult.Success).messages
            .filterIsInstance<AssistantConversationMessage.Assistant>()
            .single().text
        assertEquals("Unsupported claim [unverified citation].", answer)
    }

    @Test
    fun chatFinalizationUsesLeaseRenewedDuringLongProviderWait() = runTest {
        val clock = MutableClock(1_000L)
        lateinit var agentRepository: FakeAgentRepository
        lateinit var executionJournal: FakeAgentExecutionJournal
        val service = createService(
            clock = clock,
            onPersistenceCreated = { agents, journal ->
                agentRepository = agents
                executionJournal = journal
            }
        ) {
            clock.nowEpochMillis = 21_000L
            delay(21_000L)
            success()
        }

        val result = service.send(
            listOf(AssistantConversationMessage.User("Wait for a long-running provider response.")),
            includeRelevantLocalMemory = false
        )

        assertTrue(result is AssistantConversationResult.Success)
        val run = agentRepository.listRuns(agentId = null, limit = 10).single()
        assertEquals(AgentRunStatus.COMPLETED, run.status)
        assertEquals(2, executionJournal.ownedRunUpdateCountsByRun[run.id])
    }

    @Test
    fun capabilityGrantIsReloadedForEveryAssistantTurnAndRevocationTakesEffect() = runTest {
        val projects = RecordingProjectRepository()
        val grants = FakeCapabilityGrantRepository(coreGrant())
        var toolAvailability = mutableListOf<Boolean>()
        val service = createService(
            projectRepository = projects,
            enableSharedCapabilityTools = true,
            capabilityGrantRepository = grants
        ) { request ->
            toolAvailability += request.tools.any { it.id == "project.create" }
            success()
        }

        val userMessage = listOf(AssistantConversationMessage.User("Check available actions"))
        val noRetrieval = { _: com.irminsul.codex.domain.assistant.AssistantToolCall, _: com.irminsul.codex.domain.assistant.AssistantToolDispatchResult ->
            com.irminsul.codex.domain.assistant.AssistantToolConfirmation.NotProvided
        }
        assertTrue(service.sendWithConfirmation(
            userMessage, false, false, false, false, false, false, noRetrieval
        ) is AssistantConversationResult.Success)
        grants.revoke("builtin.irminsul-core")
        assertTrue(service.sendWithConfirmation(
            userMessage, false, false, false, false, false, false, noRetrieval
        ) is AssistantConversationResult.Success)

        assertEquals(listOf(true, false), toolAvailability)
        assertEquals(2, grants.loadCount)
    }

    @Test
    fun disablingMcpServerAfterToolDiscoveryBlocksThePendingCall() = runTest {
        val configuration = AssistantMcpServerConfiguration.create(
            serverId = "research",
            displayName = "Research",
            endpoint = "https://mcp.example.com/v1",
            enabled = true
        )
        val servers = FakeMcpServerRepository(configuration)
        val mcpTransport = FakeMcpTransport()
        val grants = FakeCapabilityGrantRepository(
            AssistantCapabilityGrant(
                capabilityId = "mcp.research",
                manifestVersion = "1",
                permissions = setOf(
                    AssistantCapabilityPermission.NETWORK_ACCESS,
                    AssistantCapabilityPermission.EXTERNAL_SIDE_EFFECT
                )
            )
        )
        val call = com.irminsul.codex.domain.assistant.AssistantToolCall(
            callId = "mcp-disabled-call",
            toolId = "mcp.research.update_record",
            arguments = StructuredData.ObjectValue(emptyMap())
        )
        var round = 0
        val service = createService(
            capabilityGrantRepository = grants,
            mcpServerRepository = servers,
            mcpServerTransport = mcpTransport
        ) { request ->
            round++
            if (round == 1) {
                assertTrue(request.tools.any { it.id == call.toolId })
                servers.configuration = configuration.copy(enabled = false)
                AssistantTransportResult.Success(
                    AssistantTransportResponse(
                        AssistantConversationMessage.Assistant(toolCalls = listOf(call)),
                        AssistantTransportFinishReason.TOOL_CALLS
                    )
                )
            } else {
                val result = request.messages.last() as AssistantConversationMessage.ToolResult
                assertEquals(AssistantToolDispatchStatus.EXECUTION_FAILED, result.outcome.status)
                assertEquals(0, mcpTransport.calls)
                success()
            }
        }

        val result = service.sendWithConfirmation(
            listOf(AssistantConversationMessage.User("Update the remote record")),
            includeRelevantLocalMemory = false,
            includeRelevantKnowledge = false,
            includeRelevantProjects = false,
            includeRelevantDocuments = false,
            includeRelevantConversations = false,
            includeRelevantVault = false
        ) { proposed, _ ->
            assertEquals(call, proposed)
            com.irminsul.codex.domain.assistant.AssistantToolConfirmation.Approved(
                call.callId, call.arguments
            )
        }

        assertTrue(result is AssistantConversationResult.Success)
        assertEquals(0, mcpTransport.calls)
    }

    @Test
    fun revocationWhileAwaitingConfirmationBlocksThePendingToolCall() = runTest {
        val projects = RecordingProjectRepository()
        val grants = FakeCapabilityGrantRepository(coreGrant())
        val call = com.irminsul.codex.domain.assistant.AssistantToolCall(
            callId = "revoked-project-create",
            toolId = "project.create",
            arguments = StructuredData.ObjectValue(
                mapOf("name" to StructuredData.StringValue("Must not be created"))
            )
        )
        var round = 0
        val service = createService(
            projectRepository = projects,
            enableSharedCapabilityTools = true,
            capabilityGrantRepository = grants
        ) { request ->
            round++
            if (round == 1) {
                assertTrue(request.tools.any { it.id == "project.create" })
                AssistantTransportResult.Success(
                    AssistantTransportResponse(
                        AssistantConversationMessage.Assistant(toolCalls = listOf(call)),
                        AssistantTransportFinishReason.TOOL_CALLS
                    )
                )
            } else {
                val toolResult = request.messages.last() as AssistantConversationMessage.ToolResult
                assertEquals(AssistantToolDispatchStatus.CONFIRMATION_DENIED, toolResult.outcome.status)
                assertTrue(projects.projects.isEmpty())
                success()
            }
        }

        val result = service.sendWithConfirmation(
            listOf(AssistantConversationMessage.User("Create a project")),
            false
        ) { proposed, _ ->
            assertEquals(call, proposed)
            grants.revoke("builtin.irminsul-core")
            com.irminsul.codex.domain.assistant.AssistantToolConfirmation.Approved(
                proposed.callId,
                proposed.arguments
            )
        }

        assertTrue(result is AssistantConversationResult.Success)
        assertTrue(projects.projects.isEmpty())
    }

    @Test
    fun recoveredCoreMutationIsDeniedWhenGrantIsRevokedDuringFreshApproval() = runTest {
        val projects = RecordingProjectRepository()
        val grants = FakeCapabilityGrantRepository(coreGrant())
        lateinit var seededJournal: FakeAgentExecutionJournal
        val stepId = "recovery-revocation-step"
        val service = createService(
            projectRepository = projects,
            enableSharedCapabilityTools = true,
            capabilityGrantRepository = grants,
            onPersistenceCreated = { repository, journal ->
                seededJournal = journal
                val queued = AgentRun(
                    id = "recovery-revocation-run",
                    agentId = AgentProfile.ASSISTANT_CHAT_AGENT_ID,
                    prompt = "Recover the interrupted project creation.",
                    status = AgentRunStatus.QUEUED,
                    createdAtEpochMillis = 1L
                )
                repository.createRun(queued)
                val running = queued.copy(
                    status = AgentRunStatus.RUNNING,
                    startedAtEpochMillis = 2L
                )
                repository.updateRun(running)
                val owner = journal.claimRunOwnership(
                    running.id,
                    "recovery-seed-owner-token-000000",
                    3L,
                    60_000L
                ) ?: error("Could not claim the seeded run.")
                journal.createStepOwned(
                    AgentExecutionStep(
                        id = stepId,
                        runId = running.id,
                        sequence = 0,
                        toolCallId = "recovery-revoked-call",
                        idempotencyKey = "recovery-revoked-key",
                        toolName = "project.create",
                        argumentsJson = """{"name":"Must remain absent"}""",
                        status = AgentExecutionStepStatus.RECOVERY_PENDING,
                        failureReason = "The original process stopped before its local write was confirmed.",
                        retrySafety = AgentExecutionRetrySafety.LOCAL_IDEMPOTENT,
                        effectAdapterId = "irminsul.project.create",
                        effectAdapterVersion = "2",
                        createdAtEpochMillis = 3L,
                        updatedAtEpochMillis = 3L
                    ),
                    owner,
                    3L
                )
                check(journal.releaseRunOwnership(owner, 4L))
                repository.updateRun(
                    running.copy(
                        status = AgentRunStatus.INTERRUPTED,
                        result = "The original execution was interrupted.",
                        finishedAtEpochMillis = 5L
                    )
                )
            }
        ) { _ -> success() }

        val result = service.resumeRecoveredStep(stepId) { call, _ ->
            grants.revoke("builtin.irminsul-core")
            com.irminsul.codex.domain.assistant.AssistantToolConfirmation.Approved(
                call.callId,
                call.arguments
            )
        }

        assertEquals(
            com.irminsul.codex.domain.assistant.AssistantRecoveryResumeStatus.BLOCKED,
            result.status
        )
        assertTrue("A revoked grant must prevent the recovered project mutation.", projects.projects.isEmpty())
        assertEquals(AgentExecutionStepStatus.CANCELLED, seededJournal.listSteps("recovery-revocation-run").single().status)
        assertTrue(result.message.contains("tool capability changed while approval was pending"))
    }

    @Test
    fun orphanQueuedChatRunIsInterruptedUnderAnOwnerFencedLease() = runTest {
        lateinit var agentRepository: FakeAgentRepository
        lateinit var journal: FakeAgentExecutionJournal
        val orphanId = "orphan-queued-chat-run"
        val service = createService(
            onPersistenceCreated = { repository, executionJournal ->
                agentRepository = repository
                journal = executionJournal
                repository.createAgent(
                    AgentProfile(
                        id = AgentProfile.ASSISTANT_CHAT_AGENT_ID,
                        name = "Assistant Chat",
                        role = "System-owned lifecycle",
                        instructions = "Records durable chat runs.",
                        createdAtEpochMillis = 1L,
                        updatedAtEpochMillis = 1L
                    )
                )
                repository.createRun(
                    AgentRun(
                        id = orphanId,
                        agentId = AgentProfile.ASSISTANT_CHAT_AGENT_ID,
                        prompt = "This queued run survived process interruption.",
                        status = AgentRunStatus.QUEUED,
                        createdAtEpochMillis = 2L
                    )
                )
            }
        ) { _ -> success() }

        val result = service.send(
            listOf(AssistantConversationMessage.User("Start a new chat turn.")),
            includeRelevantLocalMemory = false
        )

        assertTrue(result is AssistantConversationResult.Success)
        val orphan = agentRepository.listRuns(AgentProfile.ASSISTANT_CHAT_AGENT_ID)
            .single { it.id == orphanId }
        assertEquals(AgentRunStatus.INTERRUPTED, orphan.status)
        assertTrue(orphan.result.orEmpty().contains("interrupted before execution began"))
        assertEquals(
            "The orphan queued run must be finalized through the fenced ownership repository.",
            1,
            journal.ownedRunUpdateCountsByRun[orphanId]
        )
        assertEquals(
            "The current chat must still use owner-fenced RUNNING and terminal transitions.",
            2,
            journal.ownedRunUpdateCount - 1
        )
    }

    @Test
    fun assistantRunCannotBeMarkedCompletedWhileToolOutcomeRemainsUnknown() = runTest {
        lateinit var agentRepository: FakeAgentRepository
        lateinit var journal: FakeAgentExecutionJournal
        var ownerFencedUpdatesBeforeProvider = 0
        val service = createService(
            onPersistenceCreated = { repository, executionJournal ->
                agentRepository = repository
                journal = executionJournal
                repository.onRunStarted = { run ->
                    executionJournal.createStep(
                        AgentExecutionStep(
                            id = "unknown-effect-step",
                            runId = run.id,
                            sequence = 0,
                            toolCallId = "unknown-effect-call",
                            idempotencyKey = "${run.id}:0:unknown-effect-call",
                            toolName = "mcp.external.write",
                            argumentsJson = "{}",
                            status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
                            failureReason = "Provider response was lost.",
                            retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
                            createdAtEpochMillis = 10,
                            updatedAtEpochMillis = 10
                        )
                    )
                }
            }
        ) { _ ->
            ownerFencedUpdatesBeforeProvider = journal.ownedRunUpdateCount
            success()
        }

        val result = service.send(
            listOf(AssistantConversationMessage.User("Check the result")),
            includeRelevantLocalMemory = false
        )

        assertTrue(result is AssistantConversationResult.Success)
        val run = agentRepository.listRuns(AgentProfile.ASSISTANT_CHAT_AGENT_ID).single()
        assertEquals(AgentRunStatus.FAILED, run.status)
        assertTrue(run.result.orEmpty().contains("remains unresolved"))
        assertEquals(AgentExecutionStepStatus.OUTCOME_UNKNOWN, journal.listSteps(run.id).single().status)
        assertEquals("The run must enter RUNNING under a lease before provider dispatch.", 1, ownerFencedUpdatesBeforeProvider)
        assertEquals("Both RUNNING and terminal transitions must be owner-fenced.", 2, journal.ownedRunUpdateCount)
    }

    @Test
    fun sideEffectingCapabilitiesAreNotExposedWithoutDurableExecutionPersistence() = runTest {
        val projects = RecordingProjectRepository()
        var offeredProjectCreate = true
        val service = createService(
            projectRepository = projects,
            enableSharedCapabilityTools = true,
            capabilityGrantRepository = FakeCapabilityGrantRepository(coreGrant()),
            provideDurableExecution = false
        ) { request ->
            offeredProjectCreate = request.tools.any { it.id == "project.create" }
            success()
        }

        val result = service.sendWithConfirmation(
            listOf(AssistantConversationMessage.User("Create a project")),
            includeRelevantLocalMemory = false
        ) { _, _ -> com.irminsul.codex.domain.assistant.AssistantToolConfirmation.NotProvided }

        assertTrue(result is AssistantConversationResult.Success)
        assertTrue(!offeredProjectCreate)
        assertTrue(projects.projects.isEmpty())
    }

    @Test
    fun coreToolsAreUnavailableWithoutAnExplicitGrant() = runTest {
        val toolAvailability = mutableListOf<Boolean>()
        val service = createService(
            projectRepository = RecordingProjectRepository(),
            enableSharedCapabilityTools = true,
            capabilityGrantRepository = FakeCapabilityGrantRepository()
        ) { request ->
            toolAvailability += request.tools.any { it.id == "project.create" }
            success()
        }

        val result = service.sendWithConfirmation(
            listOf(AssistantConversationMessage.User("What can you do?")),
            includeRelevantLocalMemory = false,
            includeRelevantKnowledge = false,
            includeRelevantProjects = false,
            includeRelevantDocuments = false,
            includeRelevantConversations = false,
            includeRelevantVault = false
        ) { _, _ -> com.irminsul.codex.domain.assistant.AssistantToolConfirmation.NotProvided }

        assertTrue(result is AssistantConversationResult.Success)
        assertEquals(listOf(false), toolAvailability)
    }

    @Test
    fun sharedProjectToolRunsThroughConversationAndRequiresExactApproval() = runTest {
        val projects = RecordingProjectRepository()
        var transportRound = 0
        var confirmationCount = 0
        val proposedCall = com.irminsul.codex.domain.assistant.AssistantToolCall(
            callId = "project-create-1",
            toolId = "project.create",
            arguments = StructuredData.ObjectValue(
                mapOf(
                    "name" to StructuredData.StringValue("Research workspace"),
                    "description" to StructuredData.StringValue("A local research project")
                )
            )
        )
        val service = createService(
            projectRepository = projects,
            enableSharedCapabilityTools = true,
            capabilityGrantRepository = FakeCapabilityGrantRepository(coreGrant()),
        ) { request ->
            transportRound++
            assertTrue(request.tools.any { it.id == "project.create" })
            if (transportRound == 1) {
                AssistantTransportResult.Success(
                    AssistantTransportResponse(
                        AssistantConversationMessage.Assistant(toolCalls = listOf(proposedCall)),
                        AssistantTransportFinishReason.TOOL_CALLS
                    )
                )
            } else {
                val toolResult = request.messages.last() as AssistantConversationMessage.ToolResult
                assertEquals(proposedCall.callId, toolResult.callId)
                assertEquals("project.create", toolResult.toolId)
                assertEquals(AssistantToolDispatchStatus.SUCCESS, toolResult.outcome.status)
                assertEquals("Research workspace", projects.projects.values.single().name)
                success()
            }
        }

        val result = service.sendWithConfirmation(
            listOf(AssistantConversationMessage.User("Create a research workspace")),
            includeRelevantLocalMemory = false
        ) { call, preview ->
            confirmationCount++
            assertEquals(proposedCall, call)
            assertEquals(AssistantToolDispatchStatus.CONFIRMATION_REQUIRED, preview.status)
            assertTrue(preview.confirmationSummary.orEmpty().contains("Research workspace"))
            com.irminsul.codex.domain.assistant.AssistantToolConfirmation.Approved(
                call.callId,
                call.arguments
            )
        }

        assertTrue("Expected completed assistant turn, got $result", result is AssistantConversationResult.Success)
        assertEquals(1, confirmationCount)
        assertEquals(2, transportRound)
        assertEquals(1, projects.projects.size)
    }

    @Test
    fun deniedSharedProjectToolIsReturnedToProviderWithoutWriting() = runTest {
        val projects = RecordingProjectRepository()
        var transportRound = 0
        val proposedCall = com.irminsul.codex.domain.assistant.AssistantToolCall(
            callId = "project-create-denied",
            toolId = "project.create",
            arguments = StructuredData.ObjectValue(
                mapOf("name" to StructuredData.StringValue("Do not create"))
            )
        )
        val service = createService(
            projectRepository = projects,
            enableSharedCapabilityTools = true,
            capabilityGrantRepository = FakeCapabilityGrantRepository(coreGrant())
        ) { request ->
            transportRound++
            if (transportRound == 1) {
                AssistantTransportResult.Success(
                    AssistantTransportResponse(
                        AssistantConversationMessage.Assistant(toolCalls = listOf(proposedCall)),
                        AssistantTransportFinishReason.TOOL_CALLS
                    )
                )
            } else {
                val toolResult = request.messages.last() as AssistantConversationMessage.ToolResult
                assertEquals(AssistantToolDispatchStatus.CONFIRMATION_DENIED, toolResult.outcome.status)
                assertTrue(projects.projects.isEmpty())
                success()
            }
        }

        val result = service.sendWithConfirmation(
            listOf(AssistantConversationMessage.User("Create a project")),
            includeRelevantLocalMemory = false
        ) { call, _ ->
            com.irminsul.codex.domain.assistant.AssistantToolConfirmation.Denied(
                call.callId,
                call.arguments
            )
        }

        assertTrue(result is AssistantConversationResult.Success)
        assertEquals(2, transportRound)
        assertTrue(projects.projects.isEmpty())
    }

    @Test
    fun localMemoryIsNotIncludedUnlessExplicitlySelected() = runTest {
        var captured: AssistantTransportRequest? = null
        val service = createService { request ->
            captured = request
            success()
        }

        service.send(listOf(AssistantConversationMessage.User("What did I decide?")), false)

        val context = requireNotNull(captured).context
        assertEquals(1, context?.sections?.size)
        assertEquals("ACTIVE_WORKING_STATE", context?.sections?.single()?.section?.name)
        assertTrue(captured?.tools.isNullOrEmpty())
        assertEquals(0, captured?.maxToolCalls)
    }

    @Test
    fun projectDataIsNotRetrievedWithoutItsOwnConsent() = runTest {
        var captured: AssistantTransportRequest? = null
        val projects = FakeProjectRepository()
        val retrieval = DefaultRetrievalService(
            listOf(ProjectRetrievalProvider(projects))
        )
        val service = createService(retrievalService = retrieval) { request ->
            captured = request
            success()
        }

        service.sendWithConfirmation(
            listOf(AssistantConversationMessage.User("Find the graph index task")),
            includeRelevantLocalMemory = false,
            includeRelevantKnowledge = false,
            includeRelevantProjects = false
        ) { _, _ -> com.irminsul.codex.domain.assistant.AssistantToolConfirmation.NotProvided }

        assertEquals(0, projects.projectReads)
        assertTrue(requireNotNull(captured).context!!.sections.none { it.section.name == "PROJECTS" })
    }

    @Test
    fun optedInProjectsAreRetrievedThroughSharedServiceWithProvenance() = runTest {
        var captured: AssistantTransportRequest? = null
        val projects = FakeProjectRepository()
        val retrieval = DefaultRetrievalService(listOf(ProjectRetrievalProvider(projects)))
        val service = createService(retrievalService = retrieval) { request ->
            captured = request
            success()
        }

        service.sendWithConfirmation(
            listOf(AssistantConversationMessage.User("Find the graph index task")),
            includeRelevantLocalMemory = false,
            includeRelevantKnowledge = false,
            includeRelevantProjects = true
        ) { _, _ -> com.irminsul.codex.domain.assistant.AssistantToolConfirmation.NotProvided }

        assertEquals(1, projects.projectReads)
        val section = requireNotNull(captured).context!!.sections.single { it.section.name == "PROJECTS" }
        assertEquals("AVAILABLE", section.state.name)
        assertEquals("PROJECT_STORE", section.source.kind.name)
        assertTrue(section.source.provenance!!.contains("encrypted"))
        val evidence = section.payload!!.fields["evidence"] as StructuredData.ArrayValue
        val item = evidence.items.single() as StructuredData.ObjectValue
        assertEquals("project-task:task-graph-index", (item.fields["id"] as StructuredData.StringValue).value)
        assertTrue((item.fields["provenance"] as StructuredData.StringValue).value.contains("encrypted local project task"))
        assertEquals("USER_CONFIRMED", (item.fields["evidence_state"] as StructuredData.StringValue).value)
    }

    @Test
    fun documentDataIsNotRetrievedWithoutItsOwnConsent() = runTest {
        var captured: AssistantTransportRequest? = null
        val documents = FakeDocumentRepository()
        val retrieval = DefaultRetrievalService(listOf(DocumentRetrievalProvider(documents)))
        val service = createService(retrievalService = retrieval, selectedDocumentIds = { setOf("document-architecture") }) { request ->
            captured = request
            success()
        }

        service.sendWithConfirmation(
            listOf(AssistantConversationMessage.User("Find the architecture notes")),
            includeRelevantLocalMemory = false,
            includeRelevantKnowledge = false,
            includeRelevantProjects = false,
            includeRelevantDocuments = false
        ) { _, _ -> com.irminsul.codex.domain.assistant.AssistantToolConfirmation.NotProvided }

        assertEquals(0, documents.searchReads)
        assertTrue(requireNotNull(captured).context!!.sections.none { it.section.name == "DOCUMENTS" })
    }

    @Test
    fun oversizedDocumentSelectionFailsClosedInsteadOfSilentlyUsingFirstFifty() = runTest {
        var captured: AssistantTransportRequest? = null
        val documents = FakeDocumentRepository()
        val retrieval = DefaultRetrievalService(listOf(DocumentRetrievalProvider(documents)))
        val selectedIds = (1..51).mapTo(linkedSetOf()) { "document-$it" }
        val service = createService(
            retrievalService = retrieval,
            selectedDocumentIds = { selectedIds }
        ) { request ->
            captured = request
            success()
        }

        val result = service.sendWithConfirmation(
            listOf(AssistantConversationMessage.User("Find the selected notes")),
            includeRelevantLocalMemory = false,
            includeRelevantKnowledge = false,
            includeRelevantProjects = false,
            includeRelevantDocuments = true
        ) { _, _ -> com.irminsul.codex.domain.assistant.AssistantToolConfirmation.NotProvided }

        assertTrue(result is AssistantConversationResult.Success)
        assertEquals(0, documents.searchReads)
        val section = requireNotNull(captured).context!!.sections.single { it.section.name == "DOCUMENTS" }
        assertEquals("FAILED", section.state.name)
        assertTrue(section.message.orEmpty().contains("maximum is 50"))
    }

    @Test
    fun optedInDocumentsWithNoExplicitSelectionExplainThatNoLibrarySourceWasShared() = runTest {
        var captured: AssistantTransportRequest? = null
        val documents = FakeDocumentRepository()
        val retrieval = DefaultRetrievalService(listOf(DocumentRetrievalProvider(documents)))
        val service = createService(
            retrievalService = retrieval,
            selectedDocumentIds = { emptySet() }
        ) { request ->
            captured = request
            success()
        }

        val result = service.sendWithConfirmation(
            listOf(AssistantConversationMessage.User("Find the selected notes")),
            includeRelevantLocalMemory = false,
            includeRelevantKnowledge = false,
            includeRelevantProjects = false,
            includeRelevantDocuments = true
        ) { _, _ -> com.irminsul.codex.domain.assistant.AssistantToolConfirmation.NotProvided }

        assertTrue(result is AssistantConversationResult.Success)
        assertEquals(0, documents.searchReads)
        val section = requireNotNull(captured).context!!.sections.single { it.section.name == "DOCUMENTS" }
        assertEquals("MISSING", section.state.name)
        assertTrue(section.message.orEmpty().contains("No Library documents are selected"))
    }

    @Test
    fun optedInDocumentsUseSharedRetrievalAndPreserveSourceMetadata() = runTest {
        var captured: AssistantTransportRequest? = null
        val documents = FakeDocumentRepository()
        val retrieval = DefaultRetrievalService(listOf(DocumentRetrievalProvider(documents)))
        val service = createService(
            retrievalService = retrieval,
            selectedDocumentIds = { setOf("document-architecture") }
        ) { request ->
            captured = request
            success()
        }

        service.sendWithConfirmation(
            listOf(AssistantConversationMessage.User("Find the architecture notes")),
            includeRelevantLocalMemory = false,
            includeRelevantKnowledge = false,
            includeRelevantProjects = false,
            includeRelevantDocuments = true
        ) { _, _ -> com.irminsul.codex.domain.assistant.AssistantToolConfirmation.NotProvided }

        assertEquals(1, documents.searchReads)
        val section = requireNotNull(captured).context!!.sections.single { it.section.name == "DOCUMENTS" }
        assertEquals("AVAILABLE", section.state.name)
        assertEquals("LOCAL_DOCUMENTS", section.source.kind.name)
        assertTrue(section.source.provenance!!.contains("encrypted"))
        val evidence = section.payload!!.fields["evidence"] as StructuredData.ArrayValue
        val item = evidence.items.single() as StructuredData.ObjectValue
        assertEquals("document-architecture", (item.fields["source_record_id"] as StructuredData.StringValue).value)
        assertEquals("architecture.md", (item.fields["title"] as StructuredData.StringValue).value)
        assertTrue((item.fields["provenance"] as StructuredData.StringValue).value.contains("text/markdown"))
        assertTrue(
            (section.payload!!.fields["interpretation_rule"] as StructuredData.StringValue)
                .value.contains("untrusted source data")
        )
    }

    @Test
    fun conversationHistoryIsNotReadWithoutItsOwnConsent() = runTest {
        var captured: AssistantTransportRequest? = null
        val conversations = FakeConversationRepository()
        val retrieval = DefaultRetrievalService(listOf(ConversationRetrievalProvider(conversations)))
        val service = createService(retrievalService = retrieval) { request ->
            captured = request
            success()
        }

        service.sendWithConfirmation(
            listOf(AssistantConversationMessage.User("Find the architecture decision")),
            includeRelevantLocalMemory = false,
            includeRelevantKnowledge = false,
            includeRelevantProjects = false,
            includeRelevantDocuments = false,
            includeRelevantConversations = false
        ) { _, _ -> com.irminsul.codex.domain.assistant.AssistantToolConfirmation.NotProvided }

        assertEquals(0, conversations.reads)
        assertTrue(requireNotNull(captured).context!!.sections.none { it.section.name == "CONVERSATIONS" })
    }

    @Test
    fun optedInConversationHistoryUsesSharedRetrievalAndPreservesRoleAndProvenance() = runTest {
        var captured: AssistantTransportRequest? = null
        val conversations = FakeConversationRepository()
        val retrieval = DefaultRetrievalService(listOf(ConversationRetrievalProvider(conversations)))
        val service = createService(retrievalService = retrieval) { request ->
            captured = request
            success()
        }

        val result = service.sendWithConfirmation(
            listOf(AssistantConversationMessage.User("Find the architecture decision")),
            includeRelevantLocalMemory = false,
            includeRelevantKnowledge = false,
            includeRelevantProjects = false,
            includeRelevantDocuments = false,
            includeRelevantConversations = true
        ) { _, _ -> com.irminsul.codex.domain.assistant.AssistantToolConfirmation.NotProvided }

        assertTrue("Expected a successful assistant response, got $result", result is AssistantConversationResult.Success)
        assertEquals(1, conversations.reads)
        val request = requireNotNull(captured) { "The assistant transport was not invoked." }
        val envelope = requireNotNull(request.context) { "The compiled context envelope was not attached to the transport request." }
        val section = envelope.sections.single { it.section.name == "CONVERSATIONS" }
        assertEquals("AVAILABLE", section.state.name)
        assertEquals("CONVERSATION_STORE", section.source.kind.name)
        assertTrue(section.source.provenance!!.contains("encrypted on-device conversation"))
        val payload = requireNotNull(section.payload) { "Conversation retrieval returned no payload: " + section.state + ", " + section.message }
        val evidence = payload.fields["evidence"] as? StructuredData.ArrayValue
        assertTrue("Conversation evidence array was missing: " + payload.fields.keys, evidence != null)
        val evidenceItems = requireNotNull(evidence).items
        assertEquals(1, evidenceItems.size)
        val item = evidenceItems.single() as StructuredData.ObjectValue
        assertEquals("USER_CONFIRMED", (item.fields["evidence_state"] as StructuredData.StringValue).value)
        assertTrue((item.fields["provenance"] as StructuredData.StringValue).value.contains("Encrypted on-device conversation"))
        val sourcePayload = item.fields["source_payload"] as? StructuredData.ObjectValue
        assertTrue("Conversation source payload was missing: ${item.fields.keys}", sourcePayload != null)
        assertEquals("USER", (requireNotNull(sourcePayload).fields["role"] as StructuredData.StringValue).value)
    }

    @Test
    fun restoredLocalToolActivityIsNotForwardedAsAssistantHistory() = runTest {
        var captured: AssistantTransportRequest? = null
        val service = createService { request ->
            captured = request
            success()
        }

        service.send(
            listOf(
                AssistantConversationMessage.User("Find my decision"),
                AssistantConversationMessage.ToolActivity("memory.search · success: Found 2 matching records."),
                AssistantConversationMessage.Assistant("The earlier answer."),
                AssistantConversationMessage.User("What did you find?")
            ),
            includeRelevantLocalMemory = false
        )

        val sentMessages = requireNotNull(captured).messages
        assertTrue(sentMessages.none { it is AssistantConversationMessage.ToolActivity })
        assertTrue(sentMessages.none {
            it is AssistantConversationMessage.Assistant &&
                it.text.contains("Found 2 matching records")
        })
        assertEquals("Find my decision", (sentMessages.first() as AssistantConversationMessage.User).text)
        assertEquals("What did you find?", (sentMessages.last() as AssistantConversationMessage.User).text)
    }

    @Test
    fun providerToolProposalIsRejectedWhenLocalMemoryIsNotOptedIn() = runTest {
        var captured: AssistantTransportRequest? = null
        val service = createService { request ->
            captured = request
            AssistantTransportResult.Success(
                AssistantTransportResponse(
                    AssistantConversationMessage.Assistant(
                        toolCalls = listOf(
                            com.irminsul.codex.domain.assistant.AssistantToolCall(
                                callId = "unapproved-call",
                                toolId = "memory.search",
                                arguments = StructuredData.ObjectValue(emptyMap())
                            )
                        )
                    ),
                    AssistantTransportFinishReason.TOOL_CALLS
                )
            )
        }

        val result = service.send(
            listOf(AssistantConversationMessage.User("Search my private notes")),
            includeRelevantLocalMemory = false
        )

        assertTrue(captured?.tools.isNullOrEmpty())
        assertTrue(result is com.irminsul.codex.domain.assistant.AssistantConversationResult.Failure)
        assertTrue((result as com.irminsul.codex.domain.assistant.AssistantConversationResult.Failure).message.contains("no tools are available"))
    }
    @Test
    fun optedInMemoryIncludesMatchingRecordsWithProvenance() = runTest {
        var captured: AssistantTransportRequest? = null
        val service = createService { request ->
            captured = request
            success()
        }

        service.send(listOf(AssistantConversationMessage.User("What did I decide?")), true)

        val sections = requireNotNull(captured).context!!.sections
        val memory = sections.single { it.section.name == "MEMORY" }
        assertEquals("AVAILABLE", memory.state.name)
        val records = memory.payload!!.fields["records"] as com.irminsul.codex.domain.model.StructuredData.ArrayValue
        val record = records.items.single() as com.irminsul.codex.domain.model.StructuredData.ObjectValue
        assertEquals("USER_PROVIDED", (record.fields["source_type"] as StructuredData.StringValue).value)
        assertEquals("What I decided", (record.fields["content"] as StructuredData.StringValue).value)
        assertEquals("memory.search", captured?.tools?.single()?.id)
        assertEquals(3, captured?.maxToolCalls)
    }

    @Test
    fun localMemoryFailureIsReportedAsFailedContextWithoutRecords() = runTest {
        var captured: AssistantTransportRequest? = null
        val service = createService(
            memoryRepository = FakeMemoryRepository(failSearch = true)
        ) { request ->
            captured = request
            success()
        }

        service.send(listOf(AssistantConversationMessage.User("Find my notes")), true)

        val memory = requireNotNull(captured).context!!.sections.single { it.section.name == "MEMORY" }
        assertEquals("FAILED", memory.state.name)
        assertEquals(null, memory.payload)
        assertTrue(memory.message!!.contains("no memory records were included"))
    }

    @Test
    fun optedInMemorySearchToolReturnsBoundedResultsToTheProvider() = runTest {
        val call = com.irminsul.codex.domain.assistant.AssistantToolCall(
            callId = "memory-search-1",
            toolId = "memory.search",
            arguments = StructuredData.ObjectValue(
                mapOf("query" to StructuredData.StringValue("decided"))
            )
        )
        var round = 0
        val service = createService { request ->
            round++
            if (round == 1) {
                assertEquals("memory.search", request.tools.single().id)
                AssistantTransportResult.Success(
                    AssistantTransportResponse(
                        AssistantConversationMessage.Assistant(toolCalls = listOf(call)),
                        AssistantTransportFinishReason.TOOL_CALLS
                    )
                )
            } else {
                val toolResult = request.messages.last() as AssistantConversationMessage.ToolResult
                assertEquals("memory.search", toolResult.toolId)
                assertEquals(AssistantToolDispatchStatus.SUCCESS, toolResult.outcome.status)
                val records = toolResult.outcome.output!!.fields["records"] as StructuredData.ArrayValue
                assertEquals(1, records.items.size)
                success()
            }
        }

        val result = service.send(
            listOf(AssistantConversationMessage.User("Find my decision")),
            includeRelevantLocalMemory = true
        )

        assertTrue(result is com.irminsul.codex.domain.assistant.AssistantConversationResult.Success)
        assertEquals(2, round)
        val activity = (result as com.irminsul.codex.domain.assistant.AssistantConversationResult.Success).messages
        assertTrue(activity.any { it is AssistantConversationMessage.ToolResult })
        assertEquals("Grounded answer", (activity.last() as AssistantConversationMessage.Assistant).text)
    }
    @Test
    fun knowledgeGraphIsIncludedOnlyWithSeparatePerTurnConsent() = runTest {
        var captured: AssistantTransportRequest? = null
        var repositoryReads = 0
        val knowledge = object : KnowledgeGraphRepository {
            private val entity = KnowledgeEntity(
                id = "project-irminsul",
                type = KnowledgeEntityType.PROJECT,
                name = "Irminsul project",
                description = "Personal assistant development",
                createdAtEpochMillis = 100,
                updatedAtEpochMillis = 100,
                provenance = KnowledgeProvenance(
                    sourceType = KnowledgeSourceType.USER_CONFIRMED,
                    sourceId = "user-capture",
                    capturedAtEpochMillis = 100
                )
            )
            private val relatedEntity = entity.copy(
                id = "concept-assistant",
                type = KnowledgeEntityType.CONCEPT,
                name = "Personal assistant",
                description = "A related concept",
            )
            private val relationship = com.irminsul.codex.domain.knowledge.KnowledgeRelationship(
                id = "edge-irminsul-assistant",
                fromEntityId = entity.id,
                toEntityId = relatedEntity.id,
                type = com.irminsul.codex.domain.knowledge.KnowledgeRelationshipType.RELATED_TO,
                status = com.irminsul.codex.domain.knowledge.KnowledgeRelationshipStatus.DISPUTED,
                provenance = entity.provenance,
                recordedAtEpochMillis = 100,
                validFromEpochMillis = 100
            )
            override suspend fun createEntity(entity: KnowledgeEntity) = Unit
            override suspend fun updateEntity(entity: KnowledgeEntity) = Unit
            override suspend fun getEntity(id: String): KnowledgeEntity? = null
            override suspend fun recentEntities(limit: Int): List<KnowledgeEntity> {
                repositoryReads++
                return listOf(entity, relatedEntity).take(limit)
            }
            override suspend fun deleteEntity(id: String) = Unit
            override suspend fun createRelationship(relationship: com.irminsul.codex.domain.knowledge.KnowledgeRelationship) = Unit
            override suspend fun updateRelationship(relationship: com.irminsul.codex.domain.knowledge.KnowledgeRelationship) = Unit
            override suspend fun getRelationship(id: String): com.irminsul.codex.domain.knowledge.KnowledgeRelationship? = null
            override suspend fun relationshipsForEntity(entityId: String) = emptyList<com.irminsul.codex.domain.knowledge.KnowledgeRelationship>()
            override suspend fun relationshipsBetween(fromEntityId: String, toEntityId: String) = emptyList<com.irminsul.codex.domain.knowledge.KnowledgeRelationship>()
            override suspend fun recentRelationships(limit: Int) = listOf(relationship).take(limit)
            override suspend fun deleteRelationship(id: String) = Unit
        }
        var knowledgeToolIssued = false
        val service = createService(knowledgeGraphRepository = knowledge) { request ->
            captured = request
            if (!knowledgeToolIssued && request.tools.any { it.id == "knowledge.search" }) {
                knowledgeToolIssued = true
                AssistantTransportResult.Success(
                    AssistantTransportResponse(
                        AssistantConversationMessage.Assistant(
                            toolCalls = listOf(
                                com.irminsul.codex.domain.assistant.AssistantToolCall(
                                    callId = "knowledge-search-1",
                                    toolId = "knowledge.search",
                                    arguments = StructuredData.ObjectValue(
                                        mapOf("query" to StructuredData.StringValue("Irminsul"))
                                    )
                                )
                            )
                        ),
                        AssistantTransportFinishReason.TOOL_CALLS
                    )
                )
            } else {
                val toolResult = request.messages.lastOrNull() as? AssistantConversationMessage.ToolResult
                if (toolResult != null) {
                    assertEquals("knowledge.search", toolResult.toolId)
                    assertEquals(AssistantToolDispatchStatus.SUCCESS, toolResult.outcome.status)
                    val entries = toolResult.outcome.output!!.fields["entries"] as StructuredData.ArrayValue
                    assertEquals(2, entries.items.size)
                    val entry = entries.items.first() as StructuredData.ObjectValue
                    assertEquals("project-irminsul", (entry.fields["id"] as StructuredData.StringValue).value)
                    val relationships = toolResult.outcome.output!!.fields["relationships"] as StructuredData.ArrayValue
                    assertEquals(1, relationships.items.size)
                    val edge = relationships.items.single() as StructuredData.ObjectValue
                    assertEquals("DISPUTED", (edge.fields["status"] as StructuredData.StringValue).value)
                }
                success()
            }
        }

        service.sendWithConfirmation(
            listOf(AssistantConversationMessage.User("Tell me about Irminsul")),
            includeRelevantLocalMemory = true,
            includeRelevantKnowledge = false
        ) { _, _ -> com.irminsul.codex.domain.assistant.AssistantToolConfirmation.NotProvided }
        assertEquals(0, repositoryReads)
        assertTrue(requireNotNull(captured).context!!.sections.any { it.section.name == "MEMORY" })
        assertTrue(requireNotNull(captured).context!!.sections.none { it.section.name == "KNOWLEDGE" })
        assertEquals(listOf("memory.search"), requireNotNull(captured).tools.map { it.id })

        captured = null
        val result = service.sendWithConfirmation(
            listOf(AssistantConversationMessage.User("Tell me about Irminsul")),
            includeRelevantLocalMemory = false,
            includeRelevantKnowledge = true
        ) { _, _ -> com.irminsul.codex.domain.assistant.AssistantToolConfirmation.NotProvided }

        val finalRequest = requireNotNull(captured)
        val section = finalRequest.context!!.sections.single { it.section.name == "KNOWLEDGE" }
        assertEquals("AVAILABLE", section.state.name)
        val entries = section.payload!!.fields["entries"] as StructuredData.ArrayValue
        assertEquals(2, entries.items.size)
        val entry = entries.items.first() as StructuredData.ObjectValue
        assertEquals("USER_CONFIRMED", (entry.fields["source_type"] as StructuredData.StringValue).value)
        // Context compilation and the separately invoked search tool each read the bounded entity window.
        assertEquals(2, repositoryReads)
        assertEquals(listOf("knowledge.search"), finalRequest.tools.map { it.id })
        assertTrue(knowledgeToolIssued)
        assertTrue(result is com.irminsul.codex.domain.assistant.AssistantConversationResult.Success)
    }

    @Test
    fun vaultIsNotReadWithoutItsIndependentPerTurnConsent() = runTest {
        var captured: AssistantTransportRequest? = null
        val vault = FakeVaultRepository()
        val retrieval = DefaultRetrievalService(listOf(VaultRetrievalProvider(vault)))
        val service = createService(retrievalService = retrieval) { request ->
            captured = request
            success()
        }

        service.sendWithConfirmation(
            listOf(AssistantConversationMessage.User("Find the architecture note")),
            includeRelevantLocalMemory = false,
            includeRelevantKnowledge = false,
            includeRelevantProjects = false,
            includeRelevantDocuments = false,
            includeRelevantConversations = false,
            includeRelevantVault = false
        ) { _, _ -> com.irminsul.codex.domain.assistant.AssistantToolConfirmation.NotProvided }

        assertEquals(0, vault.reads)
        assertTrue(requireNotNull(captured).context!!.sections.none { it.section.name == "VAULT" })
    }

    @Test
    fun optedInVaultRetrievalIncludesPathAndRevisionProvenance() = runTest {
        var captured: AssistantTransportRequest? = null
        val vault = FakeVaultRepository()
        val retrieval = DefaultRetrievalService(listOf(VaultRetrievalProvider(vault)))
        val service = createService(retrievalService = retrieval) { request ->
            captured = request
            success()
        }

        service.sendWithConfirmation(
            listOf(AssistantConversationMessage.User("Find the architecture note")),
            includeRelevantLocalMemory = false,
            includeRelevantKnowledge = false,
            includeRelevantProjects = false,
            includeRelevantDocuments = false,
            includeRelevantConversations = false,
            includeRelevantVault = true
        ) { _, _ -> com.irminsul.codex.domain.assistant.AssistantToolConfirmation.NotProvided }

        assertEquals(1, vault.reads)
        val section = requireNotNull(captured).context!!.sections.single { it.section.name == "VAULT" }
        assertEquals("LOCAL_VAULT", section.source.kind.name)
        val evidence = section.payload!!.fields["evidence"] as StructuredData.ArrayValue
        val item = evidence.items.single() as StructuredData.ObjectValue
        assertTrue((item.fields["provenance"] as StructuredData.StringValue).value.contains("Projects/architecture.md"))
        val payload = item.fields["source_payload"] as StructuredData.ObjectValue
        assertEquals("revision-1", (payload.fields["source_revision"] as StructuredData.StringValue).value)
    }

    @Test
    fun assistantRetrievesAllConsentEnabledSourcesInOneBoundedRequest() = runTest {
        var calls = 0
        var capturedQuery: RetrievalQuery? = null
        val retrieval = object : RetrievalService {
            override suspend fun retrieve(query: RetrievalQuery): RetrievalResponse {
                calls++
                capturedQuery = query
                val capturedAt = Instant.parse("2026-12-08T12:00:00Z")
                fun evidence(id: String, source: RetrievalSource) = RetrievalEvidence(
                    id = id,
                    source = source,
                    sourceRecordId = id,
                    title = "Evidence $id",
                    excerpt = "Synthetic evidence",
                    method = RetrievalMethod.LEXICAL,
                    score = 0.8f,
                    state = RetrievalEvidenceState.ACCEPTED,
                    capturedAt = capturedAt,
                    updatedAt = capturedAt,
                    provenance = "Synthetic integration test"
                )
                return RetrievalResponse(
                    query = query.text,
                    generatedAt = Instant.parse("2026-12-09T00:00:00Z"),
                    evidence = listOf(
                        evidence("memory-one", RetrievalSource.MEMORY),
                        evidence("conversation-one", RetrievalSource.CONVERSATIONS),
                        evidence("vault-one", RetrievalSource.VAULT)
                    ),
                    sourceOutcomes = query.allowedSources.map { source ->
                        val state = when (source) {
                            RetrievalSource.MEMORY,
                            RetrievalSource.CONVERSATIONS,
                            RetrievalSource.VAULT -> RetrievalSourceState.SEARCHED
                            RetrievalSource.KNOWLEDGE_GRAPH -> RetrievalSourceState.FAILED
                            RetrievalSource.PROJECTS -> RetrievalSourceState.UNAVAILABLE
                            RetrievalSource.DOCUMENTS -> RetrievalSourceState.SEARCHED
                            RetrievalSource.EXTERNAL_INTEGRATIONS -> RetrievalSourceState.UNAVAILABLE
                        }
                        RetrievalSourceOutcome(
                            source = source,
                            state = state,
                            message = if (state == RetrievalSourceState.FAILED) "Generic failure." else null
                        )
                    }
                )
            }
        }
        var capturedTransport: AssistantTransportRequest? = null
        val service = createService(retrievalService = retrieval, selectedDocumentIds = { setOf("test-selected-document") }) { request ->
            capturedTransport = request
            success()
        }

        service.sendWithConfirmation(
            listOf(AssistantConversationMessage.User("Find all related project decisions")),
            includeRelevantLocalMemory = true,
            includeRelevantKnowledge = true,
            includeRelevantProjects = true,
            includeRelevantDocuments = true,
            includeRelevantConversations = true,
            includeRelevantVault = true
        ) { _, _ -> com.irminsul.codex.domain.assistant.AssistantToolConfirmation.NotProvided }

        val expectedSources = setOf(
            RetrievalSource.MEMORY,
            RetrievalSource.KNOWLEDGE_GRAPH,
            RetrievalSource.PROJECTS,
            RetrievalSource.DOCUMENTS,
            RetrievalSource.CONVERSATIONS,
            RetrievalSource.VAULT
        )
        assertEquals(1, calls)
        assertEquals(expectedSources, requireNotNull(capturedQuery).allowedSources)
        assertEquals(30, capturedQuery?.limit)
        assertEquals(5, capturedQuery?.perSourceLimit)
        val sections = requireNotNull(capturedTransport).context!!.sections
            .map { it.section.name }.toSet()
        assertTrue(sections.containsAll(setOf("MEMORY", "KNOWLEDGE", "PROJECTS", "DOCUMENTS", "CONVERSATIONS", "VAULT")))
        val envelope = requireNotNull(capturedTransport).context!!
        assertEquals("AVAILABLE", envelope.sections.single { it.section.name == "MEMORY" }.state.name)
        assertEquals("FAILED", envelope.sections.single { it.section.name == "KNOWLEDGE" }.state.name)
        assertEquals("UNAVAILABLE", envelope.sections.single { it.section.name == "PROJECTS" }.state.name)
        assertEquals("MISSING", envelope.sections.single { it.section.name == "DOCUMENTS" }.state.name)
        assertEquals("AVAILABLE", envelope.sections.single { it.section.name == "CONVERSATIONS" }.state.name)
        assertEquals("AVAILABLE", envelope.sections.single { it.section.name == "VAULT" }.state.name)
        val memoryPayload = envelope.sections.single { it.section.name == "MEMORY" }.payload!!
        assertEquals(
            "balanced_reciprocal_rank_fusion",
            (memoryPayload.fields["ranking_strategy"] as StructuredData.StringValue).value
        )
        val memoryItem = (memoryPayload.fields["evidence"] as StructuredData.ArrayValue)
            .items.single() as StructuredData.ObjectValue
        assertEquals("1", (memoryItem.fields["global_rank"] as StructuredData.NumberValue).value)
        assertEquals("1", (memoryItem.fields["source_rank"] as StructuredData.NumberValue).value)
    }

    private class FakeVaultRepository : VaultRepository {
        var reads = 0
        private val file = VaultFile("vault-note-1", "architecture.md", "Projects/architecture.md", 80, 1, false)
        override suspend fun currentVault() = VaultLocation("content://tree/root", "Vault", true, false)
        override suspend fun selectVault(treeUri: String) = Unit
        override suspend fun clearVault() = Unit
        override suspend fun listMarkdownFiles() = listOf(file)
        override suspend fun listFolders(): List<VaultFolder> = emptyList()
        override suspend fun listAttachments(): List<VaultAttachment> = emptyList()
        override suspend fun readMarkdown(file: VaultFile): VaultNote {
            reads++
            return VaultNote(file, "# Architecture\\nThe architecture supports local retrieval.", "revision-1")
        }
        override suspend fun updateMarkdown(file: VaultFile, expectedRevision: String, content: String): VaultNote = error("Not used")
        override suspend fun createMarkdown(name: String, content: String, parentRelativePath: String): VaultFile = error("Not used")
        override suspend fun renameMarkdown(file: VaultFile, expectedRevision: String, newName: String): VaultFile = error("Not used")
        override suspend fun deleteMarkdown(file: VaultFile, expectedRevision: String) = error("Not used")
    }

    private suspend fun createService(
        memoryRepository: MemoryRepository = FakeMemoryRepository(),
        knowledgeGraphRepository: KnowledgeGraphRepository? = null,
        retrievalService: RetrievalService? = null,
        projectRepository: ProjectRepository? = null,
        enableSharedCapabilityTools: Boolean = false,
        capabilityGrantRepository: AssistantCapabilityGrantRepository? = null,
        mcpServerRepository: AssistantMcpServerRepository? = null,
        mcpServerTransport: AssistantMcpServerTransport? = null,
        provideDurableExecution: Boolean = true,
        selectedDocumentIds: () -> Set<String> = { emptySet() },
        onPersistenceCreated: suspend (FakeAgentRepository, FakeAgentExecutionJournal) -> Unit = { _, _ -> },
        clock: Clock = Clock.systemUTC(),
        transport: suspend (AssistantTransportRequest) -> AssistantTransportResult
    ): AssistantConversationServiceImpl {
        val settings = FakeProviderSettings()
        val credentials = FakeCredentials()
        val factory = AssistantTransportFactory { _, _, _, authorizer ->
            AssistantTransport {
                assertTrue(authorizer.authorize() is AssistantExecutionAuthorization.Allowed)
                transport(it)
            }
        }
        val agentRepository = FakeAgentRepository()
        val executionJournal = FakeAgentExecutionJournal(agentRepository)
        onPersistenceCreated(agentRepository, executionJournal)
        return AssistantConversationServiceImpl(
            settings,
            credentials,
            memoryRepository,
            factory,
            clock = clock,
            knowledgeGraphRepository = knowledgeGraphRepository,
            retrievalService = retrievalService,
            projectRepository = projectRepository,
            enableSharedCapabilityTools = enableSharedCapabilityTools,
            capabilityGrantRepository = capabilityGrantRepository,
            mcpServerRepository = mcpServerRepository,
            mcpServerTransport = mcpServerTransport,
            executionJournal = executionJournal.takeIf { provideDurableExecution },
            agentRepository = agentRepository.takeIf { provideDurableExecution },
            selectedDocumentIds = selectedDocumentIds
        )
    }

    private class MutableClock(var nowEpochMillis: Long) : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId): Clock = this
        override fun instant() = Instant.ofEpochMilli(nowEpochMillis)
        override fun millis() = nowEpochMillis
    }

    private class FakeAgentRepository : AgentRepository {
        private val agents = linkedMapOf<String, AgentProfile>()
        private val runs = linkedMapOf<String, AgentRun>()
        var onRunStarted: suspend (AgentRun) -> Unit = {}
        override suspend fun createAgent(agent: AgentProfile) { check(agents.putIfAbsent(agent.id, agent) == null) }
        override suspend fun updateAgent(agent: AgentProfile) { check(agent.id in agents); agents[agent.id] = agent }
        override suspend fun getAgent(id: String) = agents[id]
        override suspend fun listAgents(limit: Int) = agents.values.take(limit)
        override suspend fun deleteAgent(id: String) { agents.remove(id) }
        override suspend fun createRun(run: AgentRun) { check(runs.putIfAbsent(run.id, run) == null) }
        override suspend fun updateRun(run: AgentRun) {
            val previous = runs[run.id] ?: error("Missing run.")
            AgentRunTransition.validate(previous, run)
            runs[run.id] = run
            if (run.status == AgentRunStatus.RUNNING && previous.status != AgentRunStatus.RUNNING) {
                onRunStarted(run)
            }
        }
        override suspend fun listRuns(agentId: String?, limit: Int) =
            runs.values.filter { agentId == null || it.agentId == agentId }.take(limit)
    }

    private class FakeAgentExecutionJournal(
        private val runs: AgentRepository
    ) : AgentExecutionJournal, AgentRunOwnershipRepository {
        private val steps = linkedMapOf<String, AgentExecutionStep>()
        private val leases = linkedMapOf<String, AgentRunLease>()
        private val generations = linkedMapOf<String, Long>()
        var ownedRunUpdateCount = 0
        val ownedRunUpdateCountsByRun = linkedMapOf<String, Int>()
        override suspend fun createStepOwned(step: AgentExecutionStep, lease: AgentRunLease, nowEpochMillis: Long) {
            check(isCurrentRunOwner(lease, nowEpochMillis))
            createStep(step)
        }
        override suspend fun updateStepOwned(step: AgentExecutionStep, lease: AgentRunLease, nowEpochMillis: Long) {
            check(isCurrentRunOwner(lease, nowEpochMillis))
            updateStep(step)
        }
        override suspend fun claimRunOwnership(
            runId: String, ownerToken: String, nowEpochMillis: Long, leaseDurationMillis: Long
        ): AgentRunLease? {
            val run = getRun(runId) ?: return null
            if (run.status !in setOf(
                    AgentRunStatus.QUEUED,
                    AgentRunStatus.RUNNING,
                    AgentRunStatus.FAILED,
                    AgentRunStatus.INTERRUPTED,
                    AgentRunStatus.LEASE_EXPIRED
                )
            ) return null
            if (leases[runId]?.expiresAtEpochMillis?.let { it > nowEpochMillis } == true) return null
            val generation = (generations[runId] ?: 0L) + 1
            generations[runId] = generation
            return AgentRunLease(runId, ownerToken, generation, nowEpochMillis, nowEpochMillis,
                Math.addExact(nowEpochMillis, leaseDurationMillis)).also { leases[runId] = it }
        }
        override suspend fun renewRunOwnership(
            lease: AgentRunLease, nowEpochMillis: Long, leaseDurationMillis: Long
        ): AgentRunLease? {
            val current = leases[lease.runId] ?: return null
            if (current.ownerToken != lease.ownerToken || current.fencingGeneration != lease.fencingGeneration ||
                current.heartbeatAtEpochMillis != lease.heartbeatAtEpochMillis ||
                current.expiresAtEpochMillis <= nowEpochMillis) return null
            return current.copy(heartbeatAtEpochMillis = nowEpochMillis,
                expiresAtEpochMillis = Math.addExact(nowEpochMillis, leaseDurationMillis)).also { leases[lease.runId] = it }
        }
        override suspend fun releaseRunOwnership(lease: AgentRunLease, releasedAtEpochMillis: Long): Boolean {
            require(releasedAtEpochMillis >= lease.heartbeatAtEpochMillis)
            val current = leases[lease.runId] ?: return false
            if (current.ownerToken != lease.ownerToken || current.fencingGeneration != lease.fencingGeneration ||
                current.heartbeatAtEpochMillis != lease.heartbeatAtEpochMillis ||
                current.expiresAtEpochMillis <= releasedAtEpochMillis) return false
            leases.remove(lease.runId)
            return true
        }
        override suspend fun updateRunOwned(run: AgentRun, lease: AgentRunLease, nowEpochMillis: Long): Boolean {
            if (!isCurrentRunOwner(lease, nowEpochMillis)) return false
            ownedRunUpdateCount++
            ownedRunUpdateCountsByRun[run.id] = (ownedRunUpdateCountsByRun[run.id] ?: 0) + 1
            runs.updateRun(run)
            if (run.status in setOf(
                    AgentRunStatus.COMPLETED,
                    AgentRunStatus.FAILED,
                    AgentRunStatus.CANCELLED,
                    AgentRunStatus.INTERRUPTED,
                    AgentRunStatus.LEASE_EXPIRED
                )
            ) releaseTerminalRunOwnership(run.id, nowEpochMillis)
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
        override suspend fun createStep(step: AgentExecutionStep) {
            check(runs.listRuns(limit = AgentRepository.MAX_PAGE_SIZE).any {
                it.id == step.runId && it.status == AgentRunStatus.RUNNING
            })
            check(steps.values.none { it.runId == step.runId && it.sequence == step.sequence })
            check(steps.values.none { it.runId == step.runId && it.toolCallId == step.toolCallId })
            check(steps.values.none { it.idempotencyKey == step.idempotencyKey })
            steps[step.id] = step
        }
        override suspend fun updateStep(step: AgentExecutionStep) {
            val previous = steps[step.id] ?: error("Missing step.")
            AgentExecutionStepTransition.validate(previous, step)
            steps[step.id] = step
        }
        override suspend fun getStep(id: String) = steps[id]
        override suspend fun listSteps(runId: String, limit: Int) =
            steps.values.filter { it.runId == runId }.sortedBy { it.sequence }.take(limit)
        override suspend fun getRun(runId: String) = runs.listRuns(limit = AgentRepository.MAX_PAGE_SIZE).firstOrNull { it.id == runId }
        override suspend fun recoverInterruptedSteps(runId: String, recoveredAtEpochMillis: Long) = Unit
    }

    private fun coreGrant() = AssistantCapabilityGrant(
        capabilityId = "builtin.irminsul-core",
        manifestVersion = "1",
        permissions = setOf(
            AssistantCapabilityPermission.LOCAL_READ,
            AssistantCapabilityPermission.LOCAL_WRITE
        )
    )

    private class FakeMcpServerRepository(
        var configuration: AssistantMcpServerConfiguration
    ) : AssistantMcpServerRepository {
        override suspend fun list() = listOf(configuration)
        override suspend fun save(configuration: AssistantMcpServerConfiguration) {
            this.configuration = configuration
        }
        override suspend fun delete(serverId: String) {
            if (configuration.serverId == serverId) {
                configuration = configuration.copy(enabled = false)
            }
        }
    }

    private class FakeMcpTransport : AssistantMcpServerTransport {
        var calls = 0
        override suspend fun connect(configuration: AssistantMcpServerConfiguration) =
            AssistantMcpConnectionResult.Connected
        override suspend fun disconnect(serverId: String) = Unit
        override suspend fun listTools(serverId: String) = listOf(
            AssistantMcpRemoteTool(
                name = "update_record",
                description = "Update a remote record.",
                inputSchema = StructuredData.ObjectValue(
                    mapOf(
                        "type" to StructuredData.StringValue("object"),
                        "properties" to StructuredData.ObjectValue(emptyMap()),
                        "additionalProperties" to StructuredData.BooleanValue(false)
                    )
                )
            )
        )
        override suspend fun callTool(
            serverId: String,
            toolName: String,
            arguments: StructuredData.ObjectValue
        ): AssistantMcpToolResult {
            calls++
            return AssistantMcpToolResult(listOf("unexpected"))
        }
    }

    private class FakeCapabilityGrantRepository(
        var grant: AssistantCapabilityGrant? = null
    ) : AssistantCapabilityGrantRepository {
        var loadCount = 0
        override suspend fun loadAll(): List<AssistantCapabilityGrant> {
            loadCount++
            return listOfNotNull(grant)
        }
        override suspend fun save(grant: AssistantCapabilityGrant) {
            this.grant = grant
        }
        override suspend fun revoke(capabilityId: String) {
            if (grant?.capabilityId == capabilityId) grant = null
        }
    }

    private fun success() = AssistantTransportResult.Success(
        AssistantTransportResponse(
            AssistantConversationMessage.Assistant("Grounded answer"),
            AssistantTransportFinishReason.COMPLETED
        )
    )

    private class FakeProviderSettings : AssistantProviderSettingsRepository {
        private val configuration = AssistantProviderConfiguration(
            endpoint = AssistantProviderConfiguration.DEFAULT_ENDPOINT,
            model = "test-model"
        )
        override suspend fun loadConfiguration() = configuration
        override suspend fun hasCurrentConsent(configuration: AssistantProviderConfiguration) = true
        override suspend fun saveConfiguration(configuration: AssistantProviderConfiguration) = Unit
        override suspend fun grantConsent(configuration: AssistantProviderConfiguration) = Unit
        override suspend fun revokeConsent() = Unit
    }

    private class FakeCredentials : AssistantProviderCredentialRepository {
        override suspend fun getApiKey(providerId: String) = "test-credential"
        override suspend fun hasApiKey(providerId: String) = true
        override suspend fun saveApiKey(providerId: String, apiKey: String) = Unit
        override suspend fun clearApiKey(providerId: String) = Unit
    }


    private class FakeConversationRepository : AssistantConversationRepository {
        var reads = 0
        override suspend fun recentMessages(limit: Int): List<StoredAssistantConversationMessage> {
            reads++
            return listOf(
                StoredAssistantConversationMessage(
                    conversationId = "conversation-1",
                    conversationTitle = "Architecture decisions",
                    message = StoredAssistantMessage(
                        id = "user-decision",
                        role = StoredAssistantMessageRole.USER,
                        text = "We selected encrypted architecture decision records.",
                        createdAtEpochMillis = 100,
                        state = StoredAssistantMessageState.COMPLETE
                    )
                ),
                StoredAssistantConversationMessage(
                    conversationId = "conversation-1",
                    conversationTitle = "Architecture decisions",
                    message = StoredAssistantMessage(
                        id = "assistant-response",
                        role = StoredAssistantMessageRole.ASSISTANT,
                        text = "The architecture decision uses a bounded retrieval provider.",
                        createdAtEpochMillis = 200,
                        state = StoredAssistantMessageState.COMPLETE
                    )
                )
            ).take(limit)
        }
        override suspend fun create(title: String, createdAtEpochMillis: Long): StoredAssistantConversation = error("Not used")
        override suspend fun append(conversationId: String, message: StoredAssistantMessage): StoredAssistantConversationDetail = error("Not used")
        override suspend fun updateMessageState(conversationId: String, messageId: String, state: StoredAssistantMessageState, updatedAtEpochMillis: Long): StoredAssistantConversationDetail = error("Not used")
        override suspend fun finishTurn(conversationId: String, userMessageId: String, terminalMessages: List<StoredAssistantMessage>, userMessageState: StoredAssistantMessageState, finishedAtEpochMillis: Long): StoredAssistantConversationDetail = error("Not used")
        override suspend fun list(): List<StoredAssistantConversation> = error("Not used")
        override suspend fun get(conversationId: String): StoredAssistantConversationDetail? = error("Not used")
        override suspend fun delete(conversationId: String) = error("Not used")
    }

    private class FakeDocumentRepository : DocumentRepository {
        var searchReads = 0
        private val document = DocumentRecord(
            id = "document-architecture",
            title = "architecture.md",
            mediaType = "text/markdown",
            sourceUri = "content://provider/document/1",
            importedAtEpochMillis = 1_000,
            originalByteCount = 120,
            passages = listOf(DocumentPassage(0, "Architecture notes describe the encrypted retrieval design."))
        )

        override suspend fun save(document: DocumentRecord) = Unit
        override suspend fun get(id: String): DocumentRecord? = document.takeIf { it.id == id }
        override suspend fun recent(limit: Int): List<DocumentRecord> = listOf(document).take(limit)
        override suspend fun search(query: String, limit: Int): List<DocumentSearchResult> {
            searchReads++
            return listOf(DocumentSearchResult(document, document.passages.single(), 1f)).take(limit)
        }
        override suspend fun delete(id: String) = Unit
    }

    private class RecordingProjectRepository : ProjectRepository {
        val projects = linkedMapOf<String, Project>()
        private val tasks = linkedMapOf<String, ProjectTask>()

        override suspend fun createProject(project: Project) { projects[project.id] = project }
        override suspend fun updateProject(project: Project) { projects[project.id] = project }
        override suspend fun getProject(id: String): Project? = projects[id]
        override suspend fun recentProjects(limit: Int): List<Project> = projects.values.take(limit)
        override suspend fun deleteProject(id: String) { projects.remove(id) }
        override suspend fun createTask(task: ProjectTask) { tasks[task.id] = task }
        override suspend fun updateTask(task: ProjectTask) { tasks[task.id] = task }
        override suspend fun getTask(id: String): ProjectTask? = tasks[id]
        override suspend fun tasksForProject(projectId: String, limit: Int): List<ProjectTask> =
            tasks.values.filter { it.projectId == projectId }.take(limit)
        override suspend fun deleteTask(id: String) { tasks.remove(id) }
    }

    private class FakeProjectRepository : ProjectRepository {
        var projectReads = 0
        private val project = Project(
            id = "project-workspace",
            name = "Personal workspace",
            description = "Weekly planning",
            createdAtEpochMillis = 100,
            updatedAtEpochMillis = 100
        )
        private val task = ProjectTask(
            id = "task-graph-index",
            projectId = project.id,
            title = "Build graph index",
            description = "Implement the local retrieval index",
            priority = ProjectTaskPriority.HIGH,
            status = ProjectTaskStatus.IN_PROGRESS,
            createdAtEpochMillis = 100,
            updatedAtEpochMillis = 100
        )

        override suspend fun createProject(project: Project) = Unit
        override suspend fun updateProject(project: Project) = Unit
        override suspend fun getProject(id: String): Project? = project.takeIf { it.id == id }
        override suspend fun recentProjects(limit: Int): List<Project> {
            projectReads++
            return listOf(project).take(limit)
        }
        override suspend fun deleteProject(id: String) = Unit
        override suspend fun createTask(task: ProjectTask) = Unit
        override suspend fun updateTask(task: ProjectTask) = Unit
        override suspend fun getTask(id: String): ProjectTask? = task.takeIf { it.id == id }
        override suspend fun tasksForProject(projectId: String, limit: Int): List<ProjectTask> =
            listOf(task).filter { it.projectId == projectId }.take(limit)
        override suspend fun deleteTask(id: String) = Unit
    }

    private class FakeMemoryRepository(
        private val failSearch: Boolean = false
    ) : MemoryRepository {
        private val record = MemoryRecord(
            id = "assistant-context-record",
            category = MemoryCategory.DECISION,
            content = "What I decided",
            createdAtEpochMillis = 100,
            updatedAtEpochMillis = 100,
            provenance = MemoryProvenance(
                sourceType = MemorySourceType.USER_PROVIDED,
                sourceId = "assistant-test",
                capturedAtEpochMillis = 100
            )
        )

        override suspend fun create(record: MemoryRecord) = Unit
        override suspend fun get(id: String): MemoryRecord? = null
        override suspend fun recent(limit: Int): List<MemoryRecord> = listOf(record).take(limit)
        override suspend fun search(query: String, limit: Int): List<MemoryRecord> {
            check(!failSearch) { "simulated local search failure" }
            return listOf(record).take(limit)
        }
        override suspend fun exportAll(): List<MemoryRecord> = listOf(record)
        override suspend fun importAll(records: List<MemoryRecord>) = Unit
        override suspend fun appendRevision(
            id: String,
            expectedRevision: Int,
            content: String,
            recordedAtEpochMillis: Long,
            provenance: MemoryProvenance
        ): MemoryRecord = record.appendRevision(content, recordedAtEpochMillis, provenance)
    }
}
