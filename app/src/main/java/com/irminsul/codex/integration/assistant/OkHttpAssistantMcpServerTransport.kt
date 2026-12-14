package com.irminsul.codex.integration.assistant

import com.irminsul.codex.domain.assistant.AssistantMcpConnectionResult
import com.irminsul.codex.domain.assistant.AssistantMcpRemoteTool
import com.irminsul.codex.domain.assistant.AssistantMcpServerConfiguration
import com.irminsul.codex.domain.assistant.AssistantMcpServerTransport
import com.irminsul.codex.domain.assistant.AssistantMcpToolResult
import com.irminsul.codex.domain.model.StructuredData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Streamable HTTP MCP transport. Uses platform certificate validation, disables redirects,
 * rejects private DNS targets, bounds responses, and resolves credentials only per request.
 */
class OkHttpAssistantMcpServerTransport(
    private val credentialResolver: (String) -> String? = { null },
    private val client: OkHttpClient = secureClient()
) : AssistantMcpServerTransport {
    private data class Session(
        val configuration: AssistantMcpServerConfiguration,
        val id: String?,
        val protocol: String
    )

    private val sessions = ConcurrentHashMap<String, Session>()
    private val pendingSessionIds = ConcurrentHashMap<String, String>()
    private val activeCalls = ConcurrentHashMap<String, MutableSet<Call>>()
    private val lifecycleLocks = ConcurrentHashMap<String, Any>()
    private val serverEpochs = ConcurrentHashMap<String, Long>()
    private val ids = AtomicLong()

    override suspend fun connect(configuration: AssistantMcpServerConfiguration): AssistantMcpConnectionResult =
        withContext(Dispatchers.IO) {
            // Reconnect starts from a clean lifecycle and cancels stale requests.
            disconnect(configuration.serverId)
            try {
                require(configuration.enabled)
                val endpoint = configuration.endpoint.toHttpUrl()
                require(endpoint.isHttps || endpoint.host in LOOPBACK)
                // OkHttp bypasses Dns.lookup for numeric IP literals. Reject non-public
                // literals here as well, otherwise HTTPS URLs can target loopback/private hosts.
                if (endpoint.host.contains(':') || endpoint.host.matches(Regex("[0-9.]+"))) {
                    require(InetAddress.getByName(endpoint.host).isPublicAddress())
                }
                val response = rpc(configuration, null, "initialize", JSONObject()
                    .put("protocolVersion", PROTOCOL)
                    .put("capabilities", JSONObject())
                    .put("clientInfo", JSONObject().put("name", "Irminsul").put("version", "1")))
                val result = response.getJSONObject("result")
                val protocol = result.optString("protocolVersion", PROTOCOL)
                require(protocol in SUPPORTED_PROTOCOLS)
                val session = Session(configuration, pendingSessionIds.remove(configuration.serverId), protocol)
                sessions[configuration.serverId] = session
                notify(session, "notifications/initialized")
                AssistantMcpConnectionResult.Connected
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                sessions.remove(configuration.serverId)
                pendingSessionIds.remove(configuration.serverId)
                AssistantMcpConnectionResult.Failed("The MCP server could not be connected securely.")
            }
        }

    override suspend fun disconnect(serverId: String) {
        val lock = lifecycleLocks.computeIfAbsent(serverId) { Any() }
        synchronized(lock) {
            serverEpochs.merge(serverId, 1L, Long::plus)
            sessions.remove(serverId)
            pendingSessionIds.remove(serverId)
            // Serialize revocation with call registration so no request can escape cancellation.
            activeCalls.remove(serverId)?.forEach(Call::cancel)
        }
    }

    override suspend fun listTools(serverId: String): List<AssistantMcpRemoteTool> = withContext(Dispatchers.IO) {
        val session = sessions[serverId] ?: throw IOException("MCP server is disconnected.")
        val tools = rpc(session.configuration, session, "tools/list", JSONObject())
            .getJSONObject("result").optJSONArray("tools")
            ?: throw IOException("MCP tools/list response did not contain tools.")
        require(tools.length() <= MAX_TOOLS)
        buildList {
            for (i in 0 until tools.length()) {
                val tool = tools.getJSONObject(i)
                val schema = tool.optJSONObject("inputSchema")
                    ?: throw IOException("MCP tool schema is missing.")
                add(AssistantMcpRemoteTool(
                    tool.getString("name"),
                    tool.optString("description").take(MAX_DESCRIPTION),
                    schema.toStructuredObject()
                ))
            }
        }
    }

    override suspend fun callTool(
        serverId: String,
        toolName: String,
        arguments: StructuredData.ObjectValue
    ): AssistantMcpToolResult = withContext(Dispatchers.IO) {
        val session = sessions[serverId] ?: throw IOException("MCP server is disconnected.")
        val result = rpc(session.configuration, session, "tools/call",
            JSONObject().put("name", toolName).put("arguments", arguments.toJsonObject()))
            .getJSONObject("result")
        val blocks = result.optJSONArray("content") ?: JSONArray()
        require(blocks.length() <= MAX_RESULT_BLOCKS)
        val text = buildList {
            for (i in 0 until blocks.length()) {
                val block = blocks.optJSONObject(i) ?: continue
                if (block.optString("type") == "text") add(block.optString("text").take(MAX_BLOCK_CHARS))
            }
        }
        require(text.sumOf(String::length) <= MAX_RESULT_CHARS)
        AssistantMcpToolResult(text, result.optBoolean("isError", false))
    }

    private fun notify(session: Session, method: String) {
        execute(session.configuration, session,
            JSONObject().put("jsonrpc", "2.0").put("method", method), allowEmpty = true)
    }

    private fun rpc(
        configuration: AssistantMcpServerConfiguration,
        session: Session?,
        method: String,
        params: JSONObject
    ): JSONObject {
        val id = ids.incrementAndGet()
        val payload = JSONObject().put("jsonrpc", "2.0").put("id", id)
            .put("method", method).put("params", params)
        val response = execute(configuration, session, payload, allowEmpty = false)
        if (response.has("error")) throw IOException("MCP JSON-RPC request failed.")
        require(response.optLong("id", -1L) == id) { "MCP response ID mismatch." }
        return response
    }

    private fun execute(
        configuration: AssistantMcpServerConfiguration,
        session: Session?,
        payload: JSONObject,
        allowEmpty: Boolean
    ): JSONObject {
        if (session != null && sessions[configuration.serverId] !== session) {
            throw IOException("MCP server connection is no longer active.")
        }
        val lock = lifecycleLocks.computeIfAbsent(configuration.serverId) { Any() }
        val epoch = synchronized(lock) {
            if (session != null && sessions[configuration.serverId] !== session) {
                throw IOException("MCP server connection is no longer active.")
            }
            serverEpochs[configuration.serverId] ?: 0L
        }
        val endpoint = configuration.endpoint.toHttpUrl()
        val request = Request.Builder().url(endpoint)
            .header("Accept", "application/json, text/event-stream")
            .header("MCP-Protocol-Version", session?.protocol ?: PROTOCOL)
            .apply { session?.id?.let { header(SESSION_HEADER, it) } }
            .apply {
                configuration.credentialReference?.let { reference ->
                    val token = credentialResolver(reference) ?: throw IOException("MCP credential unavailable.")
                    require(token.length <= MAX_CREDENTIAL_CHARS && token.none(Char::isISOControl))
                    header("Authorization", "Bearer $token")
                }
            }
            .post(payload.toString().toRequestBody(JSON))
            .build()
        val safeClient = client.newBuilder()
            .dns(SafeDns(allowLoopback = !endpoint.isHttps && endpoint.host in LOOPBACK))
            .followRedirects(false).followSslRedirects(false).build()
        val call = safeClient.newCall(request)
        val callsForServer = synchronized(lock) {
            val calls = activeCalls.computeIfAbsent(configuration.serverId) {
                ConcurrentHashMap.newKeySet<Call>()
            }
            if ((serverEpochs[configuration.serverId] ?: 0L) != epoch ||
                (session != null && sessions[configuration.serverId] !== session)
            ) {
                call.cancel()
            } else {
                calls.add(call)
            }
            calls
        }
        try {
            call.execute().use { response ->
            if (response.code in 300..399) throw IOException("MCP redirects are disabled.")
            if (!response.isSuccessful) throw IOException("MCP HTTP request failed.")
            response.header(SESSION_HEADER)?.let { pendingSessionIds[configuration.serverId] = it }
            val responseBody = response.body ?: throw IOException("MCP response body is missing.")
            val source = responseBody.source()
            // Read at most one byte beyond the accepted limit before rejecting the response.
            source.request(MAX_HTTP_RESPONSE_BYTES.toLong() + 1)
            if (source.buffer.size > MAX_HTTP_RESPONSE_BYTES) {
                throw IOException("MCP response exceeds the transport size limit.")
            }
            val body = source.readUtf8()
            if (body.isBlank()) {
                if (allowEmpty || response.code == 202) return JSONObject()
                throw IOException("MCP response body is empty.")
            }
            return if (response.header("Content-Type").orEmpty().contains("text/event-stream", true)) {
                body.lineSequence().filter { it.startsWith("data:") }
                    .map { it.removePrefix("data:").trim() }.lastOrNull { it.isNotBlank() }
                    ?.let(::JSONObject) ?: throw IOException("MCP event stream has no JSON result.")
            } else JSONObject(body)
            }
        } finally {
            synchronized(lock) {
                callsForServer.remove(call)
                if (callsForServer.isEmpty()) activeCalls.remove(configuration.serverId, callsForServer)
            }
        }
    }

    private fun JSONObject.toStructuredObject() = StructuredData.ObjectValue(
        keys().asSequence().associateWith { get(it).toStructured() }
    )

    private fun Any?.toStructured(): StructuredData = when (this) {
        null, JSONObject.NULL -> StructuredData.NullValue
        is JSONObject -> toStructuredObject()
        is JSONArray -> StructuredData.ArrayValue((0 until length()).map { get(it).toStructured() })
        is String -> StructuredData.StringValue(this)
        is Number -> StructuredData.NumberValue(toString())
        is Boolean -> StructuredData.BooleanValue(this)
        else -> throw IOException("Unsupported MCP JSON value.")
    }

    private fun StructuredData.toJson(): Any = when (this) {
        is StructuredData.ObjectValue -> toJsonObject()
        is StructuredData.ArrayValue -> JSONArray().also { a -> items.forEach { a.put(it.toJson()) } }
        is StructuredData.StringValue -> value
        is StructuredData.NumberValue -> value.toBigDecimalOrNull()
            ?: throw IllegalArgumentException("Invalid numeric argument.")
        is StructuredData.BooleanValue -> value
        StructuredData.NullValue -> JSONObject.NULL
    }

    private fun StructuredData.ObjectValue.toJsonObject() =
        JSONObject().also { json -> fields.forEach { (key, value) -> json.put(key, value.toJson()) } }

    companion object {
        private const val PROTOCOL = "2025-03-26"
        private const val SESSION_HEADER = "Mcp-Session-Id"
        private const val MAX_HTTP_RESPONSE_BYTES = 128 * 1024
        private const val MAX_TOOLS = 64
        private const val MAX_DESCRIPTION = 4_096
        private const val MAX_RESULT_BLOCKS = 32
        private const val MAX_BLOCK_CHARS = 16_384
        private const val MAX_RESULT_CHARS = 65_536
        private const val MAX_CREDENTIAL_CHARS = 8_192
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val LOOPBACK = setOf("localhost", "127.0.0.1", "::1")
        private val SUPPORTED_PROTOCOLS = setOf("2024-11-05", "2025-03-26", "2025-06-18")

        private fun secureClient() = OkHttpClient.Builder()
            .dns(SafeDns(false))
            .followRedirects(false).followSslRedirects(false)
            .connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS).callTimeout(30, TimeUnit.SECONDS).build()
    }
}

