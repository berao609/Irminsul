package com.irminsul.codex.integration.automation

import com.irminsul.codex.domain.automation.AutomationConnection
import com.irminsul.codex.domain.automation.AutomationRepository
import com.irminsul.codex.domain.automation.RemoteEventSource
import com.irminsul.codex.domain.automation.CreatedEventSource
import com.irminsul.codex.domain.automation.RemoteAutomation
import com.irminsul.codex.domain.automation.RemoteAutomationRun
import com.irminsul.codex.domain.automation.RemoteEventTrigger
import com.irminsul.codex.integration.security.AutomationConnectionCredentials
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import okhttp3.ResponseBody
import okio.Buffer
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class AutomationServiceRepository(
    private val store: AutomationConnectionCredentials,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .followSslRedirects(false)
        .build(),
    private val allowLocalHttpForTests: Boolean = false
) : AutomationRepository {
    override suspend fun connection() = withContext(Dispatchers.IO) {
        AutomationConnection(store.baseUrl(), !store.accessToken().isNullOrBlank())
    }

    override suspend fun pair(baseUrl: String, pairingToken: String) = withContext(Dispatchers.IO) {
        val endpoint = validateBaseUrl(baseUrl)
        require(pairingToken.isNotBlank()) { "Enter the pairing token from your automation service administrator." }
        val response = execute(
            Request.Builder().url(endpoint + "/v1/devices/enroll")
                .header("X-Pairing-Token", pairingToken.trim())
                .post(emptyBody()).build()
        )
        val token = response.getString("access_token")
        require(token.isNotBlank()) { "The service returned an invalid device credential." }
        try {
            store.saveBaseUrl(endpoint)
            store.saveAccessToken(token)
        } catch (error: Exception) {
            runCatching {
                execute(Request.Builder().url(endpoint + "/v1/devices/me")
                    .header("Authorization", "Bearer " + token).delete().build())
            }
            runCatching { store.clear() }
            throw error
        }
    }

    override suspend fun disconnect() = withContext(Dispatchers.IO) {
        val tokenResult = runCatching { store.accessToken() }
        val token = tokenResult.getOrNull()
        if (tokenResult.isFailure) {
            store.clear()
            throw IllegalStateException("The device credential could not be decrypted. It was removed locally, but server-side revocation could not be confirmed; revoke this device in server administration.")
        }
        if (token.isNullOrBlank()) {
            store.clear()
            return@withContext
        }
        val url = store.baseUrl()
            ?: throw IllegalStateException("The service URL is missing. Reconnect before revoking this device.")
        execute(Request.Builder().url(validateBaseUrl(url) + "/v1/devices/me")
            .header("Authorization", "Bearer " + token).delete().build())
        store.clear()
    }

    override suspend fun listEventSources() = withContext(Dispatchers.IO) {
        executeArray(authenticated("/v1/event-sources")).toEventSources()
    }

    override suspend fun createEventSource(name: String, eventTypes: List<String>) = withContext(Dispatchers.IO) {
        require(name.trim().isNotEmpty() && name.trim().length <= 80)
        require(eventTypes.isNotEmpty() && eventTypes.size <= 20)
        val response = execute(authenticated("/v1/event-sources", jsonObject(
            "name" to name.trim(), "event_types" to JSONArray(eventTypes)
        ), "POST"))
        val source = eventSource(response)
        val token = response.getString("access_token")
        require(token.isNotBlank()) { "The service returned an invalid event-source credential." }
        CreatedEventSource(source, token)
    }

    override suspend fun revokeEventSource(id: String) = withContext(Dispatchers.IO) {
        execute(authenticated("/v1/event-sources/" + path(id), method = "DELETE"))
        Unit
    }

    override suspend fun listEventTriggers() = withContext(Dispatchers.IO) {
        executeArray(authenticated("/v1/event-triggers")).toEventTriggers()
    }

    override suspend fun createEventTrigger(
        name: String, agentId: String, prompt: String, eventType: String,
        matchFields: Map<String, Any?>, enabled: Boolean
    ) = withContext(Dispatchers.IO) {
        eventTrigger(execute(authenticated("/v1/event-triggers", jsonObject(
            "name" to name, "agent_id" to agentId, "prompt" to prompt,
            "event_type" to eventType, "match_fields" to matchFields.toJsonObject(),
            "enabled" to enabled
        ), "POST")))
    }

    override suspend fun updateEventTrigger(item: RemoteEventTrigger) = withContext(Dispatchers.IO) {
        eventTrigger(execute(authenticated("/v1/event-triggers/" + path(item.id), jsonObject(
            "name" to item.name, "agent_id" to item.agentId, "prompt" to item.prompt,
            "event_type" to item.eventType, "match_fields" to item.matchFields.toJsonObject(),
            "enabled" to item.enabled
        ), "PUT")))
    }

    override suspend fun deleteEventTrigger(id: String) = withContext(Dispatchers.IO) {
        execute(authenticated("/v1/event-triggers/" + path(id), method = "DELETE"))
        Unit
    }

    override suspend fun listAutomations() = withContext(Dispatchers.IO) {
        executeArray(authenticated("/v1/automations")).toAutomations()
    }

    override suspend fun createAutomation(name: String, agentId: String, prompt: String, intervalMinutes: Int, enabled: Boolean) =
        withContext(Dispatchers.IO) {
            require(intervalMinutes in 15..10080) { "Schedules must run every 15 minutes to 7 days." }
            automation(execute(authenticated("/v1/automations", jsonObject(
                "name" to name, "agent_id" to agentId, "prompt" to prompt,
                "interval_minutes" to intervalMinutes, "enabled" to enabled
            ), "POST")))
        }

    override suspend fun updateAutomation(item: RemoteAutomation) = withContext(Dispatchers.IO) {
        automation(execute(authenticated("/v1/automations/" + path(item.id), jsonObject(
            "name" to item.name, "agent_id" to item.agentId, "prompt" to item.prompt,
            "interval_minutes" to item.intervalMinutes, "enabled" to item.enabled
        ), "PUT")))
    }

    override suspend fun deleteAutomation(id: String) = withContext(Dispatchers.IO) {
        execute(authenticated("/v1/automations/" + path(id), method = "DELETE"))
        Unit
    }

    override suspend fun runAutomation(id: String) = withContext(Dispatchers.IO) {
        run(execute(authenticated("/v1/automations/" + path(id) + "/run", method = "POST")))
    }

    override suspend fun listRuns(limit: Int) = withContext(Dispatchers.IO) {
        require(limit in 1..200)
        executeArray(authenticated("/v1/runs?limit=" + limit)).toRuns()
    }

    override suspend fun cancelRun(id: String) = withContext(Dispatchers.IO) {
        run(execute(authenticated("/v1/runs/" + path(id) + "/cancel", method = "POST")))
    }

    override suspend fun decideApproval(id: String, digest: String, approved: Boolean) = withContext(Dispatchers.IO) {
        run(execute(authenticated("/v1/runs/" + path(id) + "/approval", jsonObject(
            "action_digest" to digest, "approved" to approved
        ), "POST")))
    }

    private fun authenticated(path: String, payload: JSONObject? = null, method: String = "GET"): Request {
        val base = store.baseUrl() ?: throw IllegalStateException("Pair this device with an automation service first.")
        val token = store.accessToken() ?: throw IllegalStateException("This device is not paired.")
        val builder = Request.Builder().url(validateBaseUrl(base) + path).header("Authorization", "Bearer " + token)
        return when (method) {
            "POST" -> builder.post((payload?.toString() ?: "").toRequestBody(JSON))
            "PUT" -> builder.put((payload ?: JSONObject()).toString().toRequestBody(JSON))
            "DELETE" -> builder.delete()
            else -> builder.get()
        }.build()
    }

    private fun execute(request: Request): JSONObject {
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                if (response.code == 401 && request.header("Authorization") != null) {
                    runCatching { store.clear() }
                }
                throw IllegalStateException(errorMessage(response.code))
            }
            if (response.code == 204) return JSONObject()
            val body = response.body ?: throw IllegalStateException("The automation service returned an empty response.")
            if (body.contentLength() > MAX_RESPONSE_BYTES) throw IllegalStateException("The automation service response was too large.")
            val payload = readBounded(body)
            return try { JSONObject(payload) } catch (_: JSONException) {
                throw IllegalStateException("The automation service returned an invalid response.")
            }
        }
    }

    private fun executeArray(request: Request): JSONArray {
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                if (response.code == 401 && request.header("Authorization") != null) {
                    runCatching { store.clear() }
                }
                throw IllegalStateException(errorMessage(response.code))
            }
            val body = response.body ?: throw IllegalStateException("The automation service returned an empty response.")
            if (body.contentLength() > MAX_RESPONSE_BYTES) throw IllegalStateException("The automation service response was too large.")
            val payload = readBounded(body)
            return try { JSONArray(payload) } catch (_: JSONException) {
                throw IllegalStateException("The automation service returned an invalid response.")
            }
        }
    }

    private fun readBounded(body: ResponseBody): String {
        val buffer = Buffer()
        val source = body.source()
        while (buffer.size <= MAX_RESPONSE_BYTES) {
            val remaining = MAX_RESPONSE_BYTES + 1 - buffer.size
            val read = source.read(buffer, minOf(8192L, remaining))
            if (read == -1L) break
        }
        if (buffer.size > MAX_RESPONSE_BYTES) {
            throw IllegalStateException("The automation service response was too large.")
        }
        return buffer.readUtf8()
    }

    private fun JSONArray.toAutomations(): List<RemoteAutomation> =
        (0 until length()).map { index -> automation(getJSONObject(index)) }

    private fun JSONArray.toRuns(): List<RemoteAutomationRun> =
        (0 until length()).map { index -> run(getJSONObject(index)) }

    private fun JSONArray.toEventSources(): List<RemoteEventSource> =
        (0 until length()).map { index -> eventSource(getJSONObject(index)) }

    private fun eventSource(json: JSONObject) = RemoteEventSource(
        id = json.getString("id"),
        name = json.getString("name"),
        eventTypes = json.getJSONArray("event_types").let { values ->
            (0 until values.length()).map(values::getString)
        },
        createdAtEpochSeconds = json.getLong("created_at"),
        revokedAtEpochSeconds = if (json.isNull("revoked_at")) null else json.getLong("revoked_at")
    )

    private fun JSONArray.toEventTriggers(): List<RemoteEventTrigger> =
        (0 until length()).map { index -> eventTrigger(getJSONObject(index)) }

    private fun eventTrigger(json: JSONObject) = RemoteEventTrigger(
        id = json.getString("id"), name = json.getString("name"),
        agentId = json.getString("agent_id"), prompt = json.getString("prompt"),
        eventType = json.getString("event_type"),
        matchFields = json.getJSONObject("match_fields").toScalarMap(),
        enabled = json.getBoolean("enabled"), updatedAtEpochSeconds = json.getLong("updated_at")
    )

    private fun JSONObject.toScalarMap(): Map<String, Any?> =
        keys().asSequence().associateWith { key ->
            opt(key).let { value -> if (value === JSONObject.NULL) null else value }
        }

    private fun Map<String, Any?>.toJsonObject(): JSONObject =
        JSONObject().apply { forEach { (key, value) -> put(key, value ?: JSONObject.NULL) } }

    private fun automation(json: JSONObject) = RemoteAutomation(
        id = json.getString("id"), name = json.getString("name"), agentId = json.getString("agent_id"),
        prompt = json.getString("prompt"), intervalMinutes = json.getInt("interval_minutes"),
        enabled = json.getBoolean("enabled"), nextRunAtEpochSeconds = json.getLong("next_run_at"),
        updatedAtEpochSeconds = json.getLong("updated_at")
    )

    private fun run(json: JSONObject) = RemoteAutomationRun(
        id = json.getString("id"),
        automationId = json.optString("automation_id").takeUnless { it == "null" || it.isBlank() },
        agentId = json.getString("agent_id"), prompt = json.getString("prompt"),
        triggerType = json.getString("trigger_type"), status = json.getString("status"),
        attempt = json.getInt("attempt"), maxAttempts = json.getInt("max_attempts"),
        result = json.optString("result").takeUnless { it == "null" || it.isBlank() },
        error = json.optString("error").takeUnless { it == "null" || it.isBlank() },
        createdAtEpochSeconds = json.getLong("created_at"),
        finishedAtEpochSeconds = if (json.isNull("finished_at")) null else json.optLong("finished_at"),
        approvalSummary = json.optString("approval_summary").takeUnless { it == "null" || it.isBlank() },
        approvalDigest = json.optString("approval_digest").takeUnless { it == "null" || it.isBlank() }
    )

    internal fun validateBaseUrl(value: String): String {
        val trimmed = value.trim().trimEnd('/')
        val uri = try { URI(trimmed) } catch (_: Exception) {
            throw IllegalArgumentException("Enter a valid HTTPS automation service URL.")
        }
        val local = uri.host in setOf("localhost", "127.0.0.1", "::1")
        require(uri.scheme == "https" || (allowLocalHttpForTests && uri.scheme == "http" && local)) {
            "Use HTTPS for remote servers. HTTP is allowed only for localhost testing."
        }
        require(!uri.host.isNullOrBlank() && uri.userInfo == null && uri.query == null && uri.fragment == null) {
            "The automation service URL must not contain credentials, query parameters, or fragments."
        }
        require(uri.rawPath.isNullOrEmpty() || uri.rawPath == "/") {
            "Enter the service origin without an API path."
        }
        return trimmed
    }

    private fun path(value: String) = URLEncoder.encode(value, Charsets.UTF_8.name())
    private fun emptyBody() = ByteArray(0).toRequestBody(null)
    private fun jsonObject(vararg values: Pair<String, Any>) = JSONObject().apply {
        values.forEach { (key, value) -> put(key, value) }
    }
    private fun errorMessage(code: Int) = when (code) {
        401 -> "The service rejected authorization. Check the pairing token or pair this device again."
        404 -> "The requested automation resource was not found."
        409 -> "The run changed state on the server. Refresh and try again."
        422 -> "The service rejected the request. Check the submitted details."
        in 500..599 -> "The automation service is temporarily unavailable."
        else -> "The automation service returned HTTP " + code + "."
    }

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()
        const val MAX_RESPONSE_BYTES = 1_048_576L
    }
}
