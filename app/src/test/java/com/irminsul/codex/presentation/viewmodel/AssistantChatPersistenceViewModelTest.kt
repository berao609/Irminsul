package com.irminsul.codex.presentation.viewmodel

import com.irminsul.codex.domain.assistant.AssistantConversationMessage
import com.irminsul.codex.domain.assistant.AssistantConversationRepository
import com.irminsul.codex.domain.assistant.AssistantConversationService
import com.irminsul.codex.domain.assistant.AssistantTransportFailure
import com.irminsul.codex.domain.assistant.AssistantTransportFailureKind
import com.irminsul.codex.domain.assistant.AssistantTransportFinishReason
import com.irminsul.codex.domain.assistant.AssistantTransportResponse
import com.irminsul.codex.domain.assistant.AssistantTransportResult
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
import org.junit.Before
import org.junit.Test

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
            AssistantTransportResult.Success(
                AssistantTransportResponse(
                    AssistantConversationMessage.Assistant("A saved response."),
                    AssistantTransportFinishReason.COMPLETED
                )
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
    fun providerFailurePersistsUserMessageAsFailed() = runTest(dispatcher) {
        val repository = FakeRepository()
        val service = FakeService(
            AssistantTransportResult.Failure(
                AssistantTransportFailure(
                    AssistantTransportFailureKind.NETWORK,
                    "Provider unavailable."
                )
            )
        )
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
            FakeService(
                AssistantTransportResult.Failure(
                    AssistantTransportFailure(AssistantTransportFailureKind.NETWORK, "Unused.")
                )
            ),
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
        private val result: AssistantTransportResult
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


        override suspend fun completeTurn(
            conversationId: String,
            userMessageId: String,
            assistantMessage: StoredAssistantMessage
        ): StoredAssistantConversationDetail {
            val current = requireNotNull(conversations[conversationId])
            val messages = current.messages.map {
                if (it.id == userMessageId) it.copy(state = StoredAssistantMessageState.COMPLETE) else it
            } + assistantMessage
            val updated = current.copy(
                conversation = current.conversation.copy(
                    updatedAtEpochMillis = maxOf(
                        current.conversation.updatedAtEpochMillis,
                        assistantMessage.createdAtEpochMillis
                    ),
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
