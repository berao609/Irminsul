package com.irminsul.codex.integration.vault

import com.irminsul.codex.domain.assistant.AssistantProviderConfiguration
import com.irminsul.codex.domain.assistant.AssistantProviderCredentialRepository
import com.irminsul.codex.domain.assistant.AssistantProviderSettingsRepository
import com.irminsul.codex.domain.vault.VaultExtractionSource
import com.irminsul.codex.domain.vault.VaultVisualAnalysisConsent
import com.irminsul.codex.domain.vault.VaultVisualAnalysisProfile
import com.irminsul.codex.domain.vault.VaultVisualAnalysisRequest
import com.irminsul.codex.domain.vault.VaultVisualAnalysisTarget
import com.irminsul.codex.domain.vault.VaultVisualPagePayload
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class OpenAiCompatibleVaultVisualAnalysisTransportTest {
    private val server = MockWebServer()
    private lateinit var client: OkHttpClient
    private lateinit var settings: FakeSettings
    private lateinit var credentials: FakeCredentials
    private lateinit var transport: OpenAiCompatibleVaultVisualAnalysisTransport

    @Before fun setUp() {
        val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val serverCertificates = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        val clientCertificates = HandshakeCertificates.Builder()
            .addTrustedCertificate(certificate.certificate)
            .build()
        server.useHttps(serverCertificates.sslSocketFactory(), false)
        server.start()
        client = OkHttpClient.Builder()
            .sslSocketFactory(clientCertificates.sslSocketFactory(), clientCertificates.trustManager)
            .build()
        settings = FakeSettings(configuration())
        credentials = FakeCredentials()
        transport = OpenAiCompatibleVaultVisualAnalysisTransport(settings, credentials, client)
    }

    @After fun tearDown() { server.shutdown() }

    @Test fun sendsBoundedBase64ImageAndRetainsExactPageProvenance() = runBlocking {
        server.enqueue(MockResponse().setBody(
            """{"model":"gemini-4-hydrogen","choices":[{"message":{"content":"A scanned invoice with a visible total."}}]}"""
        ))

        val result = transport.analyze(request(), listOf(page()))

        assertEquals("gemini-4-hydrogen", result.modelVersion)
        assertEquals("A scanned invoice with a visible total.", result.blocks.single().text)
        assertEquals(2, result.blocks.single().location?.page)
        assertEquals("gemini/gemini-4-hydrogen", result.blocks.single().recognitionMethod)
        assertEquals("COMPLETE", result.state.name)

        val recorded = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("POST", recorded.method)
        assertEquals("/v1beta/openai/chat/completions", recorded.path)
        assertEquals("Bearer visual-test-key", recorded.getHeader("Authorization"))
        val body = JSONObject(recorded.body.readUtf8())
        assertEquals("gemini-4-hydrogen", body.getString("model"))
        val content = body.getJSONArray("messages").getJSONObject(0).getJSONArray("content")
        assertEquals("text", content.getJSONObject(0).getString("type"))
        assertTrue(content.getJSONObject(0).getString("text").contains("Describe this page."))
        assertEquals("image_url", content.getJSONObject(1).getString("type"))
        assertEquals(
            "data:image/png;base64,AQID",
            content.getJSONObject(1).getJSONObject("image_url").getString("url")
        )
    }

    @Test fun rejectsChangedProviderOrModelBeforeNetworkAccess() = runBlocking {
        settings.configuration = configuration().copy(model = "different-model")

        try {
            transport.analyze(request(), listOf(page()))
            fail("Expected a changed model to be rejected.")
        } catch (expected: java.io.IOException) {
            assertTrue(expected.message.orEmpty().contains("no longer matches"))
        }
        assertEquals(0, server.requestCount)
    }


    @Test fun rejectsEndpointChangesAfterUserConfirmation() = runBlocking {
        settings.configuration = configuration().copy(
            endpoint = server.url("/different-endpoint").toString().trimEnd('/')
        )

        try {
            transport.analyze(request(), listOf(page()))
            fail("Expected a changed endpoint to be rejected.")
        } catch (expected: java.io.IOException) {
            assertTrue(expected.message.orEmpty().contains("no longer matches"))
        }
        assertEquals(0, server.requestCount)
    }

    @Test fun doesNotFollowProviderRedirects() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", server.url("/redirected")))

        try {
            transport.analyze(request(), listOf(page()))
            fail("Expected redirect rejection.")
        } catch (expected: java.io.IOException) {
            assertTrue(expected.message.orEmpty().contains("HTTP 302"))
        }
        assertEquals(1, server.requestCount)
    }

    private fun configuration() = AssistantProviderConfiguration(
        providerId = "gemini",
        endpoint = server.url("/v1beta/openai").toString().trimEnd('/'),
        model = "gemini-4-hydrogen"
    )

    private fun request(): VaultVisualAnalysisRequest {
        val source = VaultExtractionSource("doc-1", "scan.pdf", "application/pdf", "revision-1", 10)
        val target = VaultVisualAnalysisTarget(page = 2)
        val consent = VaultVisualAnalysisConsent(
            consentId = "consent-1",
            sourceDocumentId = source.documentId,
            sourceRevision = source.revision,
            providerId = "gemini",
            modelId = "gemini-4-hydrogen",
            destinationEndpoint = configuration().endpoint.trimEnd('/') + "/chat/completions",
            task = "Describe this page.",
            targets = listOf(target),
            issuedAtEpochMillis = 1_797_379_200_000L
        )
        return VaultVisualAnalysisRequest(
            source = source,
            profile = VaultVisualAnalysisProfile.GENERAL_DOCUMENT,
            task = consent.task,
            targets = listOf(target),
            providerId = consent.providerId,
            modelId = consent.modelId,
            maxOutputCharacters = 4000,
            consent = consent
        )
    }

    private fun page() = VaultVisualPagePayload(
        page = 2,
        mimeType = "image/png",
        width = 1,
        height = 1,
        bytes = byteArrayOf(1, 2, 3),
        sourceRevision = "revision-1"
    )

    private class FakeSettings(var configuration: AssistantProviderConfiguration?) :
        AssistantProviderSettingsRepository {
        override suspend fun loadConfiguration() = configuration
        override suspend fun hasCurrentConsent(configuration: AssistantProviderConfiguration) = false
        override suspend fun saveConfiguration(configuration: AssistantProviderConfiguration) { this.configuration = configuration }
        override suspend fun grantConsent(configuration: AssistantProviderConfiguration) = Unit
        override suspend fun revokeConsent() = Unit
    }

    private class FakeCredentials : AssistantProviderCredentialRepository {
        override suspend fun getApiKey(providerId: String) = "visual-test-key"
        override suspend fun hasApiKey(providerId: String) = true
        override suspend fun saveApiKey(providerId: String, apiKey: String) = Unit
        override suspend fun clearApiKey(providerId: String) = Unit
    }
}
