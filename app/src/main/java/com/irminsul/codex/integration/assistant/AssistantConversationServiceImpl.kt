package com.irminsul.codex.integration.assistant

import com.irminsul.codex.domain.assistant.AssistantContextCompiler
import com.irminsul.codex.domain.assistant.AssistantContextContribution
import com.irminsul.codex.domain.assistant.AssistantContextDataState
import com.irminsul.codex.domain.assistant.AssistantContextEnvelope
import com.irminsul.codex.domain.assistant.AssistantContextProvider
import com.irminsul.codex.domain.assistant.AssistantContextRequest
import com.irminsul.codex.domain.assistant.AssistantContextSection
import com.irminsul.codex.domain.assistant.AssistantContextSource
import com.irminsul.codex.domain.assistant.AssistantContextSourceKind
import com.irminsul.codex.domain.assistant.AssistantConversationMessage
import com.irminsul.codex.domain.assistant.AssistantConversationService
import com.irminsul.codex.domain.assistant.AssistantExecutionAuthorization
import com.irminsul.codex.domain.assistant.AssistantExecutionAuthorizer
import com.irminsul.codex.domain.assistant.AssistantExecutionBlockReason
import com.irminsul.codex.domain.assistant.AssistantProviderConfiguration
import com.irminsul.codex.domain.assistant.AssistantProviderCredentialRepository
import com.irminsul.codex.domain.assistant.AssistantProviderDescriptor
import com.irminsul.codex.domain.assistant.AssistantProviderRegistry
import com.irminsul.codex.domain.assistant.AssistantProviderSettingsRepository
import com.irminsul.codex.domain.assistant.AssistantProviderTransportKind
import com.irminsul.codex.domain.assistant.AssistantTransport
import com.irminsul.codex.domain.assistant.AssistantTransportFailure
import com.irminsul.codex.domain.assistant.AssistantTransportFailureKind
import com.irminsul.codex.domain.assistant.AssistantTransportRequest
import com.irminsul.codex.domain.assistant.AssistantTransportResult
import com.irminsul.codex.domain.memory.MemoryRepository
import com.irminsul.codex.domain.memory.MemoryRecord
import com.irminsul.codex.domain.model.StructuredData
import kotlinx.coroutines.CancellationException
import java.time.Clock
import java.time.Instant

fun interface AssistantTransportFactory {
    fun create(
        descriptor: AssistantProviderDescriptor,
        settingsRepository: AssistantProviderSettingsRepository,
        credentialRepository: AssistantProviderCredentialRepository,
        authorizer: AssistantExecutionAuthorizer
    ): AssistantTransport
}

object DefaultAssistantTransportFactory : AssistantTransportFactory {
    override fun create(
        descriptor: AssistantProviderDescriptor,
        settingsRepository: AssistantProviderSettingsRepository,
        credentialRepository: AssistantProviderCredentialRepository,
        authorizer: AssistantExecutionAuthorizer
    ): AssistantTransport = when (descriptor.transportKind) {
        AssistantProviderTransportKind.OPENAI_COMPATIBLE ->
            OpenAiCompatibleAssistantTransport(settingsRepository, credentialRepository, authorizer)
        AssistantProviderTransportKind.ANTHROPIC_NATIVE ->
            AnthropicAssistantTransport(settingsRepository, credentialRepository, authorizer)
    }
}

/**
 * Builds one minimal, provenance-aware context envelope and routes the turn through
 * the selected provider adapter. Local memory is searched only when the user opts in
 * for this turn; tool execution is intentionally not enabled by this chat surface.
 */
