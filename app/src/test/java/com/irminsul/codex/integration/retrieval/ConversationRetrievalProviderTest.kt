package com.irminsul.codex.integration.retrieval

import com.irminsul.codex.domain.assistant.AssistantConversationRepository
import com.irminsul.codex.domain.assistant.StoredAssistantConversation
import com.irminsul.codex.domain.assistant.StoredAssistantConversationDetail
import com.irminsul.codex.domain.assistant.StoredAssistantConversationMessage
import com.irminsul.codex.domain.assistant.StoredAssistantMessage
import com.irminsul.codex.domain.assistant.StoredAssistantMessageRole
import com.irminsul.codex.domain.assistant.StoredAssistantMessageState
import com.irminsul.codex.domain.retrieval.DefaultRetrievalService
import com.irminsul.codex.domain.retrieval.RetrievalQuery
import com.irminsul.codex.domain.retrieval.RetrievalSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationRetrievalProviderTest {
    @Test
    fun returnsBoundedUserAndAssistantEvidenceWithDistinctTrustStates() = runBlocking {
        val repository = FakeConversationRepository(
            listOf(
                candidate("conversation-a", "Architecture", "user-1", StoredAssistantMessageRole.USER,
                    "We chose encrypted graph retrieval for the local knowledge store.", 100),
                candidate("conversation-a", "Architecture", "assistant-1", StoredAssistantMessageRole.ASSISTANT,
                    "The encrypted graph retrieval design uses bounded one-hop expansion.", 200),
                candidate("conversation-b", "Other", "user-2", StoredAssistantMessageRole.USER,
                    "Unrelated note about gardening.", 300)
            )
        )
        val results = ConversationRetrievalProvider(repository).retrieve(query(limit = 5))

        assertEquals(ConversationRetrievalProvider.MAX_SCAN_LIMIT, repository.lastLimit)
        assertEquals(2, results.size)
        assertEquals("USER_CONFIRMED", results.first { it.sourceRecordId == "user-1" }.state.name)
        assertEquals("INFERRED", results.first { it.sourceRecordId == "assistant-1" }.state.name)
        assertTrue(results.all { it.provenance.contains("Encrypted on-device conversation history") })
        assertTrue(results.all { it.payload!!.fields["conversation_id"] != null })
    }

    @Test
    fun coordinatorExcludesAssistantGeneratedHistoryUnlessUnverifiedIsEnabled() = runBlocking {
        val repository = FakeConversationRepository(
            listOf(
                candidate("conversation-a", "Architecture", "user-1", StoredAssistantMessageRole.USER,
                    "Encrypted graph retrieval was selected.", 100),
                candidate("conversation-a", "Architecture", "assistant-1", StoredAssistantMessageRole.ASSISTANT,
                    "Encrypted graph retrieval uses temporal edge validity.", 200)
            )
        )
        val service = DefaultRetrievalService(listOf(ConversationRetrievalProvider(repository)))

        val verified = service.retrieve(query(limit = 5))
        val allEvidence = service.retrieve(query(limit = 5, includeUnverified = true))

        assertEquals(listOf("user-1"), verified.evidence.map { it.sourceRecordId })
        assertEquals(setOf("user-1", "assistant-1"), allEvidence.evidence.map { it.sourceRecordId }.toSet())
    }

    @Test
    fun substringOnlyTermsDoNotMatchConversationEvidence() = runBlocking {
        val repository = FakeConversationRepository(
            listOf(candidate("conversation-a", "Architecture", "user-1",
                StoredAssistantMessageRole.USER, "Retrieval quality uses whole tokens.", 100))
        )
        val results = ConversationRetrievalProvider(repository).retrieve(query(text = "trieve"))
        assertTrue(results.isEmpty())
    }

    @Test
    fun returnsNoResultsForQueriesWithoutSearchableTerms() = runBlocking {
        val repository = FakeConversationRepository(emptyList())
        val results = ConversationRetrievalProvider(repository).retrieve(query(text = "I a"))

        assertTrue(results.isEmpty())
        assertEquals(0, repository.lastLimit)
    }

    private fun query(
        text: String = "encrypted graph retrieval",
        limit: Int = 10,
        includeUnverified: Boolean = false
    ) = RetrievalQuery(
        text = text,
        allowedSources = setOf(RetrievalSource.CONVERSATIONS),
        limit = limit,
        includeUnverified = includeUnverified
    )

    private fun candidate(
        conversationId: String,
        title: String,
        messageId: String,
        role: StoredAssistantMessageRole,
        text: String,
        timestamp: Long
    ) = StoredAssistantConversationMessage(
        conversationId = conversationId,
        conversationTitle = title,
        message = StoredAssistantMessage(
            id = messageId,
            role = role,
            text = text,
            createdAtEpochMillis = timestamp,
            state = StoredAssistantMessageState.COMPLETE
        )
    )

    private class FakeConversationRepository(
        private val candidates: List<StoredAssistantConversationMessage>
    ) : AssistantConversationRepository {
        var lastLimit = 0
        override suspend fun recentMessages(limit: Int): List<StoredAssistantConversationMessage> {
            lastLimit = limit
            return candidates.take(limit)
        }
        override suspend fun create(title: String, createdAtEpochMillis: Long): StoredAssistantConversation =
            error("Not used")
        override suspend fun append(conversationId: String, message: StoredAssistantMessage): StoredAssistantConversationDetail =
            error("Not used")
        override suspend fun updateMessageState(
            conversationId: String,
            messageId: String,
            state: StoredAssistantMessageState,
            updatedAtEpochMillis: Long
        ): StoredAssistantConversationDetail = error("Not used")
        override suspend fun finishTurn(
            conversationId: String,
            userMessageId: String,
            terminalMessages: List<StoredAssistantMessage>,
            userMessageState: StoredAssistantMessageState,
            finishedAtEpochMillis: Long
        ): StoredAssistantConversationDetail = error("Not used")
        override suspend fun list(): List<StoredAssistantConversation> = error("Not used")
        override suspend fun get(conversationId: String): StoredAssistantConversationDetail? = error("Not used")
        override suspend fun delete(conversationId: String) = error("Not used")
    }
}
