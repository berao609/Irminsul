package com.irminsul.codex.integration.assistant

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class AssistantProviderModelCatalogImplTest {
    private val server = MockWebServer()
    private lateinit var catalog: AssistantProviderModelCatalogImpl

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
        val client = OkHttpClient.Builder()
            .sslSocketFactory(clientCertificates.sslSocketFactory(), clientCertificates.trustManager)
            .build()
        catalog = AssistantProviderModelCatalogImpl(httpClient = client)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun openAiCompatibleDiscoveryUsesBearerAuthAndNormalizesModelNames() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"object":"list","data":[{"id":"gpt-zeta","object":"model"},{"id":"gpt-alpha","name":"GPT Alpha"},{"id":"gpt-zeta","name":"Duplicate"}]}"""
            )
        )

        val models = catalog.loadModels(
            providerId = "openai",
            endpoint = server.url("/v1").toString().trimEnd('/'),
            apiKey = "openai-test-key"
        )

        assertEquals(listOf("gpt-alpha", "gpt-zeta"), models.map { it.id })
        assertEquals("GPT Alpha", models.first().displayName)
        assertEquals("gpt-zeta", models.last().displayName)

        val request = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("GET", request.method)
        assertEquals("/v1/models", request.path)
        assertEquals("Bearer openai-test-key", request.getHeader("Authorization"))
    }

    @Test
    fun anthropicDiscoveryUsesNativeHeadersAndDisplayNames() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"data":[{"id":"claude-sonnet-4","display_name":"Claude Sonnet 4"},{"id":"claude-haiku","name":"Claude Haiku"}]}"""
            )
        )

        val models = catalog.loadModels(
            providerId = "claude",
            endpoint = server.url("/v1").toString().trimEnd('/'),
            apiKey = "claude-test-key"
        )

        assertEquals(listOf("claude-haiku", "claude-sonnet-4"), models.map { it.id })
        assertEquals("Claude Sonnet 4", models.last().displayName)

        val request = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("GET", request.method)
        assertEquals("/v1/models?limit=1000", request.path)
        assertEquals("claude-test-key", request.getHeader("x-api-key"))
        assertEquals("2023-06-01", request.getHeader("anthropic-version"))
    }

    @Test
    fun providerErrorsReturnSafeActionableMessages() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("private provider response"))
        val authFailure = runCatching {
            catalog.loadModels("openai", server.url("/v1").toString().trimEnd('/'), "bad-key")
        }.exceptionOrNull()

        assertEquals("The API key was rejected. Check the key and provider.", authFailure?.message)
        assertTrue(authFailure?.message.orEmpty().contains("API key"))

        server.enqueue(MockResponse().setResponseCode(404))
        val missingCatalogue = runCatching {
            catalog.loadModels("claude", server.url("/v1").toString().trimEnd('/'), "key")
        }.exceptionOrNull()

        assertEquals(
            "This provider does not expose a model list at this endpoint. You can enter a model ID manually.",
            missingCatalogue?.message
        )
    }

    @Test
    fun malformedCatalogueIsRejectedRatherThanReturningAnEmptyList() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"unexpected":[]}"""))

        val failure = runCatching {
            catalog.loadModels("openrouter", server.url("/v1").toString().trimEnd('/'), "key")
        }.exceptionOrNull()

        assertEquals("The provider returned an unrecognized model catalogue.", failure?.message)
    }

    @Test
    fun unknownProviderIsRejectedBeforeNetworkRequest() = runBlocking {
        val failure = runCatching {
            catalog.loadModels("unknown-provider", server.url("/v1").toString().trimEnd('/'), "key")
        }.exceptionOrNull()

        assertEquals("Unsupported assistant provider.", failure?.message)
        assertEquals(0, server.requestCount)
    }
}
