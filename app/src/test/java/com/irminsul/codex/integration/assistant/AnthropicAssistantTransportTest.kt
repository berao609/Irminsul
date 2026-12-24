package com.irminsul.codex.integration.assistant

import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.SocketPolicy

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

import com.irminsul.codex.domain.assistant.*
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class AnthropicAssistantTransportTest {
    private val server = MockWebServer()
    private lateinit var transport: AnthropicAssistantTransport
    private lateinit var settings: FakeSettings
    private lateinit var client: OkHttpClient
    private lateinit var credentials: FakeCredentials

    @Before fun setup() {
        val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val serverCertificates = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        val clientCertificates = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        server.useHttps(serverCertificates.sslSocketFactory(), false)
        server.start()
        client = OkHttpClient.Builder().sslSocketFactory(clientCertificates.sslSocketFactory(), clientCertificates.trustManager).build()
        settings = FakeSettings(config())
        credentials = FakeCredentials()
        transport = AnthropicAssistantTransport(settings, credentials, AssistantExecutionAuthorizer { AssistantExecutionAuthorization.Allowed }, client)
    }

    @After fun tearDown() { server.shutdown() }

    @Test fun sendsAnthropicHeadersAndToolSchemaAndMapsToolUse() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"id":"msg-1","type":"message","role":"assistant","content":[{"type":"text","text":"Checking."},{"type":"tool_use","id":"tu-1","name":"tool_0","input":{"item_id":"42"}}],"stop_reason":"tool_use","stop_sequence":null}"""))
        val result = transport.send(request())
        assertTrue(result is AssistantTransportResult.Success)
        val response = (result as AssistantTransportResult.Success).response
        assertEquals(AssistantTransportFinishReason.TOOL_CALLS, response.finishReason)
        assertEquals("Checking.", response.assistantMessage.text)
        assertEquals("test.action", response.assistantMessage.toolCalls.single().toolId)
        val recorded = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("POST", recorded.method)
        assertEquals("/v1/messages", recorded.path)
        assertEquals("test-secret", recorded.getHeader("x-api-key"))
        assertEquals("2023-06-01", recorded.getHeader("anthropic-version"))
        val body = JSONObject(recorded.body.readUtf8())
        assertEquals("test-model", body.getString("model"))
        assertEquals(2048, body.getInt("max_tokens"))
        assertTrue(body.getJSONArray("tools").getJSONObject(0).has("input_schema"))
    }

    @Test fun configurationChangeAfterConsentCheckPreventsStaleDispatch() = runBlocking {
        settings.afterFirstConsentCheck = {
            settings.configuration = settings.configuration.copy(model = "changed-model")
        }
        server.enqueue(MockResponse().setBody("""{"content":[{"type":"text","text":"must not be sent"}],"stop_reason":"end_turn"}"""))

        val result = transport.send(request())

        assertTrue(result is AssistantTransportResult.Failure)
        assertEquals(AssistantTransportFailureKind.AUTHENTICATION, (result as AssistantTransportResult.Failure).failure.kind)
        assertEquals(0, server.requestCount)
    }

    @Test fun streamsAnthropicTextUntilMessageStop() = runBlocking {
        server.enqueue(MockResponse()
            .setHeader("Content-Type", "text/event-stream")
            .setBody(
                "event: content_block_start\n" +
                    "data: {\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"text\",\"text\":\"\"}}\n\n" +
                    "event: content_block_delta\n" +
                    "data: {\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"Hello from \"}}\n\n" +
                    "event: content_block_delta\n" +
                    "data: {\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"Claude\"}}\n\n" +
                    "event: message_delta\n" +
                    "data: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}\n\n" +
                    "event: message_stop\n" +
                    "data: {\"type\":\"message_stop\"}\n\n"
            ))
        val deltas = mutableListOf<String>()

        val result = transport.sendStreaming(request(), deltas::add)

        assertTrue(result is AssistantTransportResult.Success)
        val response = (result as AssistantTransportResult.Success).response
        assertEquals("Hello from Claude", response.assistantMessage.text)
        assertEquals(listOf("Hello from ", "Claude"), deltas)
        val recorded = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("text/event-stream", recorded.getHeader("accept"))
        assertTrue(JSONObject(recorded.body.readUtf8()).getBoolean("stream"))
    }

    @Test fun streamedToolInputIsReturnedOnlyAfterMessageStop() = runBlocking {
        server.enqueue(MockResponse()
            .setHeader("Content-Type", "text/event-stream")
            .setBody(
                """event: content_block_start
data: {"type":"content_block_start","index":0,"content_block":{"type":"tool_use","id":"toolu-1","name":"tool_0","input":{}}}

event: content_block_delta
data: {"type":"content_block_delta","index":0,"delta":{"type":"input_json_delta","partial_json":"{\"item_id\":"}}

event: content_block_delta
data: {"type":"content_block_delta","index":0,"delta":{"type":"input_json_delta","partial_json":"\"42\"}"}}

event: message_delta
data: {"type":"message_delta","delta":{"stop_reason":"tool_use"}}

event: message_stop
data: {"type":"message_stop"}

