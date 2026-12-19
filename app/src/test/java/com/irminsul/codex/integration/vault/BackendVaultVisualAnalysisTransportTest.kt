package com.irminsul.codex.integration.vault

import com.irminsul.codex.domain.assistant.AssistantProviderCredentialRepository
import com.irminsul.codex.domain.vault.VaultExtractionSource
import com.irminsul.codex.domain.vault.VaultVisualAnalysisConsent
import com.irminsul.codex.domain.vault.VaultVisualAnalysisProfile
import com.irminsul.codex.domain.vault.VaultVisualAnalysisRequest
import com.irminsul.codex.domain.vault.VaultVisualAnalysisState
import com.irminsul.codex.domain.vault.VaultVisualAnalysisJobProgress
import com.irminsul.codex.domain.vault.VaultVisualAnalysisJobStatus
import com.irminsul.codex.domain.vault.VaultVisualAnalysisTarget
import com.irminsul.codex.domain.vault.VaultVisualPagePayload
import com.irminsul.codex.integration.security.AutomationConnectionCredentials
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
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class BackendVaultVisualAnalysisTransportTest {
    private val server = MockWebServer()
    private lateinit var transport: BackendVaultVisualAnalysisTransport

    @Before fun setUp() {
        val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val serverCertificates = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        val clientCertificates = HandshakeCertificates.Builder()
            .addTrustedCertificate(certificate.certificate)
            .build()
        server.useHttps(serverCertificates.sslSocketFactory(), false)
        server.start()
        val client = OkHttpClient.Builder()
            .sslSocketFactory(clientCertificates.sslSocketFactory(), clientCertificates.trustManager)
            .build()
        transport = BackendVaultVisualAnalysisTransport(
            FakeConnection(server.url("/").toString().trimEnd('/')),
            FakeCredentials(),
            client
        )
    }

    @After fun tearDown() { server.shutdown() }

    @Test fun sendsAuthenticatedBoundedRequestAndValidatesReturnedProvenance() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"provider_id":"openrouter","configured":false}"""))
        server.enqueue(MockResponse().setResponseCode(204))
        server.enqueue(MockResponse().setResponseCode(202).setBody("""{"job_id":"123e4567-e89b-12d3-a456-426614174000","status":"PENDING"}"""))
        server.enqueue(MockResponse().setBody(
            """{"job_id":"123e4567-e89b-12d3-a456-426614174000","status":"SUCCEEDED","result":{"consent_id":"consent-123456789","source_document_id":"doc-1","source_revision":"sha256:0123456789abcdef","provider_id":"openrouter","model_id":"google/gemini-4-hydrogen","model_version":"gemini-4-hydrogen","page":2,"text":"A scanned invoice."}}"""
        ))

        val progress = mutableListOf<VaultVisualAnalysisJobProgress>()
        val result = transport.analyze(request(), listOf(page())) { progress += it }

        assertEquals(listOf(VaultVisualAnalysisJobStatus.PENDING, VaultVisualAnalysisJobStatus.SUCCEEDED), progress.map { it.status })
        assertEquals("A scanned invoice.", result.blocks.single().text)
        assertEquals(2, result.blocks.single().location?.page)
        assertEquals("openrouter/google/gemini-4-hydrogen", result.blocks.single().recognitionMethod)
        val status = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("GET", status.method)
        assertEquals("/v1/provider-credentials/openrouter", status.path)
        val provision = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("PUT", provision.method)
        val provisionBody = JSONObject(provision.body.readUtf8())
        assertEquals("provider-secret", provisionBody.getString("api_key"))
        val visual = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("POST", visual.method)
        assertEquals("/v1/visual-analysis/jobs", visual.path)
        assertEquals("Bearer device-token", visual.getHeader("Authorization"))
        val body = JSONObject(visual.body.readUtf8())
        assertFalse(body.has("api_key"))
        assertEquals("consent-123456789", body.getString("consent_id"))
        assertEquals("visual-provider-disclosure-v1", body.getString("consent_disclosure_version"))
        assertEquals("AQID", body.getString("image_base64"))
        val poll = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("GET", poll.method)
        assertEquals("/v1/visual-analysis/jobs/123e4567-e89b-12d3-a456-426614174000", poll.path)
    }

    @Test fun reusesMatchingBackendCredentialWithoutReprovisioning() = runBlocking {
        val fingerprintMac = Mac.getInstance("HmacSHA256")
        fingerprintMac.init(SecretKeySpec("provider-secret".toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val fingerprint = fingerprintMac.doFinal(
            "irminsul/provider-credential-fingerprint/v1".toByteArray(Charsets.UTF_8)
        ).joinToString("") { "%02x".format(it) }
        server.enqueue(MockResponse().setBody(
            """{"provider_id":"openrouter","configured":true,"fingerprint":"$fingerprint"}"""
        ))
        server.enqueue(MockResponse().setResponseCode(202).setBody("""{"job_id":"123e4567-e89b-12d3-a456-426614174000","status":"PENDING"}"""))
        server.enqueue(MockResponse().setBody(
            """{"job_id":"123e4567-e89b-12d3-a456-426614174000","status":"SUCCEEDED","result":{"consent_id":"consent-123456789","source_document_id":"doc-1","source_revision":"sha256:0123456789abcdef","provider_id":"openrouter","model_id":"google/gemini-4-hydrogen","page":2,"text":"Reused credential."}}"""
        ))

        val result = transport.analyze(request(), listOf(page()))

        assertEquals("Reused credential.", result.blocks.single().text)
        assertEquals(3, server.requestCount)
        assertEquals("GET", server.takeRequest(2, TimeUnit.SECONDS)!!.method)
        val visual = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("POST", visual.method)
        assertEquals("/v1/visual-analysis/jobs", visual.path)
        assertFalse(JSONObject(visual.body.readUtf8()).has("api_key"))
        val poll = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("GET", poll.method)
    }

    @Test fun rejectsResponseWithMismatchedSourceRevision() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"provider_id":"openrouter","configured":false}"""))
        server.enqueue(MockResponse().setResponseCode(204))
        server.enqueue(MockResponse().setResponseCode(202).setBody("""{"job_id":"123e4567-e89b-12d3-a456-426614174000","status":"PENDING"}"""))
        server.enqueue(MockResponse().setBody(
            """{"job_id":"123e4567-e89b-12d3-a456-426614174000","status":"SUCCEEDED","result":{"consent_id":"consent-123456789","source_document_id":"doc-1","source_revision":"different-revision","provider_id":"openrouter","model_id":"google/gemini-4-hydrogen","page":2,"text":"Untrusted result"}}"""
        ))
        try {
            transport.analyze(request(), listOf(page()))
            fail("Expected mismatched provenance to be rejected.")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("provenance"))
        }
    }

    @Test fun sendsSelectedPagesAndMapsPageSpecificResults() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"provider_id":"openrouter","configured":false}"""))
        server.enqueue(MockResponse().setResponseCode(204))
        server.enqueue(MockResponse().setResponseCode(202).setBody("""{"job_id":"123e4567-e89b-12d3-a456-426614174000","status":"PENDING"}"""))
        server.enqueue(MockResponse().setBody(
            """{"job_id":"123e4567-e89b-12d3-a456-426614174000","status":"SUCCEEDED","result":{"consent_id":"consent-123456789","source_document_id":"doc-1","source_revision":"sha256:0123456789abcdef","provider_id":"openrouter","model_id":"google/gemini-4-hydrogen","model_version":"gemini-4-hydrogen","pages":[{"page":2,"text":"Page two."},{"page":4,"text":"Page four."}],"state":"complete"}}"""
        ))
        val base = request()
        val targets = listOf(VaultVisualAnalysisTarget(2), VaultVisualAnalysisTarget(4))
        val consent = base.consent.copy(targets = targets)
        val multiRequest = base.copy(targets = targets, consent = consent)
        val pages = listOf(page(), page().copy(page = 4, bytes = byteArrayOf(4, 5, 6)))
        val result = transport.analyze(multiRequest, pages)
        assertEquals(listOf(2, 4), result.blocks.map { it.location?.page })
        assertEquals(listOf("Page two.", "Page four."), result.blocks.map { it.text })
        assertEquals(VaultVisualAnalysisState.COMPLETE, result.state)
        val status = server.takeRequest(2, TimeUnit.SECONDS)!!
        val provision = server.takeRequest(2, TimeUnit.SECONDS)!!
        val visual = server.takeRequest(2, TimeUnit.SECONDS)!!
        val payload = JSONObject(visual.body.readUtf8())
        assertEquals(2, payload.getJSONArray("pages").length())
        assertEquals(4, payload.getJSONArray("pages").getJSONObject(1).getInt("page"))
        assertFalse(payload.has("api_key"))
    }

    @Test fun resumesAcceptedJobWithGetOnlyAndReportsTerminalState() = runBlocking {
        server.enqueue(MockResponse().setBody(
            """{"job_id":"123e4567-e89b-12d3-a456-426614174000","status":"SUCCEEDED","result":{"consent_id":"consent-123456789","source_document_id":"doc-1","source_revision":"sha256:0123456789abcdef","provider_id":"openrouter","model_id":"google/gemini-4-hydrogen","model_version":"gemini-4-hydrogen","page":2,"text":"Recovered page result."}}"""
        ))
        val updates = mutableListOf<VaultVisualAnalysisJobProgress>()
        val result = transport.resume(
            request(),
            "123e4567-e89b-12d3-a456-426614174000"
        ) { updates += it }

        assertEquals(listOf("Recovered page result."), result.blocks.map { it.text })
        assertEquals(VaultVisualAnalysisJobStatus.SUCCEEDED, updates.single().status)
        val poll = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("GET", poll.method)
        assertEquals("/v1/visual-analysis/jobs/123e4567-e89b-12d3-a456-426614174000", poll.path)
        assertEquals("Bearer device-token", poll.getHeader("Authorization"))
        assertEquals(1, server.requestCount)
    }

    @Test fun refusesNonHttpsBackendBeforeSendingCredentials() = runBlocking {
        val insecure = BackendVaultVisualAnalysisTransport(
            FakeConnection("http://example.test"),
            FakeCredentials()
        )
        try {
            insecure.analyze(request(), listOf(page()))
            fail("Expected non-HTTPS backend to be rejected.")
        } catch (expected: java.io.IOException) {
            assertTrue(expected.message.orEmpty().contains("HTTPS"))
        }
        assertEquals(0, server.requestCount)
    }

    private fun request(): VaultVisualAnalysisRequest {
        val source = VaultExtractionSource(
            "doc-1", "scan.pdf", "application/pdf",
            "sha256:0123456789abcdef", 123L
        )
        val target = VaultVisualAnalysisTarget(2)
        val consent = VaultVisualAnalysisConsent(
            consentId = "consent-123456789",
            sourceDocumentId = source.documentId,
            sourceRevision = source.revision,
            providerId = "openrouter",
            modelId = "google/gemini-4-hydrogen",
            destinationEndpoint = "https://openrouter.ai/api/v1/chat/completions",
            task = "Describe this page.",
            targets = listOf(target),
            issuedAtEpochMillis = 1_797_379_200_000L
        )
        return VaultVisualAnalysisRequest(
            source, VaultVisualAnalysisProfile.GENERAL_DOCUMENT, consent.task,
            listOf(target), consent.providerId, consent.modelId, 4_000L, consent
        )
    }

    private fun page() = VaultVisualPagePayload(
        2, "image/jpeg", 1, 1, byteArrayOf(1, 2, 3),
        "sha256:0123456789abcdef"
    )

    private class FakeConnection(private val url: String) : AutomationConnectionCredentials {
        override fun baseUrl() = url
        override fun accessToken() = "device-token"
        override fun saveBaseUrl(value: String) = Unit
        override fun saveAccessToken(value: String) = Unit
        override fun clear() = Unit
    }

    private class FakeCredentials : AssistantProviderCredentialRepository {
        override suspend fun getApiKey(providerId: String) = "provider-secret"
        override suspend fun hasApiKey(providerId: String) = true
        override suspend fun saveApiKey(providerId: String, apiKey: String) = Unit
        override suspend fun clearApiKey(providerId: String) = Unit
    }
}
