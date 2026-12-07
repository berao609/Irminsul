package com.irminsul.codex.integration.assistant

import com.irminsul.codex.domain.assistant.AssistantConversationMessage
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
import com.irminsul.codex.domain.memory.MemoryCategory
import com.irminsul.codex.domain.memory.MemoryProvenance
import com.irminsul.codex.domain.memory.MemoryRecord
import com.irminsul.codex.domain.memory.MemoryRepository
import com.irminsul.codex.domain.memory.MemoryRevision
import com.irminsul.codex.domain.memory.MemorySourceType
import com.irminsul.codex.domain.model.StructuredData
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantConversationServiceImplTest {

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

    private fun createService(
        memoryRepository: MemoryRepository = FakeMemoryRepository(),
        transport: (AssistantTransportRequest) -> AssistantTransportResult
    ): AssistantConversationServiceImpl {
        val settings = FakeProviderSettings()
        val credentials = FakeCredentials()
        val factory = AssistantTransportFactory { _, _, _, authorizer ->
            AssistantTransport {
                assertTrue(authorizer.authorize() is AssistantExecutionAuthorization.Allowed)
                transport(it)
            }
        }
        return AssistantConversationServiceImpl(settings, credentials, memoryRepository, factory)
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
