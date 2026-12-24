package com.irminsul.codex.integration.assistant

import kotlinx.coroutines.withTimeout

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

import com.irminsul.codex.domain.assistant.*
import com.irminsul.codex.domain.model.StructuredData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class OpenAiCompatibleAssistantTransportTest {
    private val server = MockWebServer()
    private lateinit var client: OkHttpClient
    private lateinit var transport: OpenAiCompatibleAssistantTransport
    private lateinit var settings: FakeSettingsRepository
    private lateinit var credentials: FakeCredentialRepository

    @Before
    fun setUp() {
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
        settings = FakeSettingsRepository(configuration())
        credentials = FakeCredentialRepository("test-secret")
        transport = OpenAiCompatibleAssistantTransport(
            settings,
            credentials,
            AssistantExecutionAuthorizer { AssistantExecutionAuthorization.Allowed },
            client
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun sendsAuthenticatedChatCompletionRequestAndParsesToolCalls() = runBlocking {
        server.enqueue(MockResponse().setBody(
            """{"choices":[{"message":{"role":"assistant","content":null,"tool_calls":[{"id":"call-1","type":"function","function":{"name":"tool_0","arguments":"{\"item_id\":\"42\"}"}}]},"finish_reason":"tool_calls"}]}"""
        ))

        val result = transport.send(request())

        assertTrue(result is AssistantTransportResult.Success)
        val response = (result as AssistantTransportResult.Success).response
        assertEquals(AssistantTransportFinishReason.TOOL_CALLS, response.finishReason)
        assertEquals("test.action", response.assistantMessage.toolCalls.single().toolId)
        assertEquals(
            StructuredData.StringValue("42"),
            response.assistantMessage.toolCalls.single().arguments.fields["item_id"]
        )

        val recorded = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("POST", recorded.method)
        assertEquals("/v1/chat/completions", recorded.path)
        assertEquals("Bearer test-secret", recorded.getHeader("Authorization"))
        val body = JSONObject(recorded.body.readUtf8())
        assertEquals("test-model", body.getString("model"))
        assertEquals(2, body.getJSONArray("messages").length())
        assertEquals("system", body.getJSONArray("messages").getJSONObject(0).getString("role"))
        assertTrue(body.getJSONArray("messages").getJSONObject(0).getString("content").contains("profile_record_count"))
        assertEquals("function", body.getJSONArray("tools").getJSONObject(0).getString("type"))
        assertEquals("tool_0", body.getJSONArray("tools").getJSONObject(0).getJSONObject("function").getString("name"))
    }

    @Test
    fun configurationChangeAfterConsentCheckPreventsStaleProviderDispatch() = runBlocking {
        settings.afterFirstConsentCheck = {
            settings.configuration = settings.configuration.copy(model = "changed-model")
        }
        server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"content":"must not be sent"}}]}"""))

        val result = transport.send(request())

        assertTrue(result is AssistantTransportResult.Failure)
        assertEquals(AssistantTransportFailureKind.AUTHENTICATION, (result as AssistantTransportResult.Failure).failure.kind)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun credentialRotationAfterSnapshotPreventsStaleProviderDispatch() = runBlocking {
        credentials.afterSnapshotRead = {
            credentials.generationReference = "22222222-2222-4222-8222-222222222222"
        }
        server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"content":"must not be sent"}}]}"""))

        val result = transport.send(request())

        assertTrue(result is AssistantTransportResult.Failure)
        assertEquals(AssistantTransportFailureKind.AUTHENTICATION, (result as AssistantTransportResult.Failure).failure.kind)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun streamsIncrementalTextAndReturnsCompletedAssistantMessage() = runBlocking {
        server.enqueue(MockResponse()
            .setHeader("Content-Type", "text/event-stream")
            .setBody(
                "data: {\"choices\":[{\"delta\":{\"content\":\"Hello \"}}]}\n\n" +
                    "data: {\"choices\":[{\"delta\":{\"content\":\"world\"},\"finish_reason\":\"stop\"}]}\n\n" +
                    "data: [DONE]\n\n"
            ))
        val deltas = mutableListOf<String>()

        val result = transport.sendStreaming(request(), deltas::add)

        assertTrue(result is AssistantTransportResult.Success)
        val response = (result as AssistantTransportResult.Success).response
        assertEquals("Hello world", response.assistantMessage.text)
        assertEquals(listOf("Hello ", "world"), deltas)
        val recorded = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("text/event-stream", recorded.getHeader("Accept"))
        assertTrue(JSONObject(recorded.body.readUtf8()).getBoolean("stream"))
    }

    @Test
    fun streamedToolArgumentsAreParsedOnlyAfterDone() = runBlocking {
        server.enqueue(MockResponse()
            .setHeader("Content-Type", "text/event-stream")
            .setBody(
                """data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call-1","function":{"name":"tool_0","arguments":"{\"item_id\":"}}]}}]}

data: {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"\"42\"}"}}]}}]}

data: {"choices":[{"delta":{},"finish_reason":"tool_calls"}]}

data: [DONE]

"""
            ))
        val result = transport.sendStreaming(request(), {})
        assertTrue(result is AssistantTransportResult.Success)
        val call = (result as AssistantTransportResult.Success).response.assistantMessage.toolCalls.single()
        assertEquals("test.action", call.toolId)
        assertEquals(StructuredData.StringValue("42"), call.arguments.fields["item_id"])
    }

    @Test
    fun streamingWithoutProviderCompletionIsRejected() = runBlocking {
        server.enqueue(MockResponse()
            .setHeader("Content-Type", "text/event-stream")
            .setBody("data: {\"choices\":[{\"delta\":{\"content\":\"partial\"}}]}\n\n"))
        val result = transport.sendStreaming(request(), {})
        assertTrue(result is AssistantTransportResult.Failure)
        assertEquals(
            AssistantTransportFailureKind.MALFORMED_RESPONSE,
            (result as AssistantTransportResult.Failure).failure.kind
        )
    }

    @Test
    fun streamingCancellationCancelsInFlightHttpCall() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val pending = async(Dispatchers.IO) { transport.sendStreaming(request()) {} }
        assertNotNull(server.takeRequest(2, TimeUnit.SECONDS))
        pending.cancelAndJoin()
        assertTrue(pending.isCancelled)
    }

    @Test
    fun refusesNativeProviderOnOpenAiCompatibleTransport() = runBlocking {
        settings.configuration = configuration().copy(providerId = "claude")
        val result = transport.send(request())
        assertTrue(result is AssistantTransportResult.Failure)
        assertEquals(AssistantTransportFailureKind.UNSUPPORTED_MODEL, (result as AssistantTransportResult.Failure).failure.kind)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun mapsAuthenticationFailureWithoutLeakingProviderBody() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("invalid key: test-secret"))

        val result = transport.send(request())

        assertTrue(result is AssistantTransportResult.Failure)
        val failure = (result as AssistantTransportResult.Failure).failure
        assertEquals(AssistantTransportFailureKind.AUTHENTICATION, failure.kind)
        assertFalse(failure.message.contains("test-secret"))
    }

    @Test
    fun rejectsMalformedProviderResponse() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"choices":[{"message":{}}]}"""))

        val result = transport.send(request())

        assertTrue(result is AssistantTransportResult.Failure)
        assertEquals(
            AssistantTransportFailureKind.MALFORMED_RESPONSE,
            (result as AssistantTransportResult.Failure).failure.kind
        )
    }

    @Test
    fun rechecksConsentBeforeSendingAndDoesNotCallProviderWhenRevoked() = runBlocking {
        settings.consent = false

        val result = transport.send(request())

        assertTrue(result is AssistantTransportResult.Failure)
        assertEquals(AssistantTransportFailureKind.AUTHENTICATION, (result as AssistantTransportResult.Failure).failure.kind)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun doesNotFollowProviderRedirects() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .addHeader("Location", server.url("/redirected"))
        )

        val result = transport.send(request())

        assertTrue(result is AssistantTransportResult.Failure)
        assertEquals(AssistantTransportFailureKind.PROVIDER_ERROR, (result as AssistantTransportResult.Failure).failure.kind)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun rejectsOversizedRequestBeforeNetworkAccess() = runBlocking {
        val oversized = request().copy(
            messages = listOf(AssistantConversationMessage.User("x".repeat(OpenAiCompatibleAssistantTransport.MAX_REQUEST_BYTES)))
        )

        val result = transport.send(oversized)

        assertTrue(result is AssistantTransportResult.Failure)
        assertEquals(AssistantTransportFailureKind.CONTEXT_LIMIT, (result as AssistantTransportResult.Failure).failure.kind)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun cancellationCancelsInFlightHttpCall() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val pending = async(Dispatchers.IO) { transport.send(request()) }
        assertNotNull(server.takeRequest(2, TimeUnit.SECONDS))
        pending.cancelAndJoin()
        assertTrue(pending.isCancelled)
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
        context = AssistantContextEnvelope(
            schemaVersion = 1,
            generatedAt = java.time.Instant.parse("2026-12-01T00:00:00Z"),
            activeFeatureId = "assistant",
            activeDestination = "assistant",
            sections = listOf(
                AssistantContextSectionPayload(
                    section = AssistantContextSection.USER_PROFILE,
                    ownerId = "assistant",
                    source = AssistantContextSource(
                        sourceId = "test-source",
                        kind = AssistantContextSourceKind.APP_STATE,
                        provenance = "Unit test fixture"
                    ),
                    state = AssistantContextDataState.AVAILABLE,
                    payload = StructuredData.ObjectValue(
                        mapOf("profile_record_count" to StructuredData.NumberValue("3"))
                    )
                )
            )
        ),
        tools = listOf(
            AssistantToolDefinition(
                id = "test.action",
                description = "Select an item.",
                parameters = listOf(
                    AssistantToolParameter("item_id", AssistantToolValueType.STRING)
                ),
                risk = AssistantToolRisk.REVERSIBLE
            )
        )
    )

    private fun configuration() = AssistantProviderConfiguration(
        endpoint = server.url("/v1").toString().trimEnd('/'),
        model = "test-model"
    )

    private class FakeSettingsRepository(
        var configuration: AssistantProviderConfiguration
    ) : AssistantProviderSettingsRepository {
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

    private class FakeCredentialRepository(
        private val key: String?
    ) : AssistantProviderCredentialRepository {
        var generationReference = "11111111-1111-4111-8111-111111111111"
        var afterSnapshotRead: (() -> Unit)? = null
        override suspend fun getApiKey(providerId: String) = key
        override suspend fun getCredentialGenerationReference(providerId: String) = generationReference
        override suspend fun getCredentialSnapshot(providerId: String): AssistantProviderCredentialSnapshot? {
            val currentKey = key ?: return null
            val snapshot = AssistantProviderCredentialSnapshot(currentKey, generationReference)
            afterSnapshotRead?.invoke()
            return snapshot
        }
        override suspend fun hasApiKey(providerId: String) = !key.isNullOrBlank()
        override suspend fun saveApiKey(providerId: String, apiKey: String) = Unit
        override suspend fun clearApiKey(providerId: String) = Unit
    }
}