private class SafeDns(private val allowLoopback: Boolean) : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val addresses = Dns.SYSTEM.lookup(hostname)
        if (addresses.isEmpty() || addresses.any {
            if (allowLoopback && it.isLoopbackAddress) false else !it.isPublicAddress()
        }) throw UnknownHostException("MCP endpoint resolved to a non-public address.")
        return addresses
    }
}

private fun InetAddress.isPublicAddress(): Boolean {
    if (isAnyLocalAddress || isLoopbackAddress || isLinkLocalAddress || isSiteLocalAddress || isMulticastAddress) return false
    return when (this) {
        is Inet4Address -> {
            val b = address.map { it.toInt() and 0xff }
            !(b[0] == 0 || b[0] == 10 || b[0] == 127 ||
                (b[0] == 169 && b[1] == 254) || (b[0] == 172 && b[1] in 16..31) ||
                (b[0] == 192 && (b[1] == 0 || b[1] == 168)) ||
                (b[0] == 100 && b[1] in 64..127) ||
                (b[0] == 198 && b[1] in 18..19) ||
                (b[0] == 198 && b[1] == 51 && b[2] == 100) ||
                (b[0] == 203 && b[1] == 0 && b[2] == 113) || b[0] >= 224)
        }
        is Inet6Address -> {
            val b = address
            val first = b[0].toInt() and 0xff
            val second = b[1].toInt() and 0xff
            (first and 0xe0) == 0x20 &&
                !(first == 0x20 && second == 0x01 &&
                    (b[2].toInt() and 0xff) == 0x0d && (b[3].toInt() and 0xff) == 0xb8)
        }
        else -> false
    }
}
