package com.irminsul.codex.integration.automation

import com.irminsul.codex.domain.automation.RemoteAutomation
import com.irminsul.codex.integration.security.AutomationConnectionCredentials
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.Assert.assertThrows

class AutomationServiceRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var credentials: FakeCredentials
    private lateinit var repository: AutomationServiceRepository

    @Before fun setUp() {
        server = MockWebServer()
        server.start()
        credentials = FakeCredentials()
        repository = AutomationServiceRepository(credentials, OkHttpClient(), allowLocalHttpForTests = true)
    }

    @After fun tearDown() {
        server.shutdown()
    }

    @Test fun pairingExchangesSecretForEncryptedDeviceCredentialAndDoesNotRetainPairingSecret() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(201).setBody(
            """{"device_id":"device-1","access_token":"device-bearer-secret","created_at":123}"""
        ))
        repository.pair(server.url("/").toString(), "one-time-pairing-secret")

        val request = server.takeRequest()
        assertEquals("/v1/devices/enroll", request.path)
        assertEquals("one-time-pairing-secret", request.getHeader("X-Pairing-Token"))
        assertEquals(server.url("/").toString().removeSuffix("/"), credentials.baseUrlValue)
        assertEquals("device-bearer-secret", credentials.tokenValue)
        assertFalse(credentials.tokenValue!!.contains("one-time-pairing-secret"))
    }

    @Test fun pairingFailureDoesNotExposeServerResponseBody() {
        server.enqueue(MockResponse().setResponseCode(401).setBody("private pairing configuration"))
        val error = assertThrows(IllegalStateException::class.java) {
            runBlocking { repository.pair(server.url("/").toString(), "incorrect-token") }
        }
        assertFalse(error.message.orEmpty().contains("private pairing configuration"))
    }

    @Test fun rejectsOversizedChunkedResponses() {
        credentials.baseUrlValue = server.url("/").toString().removeSuffix("/")
        credentials.tokenValue = "stored-device-token"
        server.enqueue(MockResponse().setChunkedBody("x".repeat(1_048_577), 8192))
        val error = assertThrows(IllegalStateException::class.java) {
            runBlocking { repository.listRuns() }
        }
        assertTrue(error.message.orEmpty().contains("too large"))
    }

    @Test fun emptyScheduleResponseMapsToAnEmptyList() = runBlocking {
        credentials.baseUrlValue = server.url("/").toString().removeSuffix("/")
        credentials.tokenValue = "stored-device-token"
        server.enqueue(MockResponse().setBody("[]"))

        assertTrue(repository.listAutomations().isEmpty())
        assertEquals("/v1/automations", server.takeRequest().path)
    }

    @Test fun listsSchedulesWithDeviceBearerAuthentication() = runBlocking {
        credentials.baseUrlValue = server.url("/").toString().removeSuffix("/")
        credentials.tokenValue = "stored-device-token"
        server.enqueue(MockResponse().setBody(
            """[{"id":"schedule-1","name":"Daily review","agent_id":"agent-1","prompt":"Read-only summary","interval_minutes":1440,"enabled":true,"next_run_at":2000,"updated_at":1000}]"""
        ))

        val items = repository.listAutomations()
        val request = server.takeRequest()

        assertEquals("Bearer stored-device-token", request.getHeader("Authorization"))
        assertEquals("/v1/automations", request.path)
        assertEquals(1, items.size)
        assertEquals("Daily review", items.single().name)
        assertEquals(1440, items.single().intervalMinutes)
        assertTrue(items.single().enabled)
    }

    @Test fun listsRecentRunHistoryAndParsesApprovalMetadata() = runBlocking {
        credentials.baseUrlValue = server.url("/").toString().removeSuffix("/")
        credentials.tokenValue = "stored-device-token"
        val digest = "c".repeat(64)
        server.enqueue(MockResponse().setBody(
            """[{"id":"run-1","automation_id":null,"agent_id":"agent-1","prompt":"Review tasks","trigger_type":"manual","status":"AWAITING_APPROVAL","attempt":1,"max_attempts":3,"result":null,"error":null,"created_at":1000,"finished_at":null,"approval_summary":"Approve this action","approval_digest":"$digest","approved_digest":null}]"""
        ))

        val runs = repository.listRuns()
        val request = server.takeRequest()

        assertEquals("/v1/runs?limit=20", request.path)
        assertEquals(1, runs.size)
        assertEquals("AWAITING_APPROVAL", runs.single().status)
        assertEquals("Approve this action", runs.single().approvalSummary)
        assertEquals(digest, runs.single().approvalDigest)
    }

    @Test fun serverRevocationResponseClearsInvalidDeviceCredential() = runBlocking {
        credentials.baseUrlValue = server.url("/").toString().removeSuffix("/")
        credentials.tokenValue = "revoked-device-token"
        server.enqueue(MockResponse().setResponseCode(401).setBody("invalid token"))

        assertThrows(IllegalStateException::class.java) { runBlocking { repository.listAutomations() } }
        assertEquals(null, credentials.tokenValue)
        assertEquals(null, credentials.baseUrlValue)
    }

    @Test fun createScheduleSendsCompletePromptAndInterval() = runBlocking {
        credentials.baseUrlValue = server.url("/").toString().removeSuffix("/")
        credentials.tokenValue = "stored-device-token"
        server.enqueue(MockResponse().setResponseCode(201).setBody(
            """{"id":"schedule-2","name":"Weekly audit","agent_id":"agent-2","prompt":"Role and task","interval_minutes":10080,"enabled":true,"next_run_at":9000,"updated_at":1000}"""
        ))

        val item = repository.createAutomation("Weekly audit", "agent-2", "Role and task", 10080, true)
        val request = server.takeRequest()
        val body = request.body.readUtf8()

        assertEquals("POST", request.method)
        assertTrue(body.contains("\"prompt\":\"Role and task\""))
        assertTrue(body.contains("\"interval_minutes\":10080"))
        assertEquals("schedule-2", item.id)
    }

    @Test fun rejectsRemoteCleartextAndUrlCredentialInjection() {
        assertThrows(IllegalArgumentException::class.java) {
            repository.validateBaseUrl("http://automation.example.com")
        }
        assertThrows(IllegalArgumentException::class.java) {
            AutomationServiceRepository(credentials).validateBaseUrl("http://localhost")
        }
        assertThrows(IllegalArgumentException::class.java) {
            repository.validateBaseUrl("https://user:password@automation.example.com")
        }
        assertThrows(IllegalArgumentException::class.java) {
            repository.validateBaseUrl("https://automation.example.com/path")
        }
    }

    @Test fun deletesRemoteScheduleWithAuthenticatedRequest() = runBlocking {
        credentials.baseUrlValue = server.url("/").toString().removeSuffix("/")
        credentials.tokenValue = "stored-device-token"
        server.enqueue(MockResponse().setResponseCode(204))

        repository.deleteAutomation("schedule-1")
        val request = server.takeRequest()

        assertEquals("DELETE", request.method)
        assertEquals("/v1/automations/schedule-1", request.path)
        assertEquals("Bearer stored-device-token", request.getHeader("Authorization"))
    }

    @Test fun updatesSchedulePromptAndCadence() = runBlocking {
        credentials.baseUrlValue = server.url("/").toString().removeSuffix("/")
        credentials.tokenValue = "stored-device-token"
        server.enqueue(MockResponse().setBody(
            """{"id":"schedule-1","name":"Updated review","agent_id":"agent-1","prompt":"Updated instructions","interval_minutes":120,"enabled":false,"next_run_at":5000,"updated_at":2000}"""
        ))
        val item = RemoteAutomation("schedule-1", "Updated review", "agent-1", "Updated instructions", 120, false, 5000, 2000)

        val updated = repository.updateAutomation(item)
        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("/v1/automations/schedule-1", request.path)
        assertTrue(request.body.readUtf8().contains("Updated instructions"))
        assertEquals(120, updated.intervalMinutes)
        assertFalse(updated.enabled)
    }

    @Test fun approvalDecisionSendsExactDigestAndReturnsPendingSummary() = runBlocking {
        credentials.baseUrlValue = server.url("/").toString().removeSuffix("/")
        credentials.tokenValue = "stored-device-token"
        val digest = "a".repeat(64)
        server.enqueue(MockResponse().setBody(
            """{"id":"run-1","automation_id":"schedule-1","agent_id":"agent-1","prompt":"Task","trigger_type":"schedule","status":"PENDING","attempt":0,"max_attempts":3,"result":null,"error":null,"created_at":1000,"finished_at":null,"approval_summary":"Delete the requested record","approval_digest":"$digest"}"""
        ))

        val run = repository.decideApproval("run-1", digest, true)
        val request = server.takeRequest()

        assertEquals("/v1/runs/run-1/approval", request.path)
        assertTrue(request.body.readUtf8().contains(digest))
        assertEquals("Delete the requested record", run.approvalSummary)
        assertEquals(digest, run.approvalDigest)
    }

    @Test fun disconnectRevokesRemoteDeviceBeforeClearingLocalCredential() = runBlocking {
        credentials.baseUrlValue = server.url("/").toString().removeSuffix("/")
        credentials.tokenValue = "stored-device-token"
        server.enqueue(MockResponse().setResponseCode(204))
        repository.disconnect()

        val request = server.takeRequest()
        assertEquals("DELETE", request.method)
        assertEquals("Bearer stored-device-token", request.getHeader("Authorization"))
        assertEquals(null, credentials.tokenValue)
        assertEquals(null, credentials.baseUrlValue)
    }

    @Test fun disconnectKeepsCredentialWhenServerRevocationFails() = runBlocking {
        credentials.baseUrlValue = server.url("/").toString().removeSuffix("/")
        credentials.tokenValue = "stored-device-token"
        server.enqueue(MockResponse().setResponseCode(503).setBody("private server details"))

        assertThrows(IllegalStateException::class.java) { runBlocking { repository.disconnect() } }
        assertEquals("stored-device-token", credentials.tokenValue)
        assertTrue(credentials.baseUrlValue != null)
    }

