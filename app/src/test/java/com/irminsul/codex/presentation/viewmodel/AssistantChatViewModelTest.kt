package com.irminsul.codex.presentation.viewmodel

import com.irminsul.codex.domain.assistant.AssistantConversationMessage
import com.irminsul.codex.domain.assistant.AssistantConversationService
import com.irminsul.codex.domain.assistant.AssistantConversationResult
import com.irminsul.codex.domain.assistant.AssistantToolCall
import com.irminsul.codex.domain.assistant.AssistantToolConfirmation
import com.irminsul.codex.domain.assistant.AssistantToolDispatchResult
import com.irminsul.codex.domain.assistant.AssistantToolDispatchStatus
import com.irminsul.codex.domain.assistant.AssistantToolExecutionTrace
import com.irminsul.codex.domain.assistant.AssistantTransportRequest
import com.irminsul.codex.domain.model.StructuredData
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class AssistantChatViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var service: FakeConversationService
    private lateinit var viewModel: AssistantChatViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        service = FakeConversationService()
        viewModel = AssistantChatViewModel(service)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun streamingDeltasAppearDuringRequestAndAreReplacedByFinalMessage() = runTest(dispatcher) {
        service.streamDeltas = listOf("The answer ", "is forty-two.")
        service.responseGate = CompletableDeferred()
        viewModel.updateDraft("What is the answer?")
        viewModel.send()
        runCurrent()

        assertEquals("The answer is forty-two.", viewModel.uiState.value.streamingText)
        assertEquals(1, viewModel.uiState.value.messages.size)

        service.responseGate?.complete(
            AssistantConversationResult.Success(
                listOf(AssistantConversationMessage.Assistant("The answer is forty-two."))
            )
        )
        advanceUntilIdle()

        assertEquals("", viewModel.uiState.value.streamingText)
        assertEquals(2, viewModel.uiState.value.messages.size)
        assertEquals(
            "The answer is forty-two.",
            (viewModel.uiState.value.messages.last() as AssistantConversationMessage.Assistant).text
        )
    }

    @Test
    fun successfulTurnAppendsAssistantResponseAndClearsDraft() = runTest(dispatcher) {
        viewModel.updateDraft("  Hello Irminsul  ")
        viewModel.send()
        advanceUntilIdle()

        assertEquals("", viewModel.uiState.value.draft)
        assertEquals(false, viewModel.uiState.value.isSending)
        assertEquals(
            listOf(
                AssistantConversationMessage.User("Hello Irminsul"),
                AssistantConversationMessage.Assistant("Hello. How can I help?")
            ),
            viewModel.uiState.value.messages
        )
        assertEquals(false, service.lastIncludeMemory)
    }

    @Test
    fun selectedLocalMemoryOptionIsPassedToConversationService() = runTest(dispatcher) {
        viewModel.setIncludeRelevantLocalMemory(true)
        viewModel.updateDraft("What did I decide?")
        viewModel.send()
        advanceUntilIdle()

        assertTrue(service.lastIncludeMemory)
        assertFalse(viewModel.uiState.value.includeRelevantLocalMemory)
        assertEquals("What did I decide?", (service.lastMessages.single() as AssistantConversationMessage.User).text)
    }

    @Test
    fun projectConsentIsPassedSeparatelyAndResetAfterTheTurn() = runTest(dispatcher) {
        viewModel.setIncludeRelevantProjects(true)
        viewModel.updateDraft("What is next in my projects?")
        viewModel.send()
        advanceUntilIdle()

        assertTrue(service.lastIncludeProjects)
        assertFalse(service.lastIncludeMemory)
        assertFalse(service.lastIncludeKnowledge)
        assertFalse(viewModel.uiState.value.includeRelevantProjects)
        assertFalse(viewModel.uiState.value.includeRelevantConversations)
    }

    @Test
    fun documentConsentIsPassedSeparatelyAndResetAfterTheTurn() = runTest(dispatcher) {
        viewModel.setIncludeRelevantDocuments(true)
        viewModel.updateDraft("Find the project notes in my documents")
        viewModel.send()
        advanceUntilIdle()

        assertTrue(service.lastIncludeDocuments)
        assertFalse(service.lastIncludeMemory)
        assertFalse(service.lastIncludeKnowledge)
        assertFalse(service.lastIncludeProjects)
        assertFalse(viewModel.uiState.value.includeRelevantDocuments)
        assertFalse(viewModel.uiState.value.includeRelevantConversations)
    }

    @Test
    fun conversationConsentIsPassedSeparatelyAndResetAfterTheTurn() = runTest(dispatcher) {
        viewModel.setIncludeRelevantConversations(true)
        viewModel.updateDraft("Find the earlier architecture discussion")
        viewModel.send()
        advanceUntilIdle()

        assertTrue(service.lastIncludeConversations)
        assertFalse(service.lastIncludeMemory)
        assertFalse(service.lastIncludeKnowledge)
        assertFalse(service.lastIncludeProjects)
        assertFalse(service.lastIncludeDocuments)
        assertFalse(viewModel.uiState.value.includeRelevantConversations)
    }

    @Test
    fun startingANewConversationClearsAllSourceConsents() = runTest(dispatcher) {
        viewModel.setIncludeRelevantLocalMemory(true)
        viewModel.setIncludeRelevantKnowledge(true)
        viewModel.setIncludeRelevantProjects(true)
        viewModel.setIncludeRelevantDocuments(true)
        viewModel.setIncludeRelevantConversations(true)

        viewModel.startNewConversation()

        assertFalse(viewModel.uiState.value.includeRelevantLocalMemory)
        assertFalse(viewModel.uiState.value.includeRelevantKnowledge)
        assertFalse(viewModel.uiState.value.includeRelevantProjects)
        assertFalse(viewModel.uiState.value.includeRelevantDocuments)
    }

    @Test
    fun cancellingActiveRequestStopsSendingAndPreservesUserMessage() = runTest(dispatcher) {
        service.responseGate = CompletableDeferred()
        viewModel.updateDraft("Please stop this request")
        viewModel.send()
        runCurrent()

        assertTrue(viewModel.uiState.value.isSending)
        assertEquals(
            "Please stop this request",
            (viewModel.uiState.value.messages.single() as AssistantConversationMessage.User).text
        )

        viewModel.cancelSend()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isSending)
        assertEquals(1, viewModel.uiState.value.messages.size)
        assertTrue(viewModel.uiState.value.error.orEmpty().contains("Request stopped"))
    }

    @Test
    fun providerFailurePreservesUserMessageAndShowsSafeFailure() = runTest(dispatcher) {
        service.result = AssistantConversationResult.Failure("The AI provider could not be reached.")
        viewModel.updateDraft("Keep this message")
        viewModel.send()
        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.messages.size)
        assertEquals("Keep this message", (viewModel.uiState.value.messages.single() as AssistantConversationMessage.User).text)
        assertEquals("The AI provider could not be reached.", viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.isSending)
    }

    @Test
    fun toolProposalIsNeverExecutedByTheChatSurface() = runTest(dispatcher) {
        service.result = AssistantConversationResult.Failure(
            "The provider proposed a tool call, but no tools are available for this turn.",
            listOf(
                AssistantConversationMessage.Assistant(
                    toolCalls = listOf(
                        AssistantToolCall(
                            callId = "call-1",
                            toolId = "unregistered.action",
                            arguments = StructuredData.ObjectValue(emptyMap())
                        )
                    )
                )
            )
        )
        viewModel.updateDraft("Do something")
        viewModel.send()
        advanceUntilIdle()

        assertEquals(2, viewModel.uiState.value.messages.size)
        assertTrue(viewModel.uiState.value.messages.last() is AssistantConversationMessage.Assistant)
        assertNotNull(viewModel.uiState.value.error)
        assertTrue(viewModel.uiState.value.error!!.contains("no tools are available"))
    }

    @Test
    fun consequentialToolWaitsForExactUserApprovalBeforeContinuing() = runTest(dispatcher) {
        val call = AssistantToolCall(
            callId = "delete-note-1",
            toolId = "memory.delete",
            arguments = StructuredData.ObjectValue(
                mapOf("recordId" to StructuredData.StringValue("record-7"))
            )
        )
        service.confirmationCall = call
        service.confirmationPreview = AssistantToolDispatchResult(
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

        viewModel.updateDraft("Delete that note")
        viewModel.send()
        runCurrent()

        assertTrue(viewModel.uiState.value.isSending)
        assertEquals("memory.delete", viewModel.uiState.value.pendingToolConfirmation?.toolId)
        assertEquals(
            "Permanently delete the selected memory record.",
            viewModel.uiState.value.pendingToolConfirmation?.summary
        )
        assertEquals(null, service.lastConfirmation)

        viewModel.respondToToolConfirmation(approved = true)
        advanceUntilIdle()

        assertEquals(AssistantToolConfirmation.Approved(call.callId, call.arguments), service.lastConfirmation)
        assertEquals(null, viewModel.uiState.value.pendingToolConfirmation)
        assertFalse(viewModel.uiState.value.isSending)
    }

    @Test
    fun denyingConsequentialToolPassesExactDenialAndDoesNotApproveIt() = runTest(dispatcher) {
        val call = AssistantToolCall(
            callId = "publish-1",
            toolId = "project.publish",
            arguments = StructuredData.ObjectValue(emptyMap())
        )
        service.confirmationCall = call
        service.confirmationPreview = AssistantToolDispatchResult(
            status = AssistantToolDispatchStatus.CONFIRMATION_REQUIRED,
            message = "Review and confirm this action before it can run.",
            trace = AssistantToolExecutionTrace(
                callId = call.callId,
                toolId = call.toolId,
                status = AssistantToolDispatchStatus.CONFIRMATION_REQUIRED,
                completedAt = Instant.parse("2026-12-07T00:00:00Z")
            ),
            confirmationSummary = "Publish the project update."
        )

        viewModel.updateDraft("Publish it")
        viewModel.send()
        runCurrent()
        viewModel.respondToToolConfirmation(approved = false)
        advanceUntilIdle()

        assertEquals(AssistantToolConfirmation.Denied(call.callId, call.arguments), service.lastConfirmation)
        assertEquals(null, viewModel.uiState.value.pendingToolConfirmation)
        assertFalse(viewModel.uiState.value.isSending)
    }

    @Test
    fun messageHistoryIsBoundedToTransportLimit() = runTest(dispatcher) {
        repeat(AssistantTransportRequest.MAX_MESSAGES + 3) { index ->
            viewModel.updateDraft("Message $index")
            viewModel.send()
            advanceUntilIdle()
        }

        assertTrue(service.lastMessages.size <= AssistantTransportRequest.MAX_MESSAGES)
        assertTrue(service.lastMessages.last() is AssistantConversationMessage.User)
    }

    private class FakeConversationService : AssistantConversationService {
        var lastMessages: List<AssistantConversationMessage> = emptyList()
        var lastIncludeMemory: Boolean = false
        var lastIncludeKnowledge: Boolean = false
        var lastIncludeProjects: Boolean = false
        var lastIncludeDocuments: Boolean = false
        var lastIncludeConversations: Boolean = false
        var result: AssistantConversationResult = AssistantConversationResult.Success(
            listOf(AssistantConversationMessage.Assistant("Hello. How can I help?"))
        )
        var confirmationCall: AssistantToolCall? = null
        var confirmationPreview: AssistantToolDispatchResult? = null
        var lastConfirmation: AssistantToolConfirmation? = null
        var responseGate: CompletableDeferred<AssistantConversationResult>? = null
        var streamDeltas: List<String> = emptyList()

        override suspend fun sendWithConfirmationStreaming(
            messages: List<AssistantConversationMessage>,
            includeRelevantLocalMemory: Boolean,
            includeRelevantKnowledge: Boolean,
            includeRelevantProjects: Boolean,
            includeRelevantDocuments: Boolean,
            includeRelevantConversations: Boolean,
            includeRelevantVault: Boolean,
            onTextDelta: (String) -> Unit,
            confirmationProvider: suspend (
                call: AssistantToolCall,
                preview: AssistantToolDispatchResult
            ) -> AssistantToolConfirmation
        ): AssistantConversationResult {
            streamDeltas.forEach(onTextDelta)
            return sendWithConfirmation(
                messages,
                includeRelevantLocalMemory,
                includeRelevantKnowledge,
                includeRelevantProjects,
                includeRelevantDocuments,
                includeRelevantConversations,
                confirmationProvider
            )
        }

        override suspend fun sendWithConfirmation(
            messages: List<AssistantConversationMessage>,
            includeRelevantLocalMemory: Boolean,
            includeRelevantKnowledge: Boolean,
            includeRelevantProjects: Boolean,
            includeRelevantDocuments: Boolean,
            includeRelevantConversations: Boolean,
            confirmationProvider: suspend (
                call: AssistantToolCall,
                preview: AssistantToolDispatchResult
            ) -> AssistantToolConfirmation
        ): AssistantConversationResult {
            lastMessages = messages
            lastIncludeMemory = includeRelevantLocalMemory
            lastIncludeKnowledge = includeRelevantKnowledge
            lastIncludeProjects = includeRelevantProjects
            lastIncludeDocuments = includeRelevantDocuments
            lastIncludeConversations = includeRelevantConversations
            val call = confirmationCall
            if (call != null) {
                lastConfirmation = confirmationProvider(call, requireNotNull(confirmationPreview))
            }
            return responseGate?.await() ?: result
        }

        override suspend fun sendWithConfirmation(
            messages: List<AssistantConversationMessage>,
            includeRelevantLocalMemory: Boolean,
            includeRelevantKnowledge: Boolean,
            includeRelevantProjects: Boolean,
            includeRelevantDocuments: Boolean,
            confirmationProvider: suspend (
                call: AssistantToolCall,
                preview: AssistantToolDispatchResult
            ) -> AssistantToolConfirmation
        ): AssistantConversationResult {
            lastMessages = messages
            lastIncludeMemory = includeRelevantLocalMemory
            lastIncludeKnowledge = includeRelevantKnowledge
            lastIncludeProjects = includeRelevantProjects
            lastIncludeDocuments = includeRelevantDocuments
            val call = confirmationCall
            if (call != null) {
                lastConfirmation = confirmationProvider(call, requireNotNull(confirmationPreview))
            }
            return result
        }

        override suspend fun sendWithConfirmation(
            messages: List<AssistantConversationMessage>,
            includeRelevantLocalMemory: Boolean,
            includeRelevantKnowledge: Boolean,
            includeRelevantProjects: Boolean,
            confirmationProvider: suspend (
                call: AssistantToolCall,
                preview: AssistantToolDispatchResult
            ) -> AssistantToolConfirmation
        ): AssistantConversationResult {
            lastMessages = messages
            lastIncludeMemory = includeRelevantLocalMemory
            lastIncludeKnowledge = includeRelevantKnowledge
            lastIncludeProjects = includeRelevantProjects
            val call = confirmationCall
            if (call != null) {
                lastConfirmation = confirmationProvider(call, requireNotNull(confirmationPreview))
            }
            return responseGate?.await() ?: result
        }

        override suspend fun sendWithConfirmation(
            messages: List<AssistantConversationMessage>,
            includeRelevantLocalMemory: Boolean,
            confirmationProvider: suspend (
                call: AssistantToolCall,
                preview: AssistantToolDispatchResult
            ) -> AssistantToolConfirmation
        ): AssistantConversationResult {
            lastMessages = messages
            lastIncludeMemory = includeRelevantLocalMemory
            val call = confirmationCall
            if (call != null) {
                lastConfirmation = confirmationProvider(call, requireNotNull(confirmationPreview))
            }
            return result
        }

        override suspend fun send(
            messages: List<AssistantConversationMessage>,
            includeRelevantLocalMemory: Boolean
        ): AssistantConversationResult {
            lastMessages = messages
            lastIncludeMemory = includeRelevantLocalMemory
            return result
        }
    }
}