"""
            ))
        val result = transport.sendStreaming(request(), {})
        assertTrue(result is AssistantTransportResult.Success)
        val call = (result as AssistantTransportResult.Success).response.assistantMessage.toolCalls.single()
        assertEquals("test.action", call.toolId)
        assertEquals(com.irminsul.codex.domain.model.StructuredData.StringValue("42"), call.arguments.fields["item_id"])
    }

    @Test fun refusesNonClaudeProviderWithoutRequest() = runBlocking {
        settings.configuration = config().copy(providerId = "openai")
        val result = transport.send(request())
        assertTrue(result is AssistantTransportResult.Failure)
        assertEquals(AssistantTransportFailureKind.UNSUPPORTED_MODEL, (result as AssistantTransportResult.Failure).failure.kind)
        assertEquals(0, server.requestCount)
    }

    @Test fun mapsAuthErrorWithoutLeakingSecret() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("bad key test-secret"))
        val result = transport.send(request())
        assertTrue(result is AssistantTransportResult.Failure)
        val failure = (result as AssistantTransportResult.Failure).failure
        assertEquals(AssistantTransportFailureKind.AUTHENTICATION, failure.kind)
        assertFalse(failure.message.contains("test-secret"))
    }

    @Test fun rejectsMalformedBody() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"content":[]},"""))
        val result = transport.send(request())
        assertTrue(result is AssistantTransportResult.Failure)
        assertEquals(AssistantTransportFailureKind.MALFORMED_RESPONSE, (result as AssistantTransportResult.Failure).failure.kind)
    }

    @Test fun revokedConsentStopsRequest() = runBlocking {
        settings.consent = false
        val result = transport.send(request())
        assertTrue(result is AssistantTransportResult.Failure)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun consentRevocationThatWinsDispatchGatePreventsProviderRequest() = runBlocking {
        val mutationEntered = CompletableDeferred<Unit>()
        val releaseMutation = CompletableDeferred<Unit>()
        val mutation = launch(Dispatchers.IO) {
            AssistantProviderDispatchGate.withMutationLock {
                mutationEntered.complete(Unit)
                releaseMutation.await()
                settings.consent = false
            }
        }
        mutationEntered.await()

        val pending = async(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) { transport.send(request()) }
        releaseMutation.complete(Unit)
        mutation.join()

        val result = pending.await()
        assertTrue(result is AssistantTransportResult.Failure)
        assertEquals(
            AssistantTransportFailureKind.AUTHENTICATION,
            (result as AssistantTransportResult.Failure).failure.kind
        )
        assertEquals("revoked before enqueue must not reach the provider", 0, server.requestCount)
    }

    @Test
    fun providerConfigurationAndCredentialRotationThatWinGatePreventStaleRequest() = runBlocking {
        val mutationEntered = CompletableDeferred<Unit>()
        val releaseMutation = CompletableDeferred<Unit>()
        val mutation = launch(Dispatchers.IO) {
            AssistantProviderDispatchGate.withMutationLock {
                mutationEntered.complete(Unit)
                releaseMutation.await()
                settings.configuration = settings.configuration.copy(model = "rotated-model")
                credentials.generationReference = "22222222-2222-4222-8222-222222222222"
            }
        }
        mutationEntered.await()

        val pending = async(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) { transport.send(request()) }
        releaseMutation.complete(Unit)
        mutation.join()

        val result = pending.await()
        assertTrue(result is AssistantTransportResult.Failure)
        assertEquals(AssistantTransportFailureKind.AUTHENTICATION, (result as AssistantTransportResult.Failure).failure.kind)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun revocationCanProceedAfterCallIsEnqueuedWithoutWaitingForResponse() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val pending = async(Dispatchers.IO) { transport.send(request()) }
        assertNotNull(server.takeRequest(2, TimeUnit.SECONDS))

        withTimeout(2_000) {
            AssistantProviderDispatchGate.withMutationLock { settings.consent = false }
        }
        pending.cancelAndJoin()
    }

    @Test
    fun revocationBlocksSecondDispatchWhileFirstAdmittedRequestRemainsInFlight() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val first = async(Dispatchers.IO) { transport.send(request()) }
        assertNotNull(server.takeRequest(2, TimeUnit.SECONDS))

        AssistantProviderDispatchGate.withMutationLock { settings.consent = false }
        val second = transport.send(request())

        assertTrue(second is AssistantTransportResult.Failure)
        assertEquals(AssistantTransportFailureKind.AUTHENTICATION, (second as AssistantTransportResult.Failure).failure.kind)
        assertEquals("only the request admitted before revocation may reach the provider", 1, server.requestCount)
        first.cancelAndJoin()
    }

    private fun request() = AssistantTransportRequest(
        messages = listOf(AssistantConversationMessage.User("Hello")),
        tools = listOf(AssistantToolDefinition("test.action", "Select an item.", listOf(AssistantToolParameter("item_id", AssistantToolValueType.STRING)), AssistantToolRisk.REVERSIBLE))
    )
    private fun config() = AssistantProviderConfiguration(providerId = "claude", endpoint = server.url("/v1").toString().trimEnd('/'), model = "test-model")

    private class FakeSettings(var configuration: AssistantProviderConfiguration) : AssistantProviderSettingsRepository {
        var consent = true
        var afterFirstConsentCheck: (() -> Unit)? = null
        private var consentChecks = 0
        override suspend fun loadConfiguration() = configuration
        override suspend fun hasCurrentConsent(configuration: AssistantProviderConfiguration): Boolean {
            consentChecks++
            if (consentChecks == 1) afterFirstConsentCheck?.invoke()
            return consent
        }
        override suspend fun saveConfiguration(configuration: AssistantProviderConfiguration) = Unit
        override suspend fun grantConsent(configuration: AssistantProviderConfiguration) { consent = true }
        override suspend fun revokeConsent() { consent = false }
    }
    private class FakeCredentials : AssistantProviderCredentialRepository {
        var generationReference = "11111111-1111-4111-8111-111111111111"
        override suspend fun getApiKey(providerId: String) = "test-secret"
        override suspend fun getCredentialGenerationReference(providerId: String) = generationReference
        override suspend fun hasApiKey(providerId: String) = true
        override suspend fun saveApiKey(providerId: String, apiKey: String) = Unit
        override suspend fun clearApiKey(providerId: String) = Unit
    }
}
