package com.irminsul.codex.integration.assistant

import com.irminsul.codex.domain.assistant.AssistantMcpConnectionResult
import com.irminsul.codex.domain.assistant.AssistantMcpServerConfiguration
import com.irminsul.codex.domain.model.StructuredData
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    private fun json(body: String) = MockResponse()
        .setResponseCode(200)
        .addHeader("Content-Type", "application/json")
        .setBody(body)
}
