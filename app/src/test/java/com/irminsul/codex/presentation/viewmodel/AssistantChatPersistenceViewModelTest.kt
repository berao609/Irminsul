package com.irminsul.codex.presentation.viewmodel

import com.irminsul.codex.domain.assistant.AssistantConversationMessage
import com.irminsul.codex.domain.assistant.AssistantConversationRepository
import com.irminsul.codex.domain.assistant.AssistantConversationService
import com.irminsul.codex.domain.assistant.AssistantConversationResult
import com.irminsul.codex.domain.assistant.AssistantToolCall
import com.irminsul.codex.domain.assistant.AssistantToolDispatchResult
import com.irminsul.codex.domain.assistant.AssistantToolDispatchStatus
import com.irminsul.codex.domain.assistant.AssistantToolExecutionTrace
import com.irminsul.codex.domain.model.StructuredData
import com.irminsul.codex.domain.assistant.StoredAssistantConversation
import com.irminsul.codex.domain.assistant.StoredAssistantConversationDetail
import com.irminsul.codex.domain.assistant.StoredAssistantMessage
import com.irminsul.codex.domain.assistant.StoredAssistantMessageRole
import com.irminsul.codex.domain.assistant.StoredAssistantMessageState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class AssistantChatPersistenceViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun successfulTurnPersistsUserAndAssistantMessages() = runTest(dispatcher) {
        val repository = FakeRepository()
        val service = FakeService(
            AssistantConversationResult.Success(
                listOf(AssistantConversationMessage.Assistant("A saved response."))
            )
        )
        val viewModel = AssistantChatViewModel(service, repository)
        viewModel.updateDraft("A saved question")
        viewModel.send()
        advanceUntilIdle()

        val conversationId = viewModel.uiState.value.conversationId
        assertNotNull(conversationId)
        val saved = repository.get(conversationId!!)!!
        assertEquals("A saved question", saved.messages[0].text)
        assertEquals(StoredAssistantMessageState.COMPLETE, saved.messages[0].state)
        assertEquals(StoredAssistantMessageRole.ASSISTANT, saved.messages[1].role)
        assertEquals("A saved response.", saved.messages[1].text)
        assertEquals(StoredAssistantMessageState.COMPLETE, saved.messages[1].state)
        assertEquals(2, saved.conversation.messageCount)
    }

    @Test
    fun successfulToolTurnPersistsEncryptedActivitySummariesAndAssistantReply() = runTest(dispatcher) {
        val repository = FakeRepository()
        val call = AssistantToolCall(
            callId = "memory-call",
            toolId = "memory.search",
            arguments = StructuredData.ObjectValue(
                mapOf("query" to StructuredData.StringValue("project decision"))
            )
        )
        val result = AssistantConversationResult.Success(
            listOf(
                AssistantConversationMessage.Assistant(toolCalls = listOf(call)),
                AssistantConversationMessage.ToolResult(
                    callId = call.callId,
                    toolId = call.toolId,
                    outcome = AssistantToolDispatchResult(
                        status = AssistantToolDispatchStatus.SUCCESS,
                        message = "Found 2 matching records.",
                        trace = AssistantToolExecutionTrace(
                            callId = call.callId,
                            toolId = call.toolId,
                            status = AssistantToolDispatchStatus.SUCCESS,
                            completedAt = Instant.parse("2026-12-07T00:00:00Z")
                        )
                    )
                ),
                AssistantConversationMessage.Assistant("The decision was to keep the local-first design.")
            )
        )
        val viewModel = AssistantChatViewModel(FakeService(result), repository)
        viewModel.updateDraft("Find my project decision")
        viewModel.setIncludeRelevantLocalMemory(true)
        viewModel.send()
        advanceUntilIdle()

        val saved = repository.get(viewModel.uiState.value.conversationId!!)!!
        assertEquals(4, saved.messages.size)
        assertEquals(StoredAssistantMessageRole.USER, saved.messages[0].role)
        assertEquals(StoredAssistantMessageRole.TOOL_ACTIVITY, saved.messages[1].role)
        assertEquals("Requested tool: memory.search", saved.messages[1].text)
        assertEquals(StoredAssistantMessageRole.TOOL_ACTIVITY, saved.messages[2].role)
        assertEquals("memory.search · success: Found 2 matching records.", saved.messages[2].text)
        assertEquals(StoredAssistantMessageRole.ASSISTANT, saved.messages[3].role)
        assertEquals("The decision was to keep the local-first design.", saved.messages[3].text)
        assertTrue(viewModel.uiState.value.messages[1] is AssistantConversationMessage.Assistant)
        assertTrue(viewModel.uiState.value.messages[2] is AssistantConversationMessage.ToolResult)

        viewModel.startNewConversation()
        viewModel.openConversation(saved.conversation.id)
        advanceUntilIdle()
        assertEquals(4, viewModel.uiState.value.messages.size)
        assertTrue(viewModel.uiState.value.messages[1] is AssistantConversationMessage.ToolActivity)
        assertEquals(
            "memory.search · success: Found 2 matching records.",
            (viewModel.uiState.value.messages[2] as AssistantConversationMessage.ToolActivity).text
        )
    }

    @Test
    fun providerFailurePersistsUserMessageAsFailed() = runTest(dispatcher) {
        val repository = FakeRepository()
        val service = FakeService(AssistantConversationResult.Failure("Provider unavailable."))
        val viewModel = AssistantChatViewModel(service, repository)
        viewModel.updateDraft("Keep this failed question")
        viewModel.send()
        advanceUntilIdle()

        val saved = repository.get(viewModel.uiState.value.conversationId!!)!!
        assertEquals(1, saved.messages.size)
        assertEquals("Keep this failed question", saved.messages.single().text)
        assertEquals(StoredAssistantMessageState.FAILED, saved.messages.single().state)
    }


    @Test
    fun interruptedPendingTurnIsMarkedFailedWhenConversationReopens() = runTest(dispatcher) {
        val repository = FakeRepository()
        val conversation = repository.create("Interrupted turn", 100L)
        repository.append(
            conversation.id,
            StoredAssistantMessage(
                id = "pending-message",
                role = StoredAssistantMessageRole.USER,
                text = "This request was interrupted.",
                createdAtEpochMillis = 110L,
                state = StoredAssistantMessageState.PENDING
            )
        )
        val viewModel = AssistantChatViewModel(
            FakeService(AssistantConversationResult.Failure("Unused.")),
            repository
        )

        viewModel.openConversation(conversation.id)
        advanceUntilIdle()

        val restored = repository.get(conversation.id)!!
        assertEquals(StoredAssistantMessageState.FAILED, restored.messages.single().state)
        assertEquals(StoredAssistantMessageState.FAILED, viewModel.uiState.value.messageStates.single())
        assertEquals(
            "This request was interrupted.",
            (viewModel.uiState.value.messages.single() as AssistantConversationMessage.User).text
        )
    }

    private class FakeService(
        private val result: AssistantConversationResult
    ) : AssistantConversationService {
        override suspend fun send(
            messages: List<AssistantConversationMessage>,
            includeRelevantLocalMemory: Boolean
        ) = result
    }

    private class FakeRepository : AssistantConversationRepository {
        private val conversations = linkedMapOf<String, StoredAssistantConversationDetail>()

        override suspend fun create(title: String, createdAtEpochMillis: Long): StoredAssistantConversation {
            val id = "conversation-${conversations.size + 1}"
            val conversation = StoredAssistantConversation(id, title, createdAtEpochMillis, createdAtEpochMillis, 0)
            conversations[id] = StoredAssistantConversationDetail(conversation, emptyList())
            return conversation
        }

        override suspend fun append(
            conversationId: String,
            message: StoredAssistantMessage
        ): StoredAssistantConversationDetail {
            val current = requireNotNull(conversations[conversationId])
            val messages = current.messages + message
            val updated = current.conversation.copy(
                updatedAtEpochMillis = maxOf(current.conversation.updatedAtEpochMillis, message.createdAtEpochMillis),
                messageCount = messages.size
            )
            return StoredAssistantConversationDetail(updated, messages).also {
                conversations[conversationId] = it
            }
        }

        override suspend fun updateMessageState(
            conversationId: String,
            messageId: String,
            state: StoredAssistantMessageState,
            updatedAtEpochMillis: Long
        ): StoredAssistantConversationDetail {
            val current = requireNotNull(conversations[conversationId])
            val messages = current.messages.map { if (it.id == messageId) it.copy(state = state) else it }
            val updated = current.copy(
                conversation = current.conversation.copy(
                    updatedAtEpochMillis = maxOf(current.conversation.updatedAtEpochMillis, updatedAtEpochMillis)
                ),
                messages = messages
            )
            conversations[conversationId] = updated
            return updated
        }


        override suspend fun finishTurn(
            conversationId: String,
            userMessageId: String,
            terminalMessages: List<StoredAssistantMessage>,
            userMessageState: StoredAssistantMessageState,
            finishedAtEpochMillis: Long
        ): StoredAssistantConversationDetail {
            val current = requireNotNull(conversations[conversationId])
            val messages = current.messages.map {
                if (it.id == userMessageId) it.copy(state = userMessageState) else it
            } + terminalMessages
            val updated = current.copy(
                conversation = current.conversation.copy(
                    updatedAtEpochMillis = maxOf(current.conversation.updatedAtEpochMillis, finishedAtEpochMillis),
                    messageCount = messages.size
                ),
                messages = messages
            )
            conversations[conversationId] = updated
            return updated
        }

        override suspend fun list() = conversations.values.map { it.conversation }

        override suspend fun get(conversationId: String) = conversations[conversationId]

        override suspend fun delete(conversationId: String) {
            conversations.remove(conversationId)
        }
    }
}
