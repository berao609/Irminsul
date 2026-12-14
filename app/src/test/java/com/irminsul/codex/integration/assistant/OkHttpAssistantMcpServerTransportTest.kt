package com.irminsul.codex.integration.assistant

import com.irminsul.codex.domain.assistant.AssistantMcpConnectionResult
import com.irminsul.codex.domain.assistant.AssistantMcpServerConfiguration
import com.irminsul.codex.domain.assistant.AssistantMcpToolResult
import com.irminsul.codex.domain.model.StructuredData
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.SocketPolicy
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeout
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import org.junit.Test

class OkHttpAssistantMcpServerTransportTest {
    @Test
    fun connectsListsToolsAndCallsThroughTheNegotiatedSession() {
        val server = MockWebServer()
        server.enqueue(json("""{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-03-26"}}""")
            .addHeader("Mcp-Session-Id", "session-test"))
        server.enqueue(MockResponse().setResponseCode(202))
        server.enqueue(json(
            """{"jsonrpc":"2.0","id":2,"result":{"tools":[{"name":"lookup","description":"Look up a public fact","inputSchema":{"type":"object","properties":{"query":{"type":"string"}},"required":["query"],"additionalProperties":false}}]}}"""
        ))
        server.enqueue(json(
            """{"jsonrpc":"2.0","id":3,"result":{"content":[{"type":"text","text":"reference result"}],"isError":false}}"""
        ))
        server.start()
        try {
            val transport = OkHttpAssistantMcpServerTransport(
                credentialResolver = { reference ->
                    if (reference == "credential-test") "test-token" else null
                }
            )
            val configuration = AssistantMcpServerConfiguration.create(
                serverId = "research",
                displayName = "Research",
                endpoint = server.url("/mcp").toString(),
                enabled = true,
                credentialReference = "credential-test"
            )
            assertTrue(kotlinx.coroutines.runBlocking { transport.connect(configuration) } is AssistantMcpConnectionResult.Connected)
            val tools = kotlinx.coroutines.runBlocking { transport.listTools("research") }
            assertEquals("lookup", tools.single().name)
            val result = kotlinx.coroutines.runBlocking {
                transport.callTool(
                    "research",
                    "lookup",
                    StructuredData.ObjectValue(mapOf("query" to StructuredData.StringValue("hello")))
                )
            }
            assertEquals(listOf("reference result"), result.textContent)
            assertEquals("Bearer test-token", server.takeRequest().getHeader("Authorization"))
            assertEquals("session-test", server.takeRequest().getHeader("Mcp-Session-Id"))
            assertEquals("session-test", server.takeRequest().getHeader("Mcp-Session-Id"))
            kotlinx.coroutines.runBlocking { transport.disconnect("research") }
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun disconnectCancelsAnInFlightRemoteToolRequest() = kotlinx.coroutines.runBlocking {
        val server = MockWebServer()
        server.enqueue(json("""{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-03-26"}}""")
            .addHeader("Mcp-Session-Id", "session-cancel"))
        server.enqueue(MockResponse().setResponseCode(202))
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        server.start()
        try {
            val transport = OkHttpAssistantMcpServerTransport()
            val configuration = AssistantMcpServerConfiguration.create(
                serverId = "cancel",
                displayName = "Cancellation test",
                endpoint = server.url("/mcp").toString(),
                enabled = true
            )
            assertMcpConnected(transport.connect(configuration))
            // Drain initialization and notifications before observing the tool call.
            assertMcpRequestReceived(server.takeRequest(2, TimeUnit.SECONDS))
            assertMcpRequestReceived(server.takeRequest(2, TimeUnit.SECONDS))
            // Keep the blocking MockWebServer takeRequest off runBlocking's event-loop thread.
            val pending = async(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    transport.callTool(
                        "cancel",
                        "slow",
                        StructuredData.ObjectValue(emptyMap())
                    )
                }
            }
            assertMcpRequestReceived(server.takeRequest(2, TimeUnit.SECONDS))
            transport.disconnect("cancel")
            val outcome = withTimeout(2_000) { pending.await() }
            assertMcpCallFailed(outcome)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun callTimeoutBoundsAStalledMcpServer() = kotlinx.coroutines.runBlocking {
        val server = MockWebServer()
        server.enqueue(json("""{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-03-26"}}""")
            .addHeader("Mcp-Session-Id", "session-timeout"))
        server.enqueue(MockResponse().setResponseCode(202))
        server.enqueue(json("""{"jsonrpc":"2.0","id":2,"result":{"content":[]}}""")
            .setBodyDelay(3, TimeUnit.SECONDS))
        server.start()
        try {
            val client = OkHttpClient.Builder().callTimeout(150, TimeUnit.MILLISECONDS).build()
            val transport = OkHttpAssistantMcpServerTransport(client = client)
            val configuration = AssistantMcpServerConfiguration.create(
                serverId = "timeout",
                displayName = "Timeout test",
                endpoint = server.url("/mcp").toString(),
                enabled = true
            )
            assertTrue(transport.connect(configuration) is AssistantMcpConnectionResult.Connected)
            server.takeRequest(2, TimeUnit.SECONDS)
            server.takeRequest(2, TimeUnit.SECONDS)
            val started = System.nanoTime()
            val failure = runCatching {
                transport.callTool("timeout", "slow", StructuredData.ObjectValue(emptyMap()))
            }
            val elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
            assertTrue(failure.isFailure)
            assertTrue("Configured timeout should stop a stalled MCP call promptly.", elapsedMillis < 1_500)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun malformedJsonRpcToolResultFailsClosed() = kotlinx.coroutines.runBlocking {
        val server = MockWebServer()
        server.enqueue(json("""{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-03-26"}}""")
            .addHeader("Mcp-Session-Id", "session-malformed"))
        server.enqueue(MockResponse().setResponseCode(202))
        server.enqueue(json("""{"jsonrpc":"2.0","id":2,"error":{"code":-32603,"message":"internal"}}"""))
        server.start()
        try {
            val transport = OkHttpAssistantMcpServerTransport()
            val configuration = AssistantMcpServerConfiguration.create(
                serverId = "malformed",
                displayName = "Malformed test",
                endpoint = server.url("/mcp").toString(),
                enabled = true
            )
            assertTrue(transport.connect(configuration) is AssistantMcpConnectionResult.Connected)
            server.takeRequest(2, TimeUnit.SECONDS)
            server.takeRequest(2, TimeUnit.SECONDS)
            val failed = runCatching {
                transport.callTool("malformed", "lookup", StructuredData.ObjectValue(emptyMap()))
            }
            assertTrue(failed.isFailure)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun redirectsAreRejectedDuringConnection() {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setResponseCode(302).addHeader("Location", "https://example.org/redirect")
        )
        server.start()
        try {
            val transport = OkHttpAssistantMcpServerTransport()
            val configuration = AssistantMcpServerConfiguration.create(
                serverId = "redirect",
                displayName = "Redirect",
                endpoint = server.url("/mcp").toString(),
                enabled = true
            )
            val result = kotlinx.coroutines.runBlocking { transport.connect(configuration) }
            assertTrue(result is AssistantMcpConnectionResult.Failed)
        } finally {
            server.shutdown()
        }
    }


    @Test
    fun rejectsPrivateAddressResolutionForHttpsEndpointsBeforeSendingRequests() {
        val server = MockWebServer()
        server.start()
        try {
            val transport = OkHttpAssistantMcpServerTransport()
            val endpoint = "https://127.0.0.1:${server.port}/mcp"
            val configuration = AssistantMcpServerConfiguration.create(
                serverId = "private-dns",
                displayName = "Private DNS test",
                endpoint = endpoint,
                enabled = true
            )

            val result = kotlinx.coroutines.runBlocking { transport.connect(configuration) }

            assertTrue(
                "HTTPS MCP endpoints must reject loopback/private DNS results.",
                result is AssistantMcpConnectionResult.Failed
            )
            assertTrue(
                "A rejected private destination must not receive an HTTP request.",
                server.takeRequest(100, TimeUnit.MILLISECONDS) == null
            )
        } finally {
            server.shutdown()
        }
    }

    private fun assertMcpConnected(result: AssistantMcpConnectionResult) {
        assertTrue("MCP test server should connect before cancellation is tested.",
            result is AssistantMcpConnectionResult.Connected)
    }

    private fun assertMcpRequestReceived(request: okhttp3.mockwebserver.RecordedRequest?) {
        assertTrue("Expected an MCP HTTP request to reach MockWebServer.", request != null)
    }

    private fun assertMcpCallFailed(outcome: Result<AssistantMcpToolResult>) {
        assertTrue("Disconnect must cancel the active HTTP request.", outcome.isFailure)
    }

    private fun json(body: String) = MockResponse()
        .setResponseCode(200)
        .addHeader("Content-Type", "application/json")
        .setBody(body)
}