class AssistantConversationServiceImpl(
    private val settingsRepository: AssistantProviderSettingsRepository,
    private val credentialRepository: AssistantProviderCredentialRepository,
    private val memoryRepository: MemoryRepository,
    private val transportFactory: AssistantTransportFactory = DefaultAssistantTransportFactory,
    private val clock: Clock = Clock.systemUTC()
) : AssistantConversationService {

    override suspend fun send(
        messages: List<AssistantConversationMessage>,
        includeRelevantLocalMemory: Boolean
    ): AssistantTransportResult {
        val latestMessage = messages.lastOrNull()
        if (messages.isEmpty() || messages.size > AssistantTransportRequest.MAX_MESSAGES ||
            latestMessage !is AssistantConversationMessage.User
        ) {
            return failure("The conversation is invalid or exceeds the supported history limit.")
        }

        val configuration = try {
            settingsRepository.loadConfiguration()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return failure("AI provider settings could not be loaded.")
        } ?: return failure("Configure an AI provider in Settings before starting a conversation.")

        if (configuration.validationError() != null) {
            return failure("The configured AI provider settings are invalid.")
        }
        val descriptor = AssistantProviderRegistry.get(configuration.providerId)
            ?: return failure("The configured AI provider is not supported.")

        val authorizer = createAuthorizer()
        val context = try {
            compileContext(latestMessage.text, includeRelevantLocalMemory)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return failure("Assistant context could not be prepared.")
        }

        return try {
            val transport = transportFactory.create(
                descriptor,
                settingsRepository,
                credentialRepository,
                authorizer
            )
            transport.send(
                AssistantTransportRequest(
                    messages = messages.takeLast(AssistantTransportRequest.MAX_MESSAGES),
                    context = context,
                    tools = emptyList(),
                    maxToolCalls = 0
                )
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failure("The assistant could not complete this request.")
        }
    }

    private fun createAuthorizer() = AssistantExecutionAuthorizer { authorizeProvider() }

    private suspend fun authorizeProvider(): AssistantExecutionAuthorization {
        return try {
            val configuration = settingsRepository.loadConfiguration()
                ?: return AssistantExecutionAuthorization.Blocked(
                    AssistantExecutionBlockReason.PROVIDER_NOT_CONFIGURED
                )
            if (configuration.validationError() != null) {
                return AssistantExecutionAuthorization.Blocked(
                    AssistantExecutionBlockReason.INVALID_PROVIDER_CONFIGURATION
                )
            }
            if (!settingsRepository.hasCurrentConsent(configuration)) {
                return AssistantExecutionAuthorization.Blocked(
                    AssistantExecutionBlockReason.CONSENT_REQUIRED
                )
            }
            if (credentialRepository.getApiKey(configuration.providerId).isNullOrBlank()) {
                return AssistantExecutionAuthorization.Blocked(
                    AssistantExecutionBlockReason.API_KEY_MISSING
                )
            }
            AssistantExecutionAuthorization.Allowed
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            AssistantExecutionAuthorization.Blocked(AssistantExecutionBlockReason.CREDENTIAL_UNAVAILABLE)
        }
    }

    private suspend fun compileContext(
        userMessage: String,
        includeRelevantLocalMemory: Boolean
    ): AssistantContextEnvelope {
        val now = clock.instant()
        val selectedMemory = if (includeRelevantLocalMemory) memoryContribution(userMessage, now) else null
        val provider = AssistantContextProvider { request ->
            buildList {
                add(
                    AssistantContextContribution(
                        section = AssistantContextSection.ACTIVE_WORKING_STATE,
                        ownerId = request.activeFeatureId,
                        source = AssistantContextSource(
                            sourceId = "assistant-current-turn",
                            kind = AssistantContextSourceKind.APP_STATE,
                            capturedAt = now,
                            retrievedAt = now,
                            provenance = "Current user-submitted assistant message"
                        ),
                        state = AssistantContextDataState.AVAILABLE,
                        payload = StructuredData.ObjectValue(
                            mapOf(
                                "destination" to StructuredData.StringValue("assistant"),
                                "message" to StructuredData.StringValue(userMessage.take(MAX_QUERY_CHARS))
                            )
                        )
                    )
                )
                if (AssistantContextSection.MEMORY in request.requestedSections) {
                    selectedMemory?.let { add(it) }
                }
            }
        }
        val requested = if (includeRelevantLocalMemory) {
            setOf(AssistantContextSection.MEMORY)
        } else {
            emptySet()
        }
        return AssistantContextCompiler(clock).compile(
            AssistantContextRequest(
                activeFeatureId = ASSISTANT_FEATURE_ID,
                activeDestination = ASSISTANT_DESTINATION,
                requestedSections = requested
            ),
            listOf(provider)
        )
    }

    private suspend fun memoryContribution(query: String, now: Instant): AssistantContextContribution {
        val source = AssistantContextSource(
            sourceId = "local-memory-search",
            kind = AssistantContextSourceKind.LOCAL_MEMORY,
            retrievedAt = now,
            provenance = "User-enabled search of encrypted on-device memories"
        )
        val records = try {
            memoryRepository.search(query.take(MAX_QUERY_CHARS), MEMORY_RESULT_LIMIT)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return AssistantContextContribution(
                section = AssistantContextSection.MEMORY,
                ownerId = MEMORY_OWNER_ID,
                source = source,
                state = AssistantContextDataState.FAILED,
                message = "Local memory search failed; no memory records were included."
            )
        }
        if (records.isEmpty()) {
            return AssistantContextContribution(
                section = AssistantContextSection.MEMORY,
                ownerId = MEMORY_OWNER_ID,
                source = source,
                state = AssistantContextDataState.MISSING,
                message = "No matching local memory records were found."
            )
        }
        return AssistantContextContribution(
            section = AssistantContextSection.MEMORY,
            ownerId = MEMORY_OWNER_ID,
            source = source,
            state = AssistantContextDataState.AVAILABLE,
            payload = StructuredData.ObjectValue(
                mapOf("records" to StructuredData.ArrayValue(records.map(::memoryRecordPayload)))
            )
        )
    }

    private fun memoryRecordPayload(record: MemoryRecord): StructuredData.ObjectValue =
        StructuredData.ObjectValue(
            mapOf(
                "id" to StructuredData.StringValue(record.id),
                "category" to StructuredData.StringValue(record.category.name),
                "content" to StructuredData.StringValue(record.content.take(MAX_RECORD_CHARS)),
                "status" to StructuredData.StringValue(record.status.name),
                "created_at_epoch_ms" to StructuredData.NumberValue(record.createdAtEpochMillis.toString()),
                "updated_at_epoch_ms" to StructuredData.NumberValue(record.updatedAtEpochMillis.toString()),
                "source_type" to StructuredData.StringValue(record.provenance.sourceType.name),
                "source_id" to (record.provenance.sourceId?.let { StructuredData.StringValue(it) } ?: StructuredData.NullValue),
                "captured_at_epoch_ms" to StructuredData.NumberValue(record.provenance.capturedAtEpochMillis.toString()),
                "effective_at_epoch_ms" to (record.provenance.effectiveAtEpochMillis?.let {
                    StructuredData.NumberValue(it.toString())
                } ?: StructuredData.NullValue),
                "confidence" to (record.provenance.confidence?.let {
                    StructuredData.NumberValue(it.toString())
                } ?: StructuredData.NullValue),
                "revision_count" to StructuredData.NumberValue(record.revisions.size.toString())
            )
        )

    private fun failure(message: String) = AssistantTransportResult.Failure(
        AssistantTransportFailure(AssistantTransportFailureKind.AUTHENTICATION, message)
    )

    companion object {
        private const val ASSISTANT_FEATURE_ID = "assistant"
        private const val ASSISTANT_DESTINATION = "assistant"
        private const val MEMORY_OWNER_ID = "local-memory"
        private const val MEMORY_RESULT_LIMIT = 5
        private const val MAX_QUERY_CHARS = 200
        private const val MAX_RECORD_CHARS = 1200
    }
}
