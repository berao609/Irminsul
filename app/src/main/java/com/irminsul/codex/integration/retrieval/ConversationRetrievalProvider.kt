package com.irminsul.codex.integration.retrieval

import com.irminsul.codex.domain.assistant.AssistantConversationRepository
import com.irminsul.codex.domain.assistant.StoredAssistantMessageRole
import com.irminsul.codex.domain.model.StructuredData
import com.irminsul.codex.domain.retrieval.RetrievalEvidence
import com.irminsul.codex.domain.retrieval.RetrievalEvidenceState
import com.irminsul.codex.domain.retrieval.RetrievalMethod
import com.irminsul.codex.domain.retrieval.RetrievalProvider
import com.irminsul.codex.domain.retrieval.RetrievalQuery
import com.irminsul.codex.domain.retrieval.RetrievalSource
import java.time.Instant
import java.util.Locale

/**
 * Searches a bounded page of completed, encrypted conversation messages.
 * User messages are user-originated evidence; assistant responses remain inferred.
 * Tool activity, pending turns, and failed messages are excluded by the repository.
 */
class ConversationRetrievalProvider(
    private val repository: AssistantConversationRepository
) : RetrievalProvider {
    override val source = RetrievalSource.CONVERSATIONS

    override suspend fun retrieve(query: RetrievalQuery): List<RetrievalEvidence> {
        val terms = query.text.lowercase(Locale.ROOT)
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length > 1 }
            .filterNot { it in STOP_WORDS }
            .distinct()
            .take(MAX_QUERY_TERMS)
        if (terms.isEmpty()) return emptyList()

        val candidates = repository.recentMessages(MAX_SCAN_LIMIT)
            .mapNotNull { candidate ->
                val message = candidate.message
                val normalized = message.text.lowercase(Locale.ROOT)
                val matched = terms.count(normalized::contains)
                if (matched == 0) return@mapNotNull null
                val score = (matched.toFloat() / terms.size).coerceIn(0.1f, 1f)
                val isUser = message.role == StoredAssistantMessageRole.USER
                RetrievalEvidence(
                    id = "conversation:${candidate.conversationId}:message:${message.id}",
                    source = source,
                    sourceRecordId = message.id,
                    title = candidate.conversationTitle.take(MAX_TITLE_CHARS),
                    excerpt = message.text.take(MAX_EXCERPT_CHARS),
                    method = RetrievalMethod.LEXICAL,
                    score = score,
                    state = if (isUser) RetrievalEvidenceState.USER_CONFIRMED
                        else RetrievalEvidenceState.INFERRED,
                    capturedAt = Instant.ofEpochMilli(message.createdAtEpochMillis),
                    updatedAt = Instant.ofEpochMilli(message.createdAtEpochMillis),
                    provenance = "Encrypted on-device conversation history; ${message.role.name}",
                    payload = StructuredData.ObjectValue(
                        mapOf(
                            "conversation_id" to StructuredData.StringValue(candidate.conversationId),
                            "message_id" to StructuredData.StringValue(message.id),
                            "role" to StructuredData.StringValue(message.role.name),
                            "message_state" to StructuredData.StringValue(message.state.name)
                        )
                    )
                )
            }
        return candidates.sortedWith(
            compareByDescending<RetrievalEvidence> { it.score }
                .thenByDescending { it.capturedAt }
                .thenBy { it.id }
        ).take(query.limit)
    }

    companion object {
        const val MAX_SCAN_LIMIT = 200
        private const val MAX_QUERY_TERMS = 12
        private val STOP_WORDS = setOf(
            "a", "an", "and", "are", "as", "at", "be", "by", "did", "do", "does",
            "explain", "find", "for", "from", "how", "i", "in", "is", "it", "me",
            "my", "of", "on", "or", "our", "please", "search", "show", "tell",
            "that", "the", "this", "to", "was", "were", "what", "when", "where",
            "which", "who", "why", "with", "you", "your"
        )
        private const val MAX_TITLE_CHARS = 160
        private const val MAX_EXCERPT_CHARS = 1_200
    }
}
