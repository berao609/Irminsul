package com.irminsul.codex.integration.assistant

import com.irminsul.codex.domain.assistant.AssistantTransportFactory

import com.irminsul.codex.domain.assistant.AssistantConversationMessage
import com.irminsul.codex.domain.assistant.AssistantProviderConfiguration
import com.irminsul.codex.domain.assistant.AssistantProviderCredentialRepository
import com.irminsul.codex.domain.assistant.AssistantProviderSettingsRepository
import com.irminsul.codex.domain.memory.MemoryRecord
import com.irminsul.codex.domain.memory.MemoryRepository
import com.irminsul.codex.presentation.viewmodel.AssistantChatViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Exercises the production conversation service, provider HTTP adapter, and chat ViewModel
 * together. The local TLS mock server stands in for a provider; no real credential or network
 * service is used.
 */
class AssistantProviderToChatIntegrationTest {
    private val server = MockWebServer()
    private lateinit var client: OkHttpClient
    private lateinit var settings: TestSettingsRepository
    private lateinit var credentials: TestCredentialRepository
    private lateinit var viewModel: AssistantChatViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val certificate = HeldCertificate.Builder()
            .addSubjectAlternativeName("localhost")
            .build()
        val serverCertificates = HandshakeCertificates.Builder()
            .heldCertificate(certificate)
            .build()
        val clientCertificates = HandshakeCertificates.Builder()
            .addTrustedCertificate(certificate.certificate)
            .build()
        server.useHttps(serverCertificates.sslSocketFactory(), false)
        server.start()
        client = OkHttpClient.Builder()
            .sslSocketFactory(clientCertificates.sslSocketFactory(), clientCertificates.trustManager)
            .build()
        settings = TestSettingsRepository(
            AssistantProviderConfiguration(
                endpoint = server.url("/v1").toString().trimEnd('/'),
                model = "integration-test-model"
            )
        )
        credentials = TestCredentialRepository("integration-test-key")

        val transportFactory = AssistantTransportFactory { _, settingsRepository, credentialRepository, authorizer ->
            OpenAiCompatibleAssistantTransport(
                settingsRepository,
                credentialRepository,
                authorizer,
                client
            )
        }
        val conversationService = AssistantConversationServiceImpl(
            settingsRepository = settings,
            credentialRepository = credentials,
            memoryRepository = EmptyMemoryRepository(),
            transportFactory = transportFactory
        )
        viewModel = AssistantChatViewModel(conversationService)
    }

    @After
    fun tearDown() {
        server.shutdown()
        Dispatchers.resetMain()
    }

    @Test
    fun providerResponseTravelsThroughHttpConversationServiceIntoChatUiState() = runBlocking {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(
                    """data: {"choices":[{"delta":{"content":"The mock provider "}}]}

data: {"choices":[{"delta":{"content":"connection works."},"finish_reason":"stop"}]}

data: [DONE]

"""
                )
        )

        viewModel.updateDraft("Please verify the AI connection.")
        viewModel.send()

        val completed = withTimeout(10_000) {
            viewModel.uiState.first { !it.isSending && it.messages.size >= 2 }
        }

        assertEquals(
            listOf(
                AssistantConversationMessage.User("Please verify the AI connection."),
                AssistantConversationMessage.Assistant("The mock provider connection works.")
            ),
            completed.messages
        )
        assertFalse(completed.isSending)
        assertEquals(null, completed.error)

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/v1/chat/completions", request.path)
        assertEquals("Bearer integration-test-key", request.getHeader("Authorization"))
        assertTrue(request.body.readUtf8().contains("integration-test-model"))
    }

    private class TestSettingsRepository(
        private val configuration: AssistantProviderConfiguration
    ) : AssistantProviderSettingsRepository {
        override suspend fun loadConfiguration() = configuration
        override suspend fun hasCurrentConsent(configuration: AssistantProviderConfiguration) = true
        override suspend fun saveConfiguration(configuration: AssistantProviderConfiguration) = Unit
        override suspend fun grantConsent(configuration: AssistantProviderConfiguration) = Unit
        override suspend fun revokeConsent() = Unit
    }

    private class TestCredentialRepository(
        private val apiKey: String
    ) : AssistantProviderCredentialRepository {
        override suspend fun getApiKey(providerId: String) = apiKey
        override suspend fun getCredentialGenerationReference(providerId: String) = "11111111-1111-4111-8111-111111111111"
        override suspend fun hasApiKey(providerId: String) = apiKey.isNotBlank()
        override suspend fun saveApiKey(providerId: String, apiKey: String) = Unit
        override suspend fun clearApiKey(providerId: String) = Unit
    }

    private class EmptyMemoryRepository : MemoryRepository {
        override suspend fun create(record: MemoryRecord) = Unit
        override suspend fun get(id: String): MemoryRecord? = null
        override suspend fun recent(limit: Int): List<MemoryRecord> = emptyList()
        override suspend fun search(query: String, limit: Int): List<MemoryRecord> = emptyList()
        override suspend fun exportAll(): List<MemoryRecord> = emptyList()
        override suspend fun importAll(records: List<MemoryRecord>) = Unit
        override suspend fun appendRevision(
            id: String,
            expectedRevision: Int,
            content: String,
            recordedAtEpochMillis: Long,
            provenance: com.irminsul.codex.domain.memory.MemoryProvenance
        ): MemoryRecord = error("Not used in this integration test")
    }
}
