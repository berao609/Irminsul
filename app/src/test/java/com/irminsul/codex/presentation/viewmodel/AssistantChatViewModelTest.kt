package com.irminsul.codex.presentation.viewmodel

import com.irminsul.codex.domain.assistant.AssistantConversationMessage
import com.irminsul.codex.domain.assistant.AssistantConversationService
import com.irminsul.codex.domain.assistant.AssistantToolCall
import com.irminsul.codex.domain.assistant.AssistantTransportFailure
import com.irminsul.codex.domain.assistant.AssistantTransportFailureKind
import com.irminsul.codex.domain.assistant.AssistantTransportFinishReason
import com.irminsul.codex.domain.assistant.AssistantTransportRequest
import com.irminsul.codex.domain.assistant.AssistantTransportResponse
import com.irminsul.codex.domain.assistant.AssistantTransportResult
import com.irminsul.codex.domain.model.StructuredData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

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
    fun providerFailurePreservesUserMessageAndShowsSafeFailure() = runTest(dispatcher) {
        service.result = AssistantTransportResult.Failure(
            AssistantTransportFailure(AssistantTransportFailureKind.NETWORK, "The AI provider could not be reached.")
        )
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
        service.result = AssistantTransportResult.Success(
            AssistantTransportResponse(
                assistantMessage = AssistantConversationMessage.Assistant(
                    toolCalls = listOf(
                        AssistantToolCall(
                            callId = "call-1",
                            toolId = "unregistered.action",
                            arguments = StructuredData.ObjectValue(emptyMap())
                        )
                    )
                ),
                finishReason = AssistantTransportFinishReason.TOOL_CALLS
            )
        )
        viewModel.updateDraft("Do something")
        viewModel.send()
        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.messages.size)
        assertNotNull(viewModel.uiState.value.error)
        assertTrue(viewModel.uiState.value.error!!.contains("tool execution is not enabled"))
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
        var result: AssistantTransportResult = AssistantTransportResult.Success(
            AssistantTransportResponse(
                AssistantConversationMessage.Assistant("Hello. How can I help?"),
                AssistantTransportFinishReason.COMPLETED
            )
        )

        override suspend fun send(
            messages: List<AssistantConversationMessage>,
            includeRelevantLocalMemory: Boolean
        ): AssistantTransportResult {
            lastMessages = messages
            lastIncludeMemory = includeRelevantLocalMemory
            return result
        }
    }
}