@Test fun eventTriggerCrudUsesAuthenticatedEventTriggerEndpoints() = runBlocking {
        credentials.baseUrlValue = server.url("/").toString().removeSuffix("/")
        credentials.tokenValue = "stored-device-token"
        val triggerJson = """{"id":"trigger-1","name":"Project complete","agent_id":"agent-1","prompt":"Read-only summary","event_type":"project.completed","match_fields":{"status":"completed","private":true},"enabled":true,"created_at":1000,"updated_at":1000}"""
        server.enqueue(MockResponse().setResponseCode(201).setBody(triggerJson))

        val created = repository.createEventTrigger(
            "Project complete", "agent-1", "Read-only summary", "project.completed",
            mapOf("status" to "completed", "private" to true), true
        )
        val createRequest = server.takeRequest()
        val createBody = createRequest.body.readUtf8()

        assertEquals("POST", createRequest.method)
        assertEquals("/v1/event-triggers", createRequest.path)
        assertEquals("Bearer stored-device-token", createRequest.getHeader("Authorization"))
        val requestJson = org.json.JSONObject(createBody)
        assertEquals("project.completed", requestJson.getString("event_type"))
        val matchFields = requestJson.getJSONObject("match_fields")
        assertEquals("completed", matchFields.getString("status"))
        assertTrue(matchFields.getBoolean("private"))
        assertEquals("trigger-1", created.id)
        assertEquals("completed", created.matchFields["status"])

        server.enqueue(MockResponse().setBody("[$triggerJson]"))
        val listed = repository.listEventTriggers()
        assertEquals("/v1/event-triggers", server.takeRequest().path)
        assertEquals(1, listed.size)
        assertEquals("project.completed", listed.single().eventType)
        assertEquals(true, listed.single().matchFields["private"])

        server.enqueue(MockResponse().setBody(triggerJson))
        repository.updateEventTrigger(created.copy(name = "Updated trigger"))
        val updateRequest = server.takeRequest()
        assertEquals("PUT", updateRequest.method)
        assertEquals("/v1/event-triggers/trigger-1", updateRequest.path)

        server.enqueue(MockResponse().setResponseCode(204))
        repository.deleteEventTrigger("trigger-1")
        val deleteRequest = server.takeRequest()
        assertEquals("DELETE", deleteRequest.method)
        assertEquals("/v1/event-triggers/trigger-1", deleteRequest.path)
    }

    @Test fun eventSourceCredentialIsReturnedOnceAndRevocationUsesDeviceAuthentication() = runBlocking {
        credentials.baseUrlValue = server.url("/").toString().removeSuffix("/")
        credentials.tokenValue = "stored-device-token"
        server.enqueue(MockResponse().setResponseCode(201).setBody(
            """{"id":"source-1","name":"Issue tracker","event_types":["project.completed"],"created_at":1000,"revoked_at":null,"access_token":"one-time-source-secret"}"""
        ))
        val created = repository.createEventSource("Issue tracker", listOf("project.completed"))
        val createRequest = server.takeRequest()
        assertEquals("POST", createRequest.method)
        assertEquals("/v1/event-sources", createRequest.path)
        assertEquals("Bearer stored-device-token", createRequest.getHeader("Authorization"))
        assertEquals("Issue tracker", created.source.name)
        assertEquals(listOf("project.completed"), created.source.eventTypes)
        assertEquals("one-time-source-secret", created.accessToken)
        assertTrue(createRequest.body.readUtf8().contains("\"event_types\":[\"project.completed\"]"))

        server.enqueue(MockResponse().setBody(
            """[{"id":"source-1","name":"Issue tracker","event_types":["project.completed"],"created_at":1000,"revoked_at":null}]"""
        ))
        val listed = repository.listEventSources()
        assertEquals(1, listed.size)
        assertEquals(null, listed.single().revokedAtEpochSeconds)
        assertEquals("/v1/event-sources", server.takeRequest().path)

        server.enqueue(MockResponse().setResponseCode(204))
        repository.revokeEventSource("source-1")
        val revokeRequest = server.takeRequest()
        assertEquals("DELETE", revokeRequest.method)
        assertEquals("/v1/event-sources/source-1", revokeRequest.path)
        assertEquals("Bearer stored-device-token", revokeRequest.getHeader("Authorization"))
    }

    private class FakeCredentials : AutomationConnectionCredentials {
        var baseUrlValue: String? = null
        var tokenValue: String? = null
        override fun baseUrl() = baseUrlValue
        override fun accessToken() = tokenValue
        override fun saveBaseUrl(value: String) { baseUrlValue = value }
        override fun saveAccessToken(value: String) { tokenValue = value }
        override fun clear() { baseUrlValue = null; tokenValue = null }
    }
}
