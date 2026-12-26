package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.model.StructuredData
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantMcpCapabilityFactoryTest {
    private fun objectValue(vararg fields: Pair<String, StructuredData>) =
        StructuredData.ObjectValue(mapOf(*fields))

    private fun remoteTool(
        name: String = "lookup",
        schema: StructuredData.ObjectValue = objectValue(
            "type" to StructuredData.StringValue("object"),
            "properties" to objectValue(
                "query" to objectValue(
                    "type" to StructuredData.StringValue("string"),
                    "minLength" to StructuredData.NumberValue("2"),
                    "maxLength" to StructuredData.NumberValue("100")
                )
            ),
            "required" to StructuredData.ArrayValue(listOf(StructuredData.StringValue("query"))),
            "additionalProperties" to StructuredData.BooleanValue(false)
        )
    ) = AssistantMcpRemoteTool(name, "Look up a public reference", schema)

    private val invoker = AssistantMcpToolInvoker { _, _, _ ->
        AssistantMcpToolResult(listOf("untrusted result"))
    }

    @Test
    fun remoteToolsAreNamespacedAndAlwaysConfirmable() {
        val manifest = AssistantMcpCapabilityFactory.create(
            "example-server", "Example server", "1", listOf(remoteTool()), invoker
        )
        assertEquals("mcp.example-server", manifest.id)
        assertEquals("mcp.example-server.lookup", manifest.tools.single().registration.definition.id)
        assertEquals(AssistantToolRisk.CONSEQUENTIAL, manifest.tools.single().registration.definition.risk)
        assertEquals(
            setOf(AssistantCapabilityPermission.NETWORK_ACCESS, AssistantCapabilityPermission.EXTERNAL_SIDE_EFFECT),
            manifest.tools.single().requiredPermissions
        )
        assertEquals(2, manifest.tools.single().registration.definition.parameters.single().minLength)
    }

    @Test
    fun unsupportedOrOpenEndedSchemasAreRejected() {
        val openSchema = objectValue(
            "type" to StructuredData.StringValue("object"),
            "properties" to objectValue(),
            "additionalProperties" to StructuredData.BooleanValue(true)
        )
        assertThrows(IllegalArgumentException::class.java) {
            AssistantMcpCapabilityFactory.create(
                "example-server", "Example server", "1", listOf(remoteTool(schema = openSchema)), invoker
            )
        }
        val unsupportedSchema = objectValue(
            "type" to StructuredData.StringValue("object"),
            "properties" to objectValue(
                "query" to objectValue("type" to StructuredData.StringValue("array"))
            )
        )
        assertThrows(IllegalArgumentException::class.java) {
            AssistantMcpCapabilityFactory.create(
                "example-server", "Example server", "1", listOf(remoteTool(schema = unsupportedSchema)), invoker
            )
        }
    }

    @Test
    fun duplicateRemoteToolNamesAreRejectedCaseInsensitively() {
        assertThrows(IllegalArgumentException::class.java) {
            AssistantMcpCapabilityFactory.create(
                "example-server", "Example server", "1",
                listOf(remoteTool("Lookup"), remoteTool("lookup")), invoker
            )
        }
    }

    @Test
    fun remoteToolCountAndDescriptionAreBounded() {
        assertThrows(IllegalArgumentException::class.java) {
            AssistantMcpCapabilityFactory.create(
                "example-server", "Example server", "1",
                List(AssistantMcpCapabilityFactory.MAX_TOOLS + 1) { remoteTool("tool$it") }, invoker
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            AssistantMcpCapabilityFactory.create(
                "example-server", "Example server", "1",
                listOf(remoteTool().copy(description = "x".repeat(
                    AssistantMcpCapabilityFactory.MAX_DESCRIPTION_CHARS + 1
                ))), invoker
            )
        }
    }

    @Test
    fun mcpExecutionRequiresGrantAndExactCallApproval() = runBlocking {
        val manifest = AssistantMcpCapabilityFactory.create(
            "example-server", "Example server", "1", listOf(remoteTool()), invoker
        )
        val noGrant = AssistantCapabilityRegistry(listOf(manifest), emptyList())
        val blocked = AssistantToolDispatcher(noGrant).dispatchAsync(
            AssistantToolCall("call-1", "mcp.example-server.lookup", objectValue(
                "query" to StructuredData.StringValue("hello")
            )),
            AssistantToolExecutionPolicy(canExecuteActions = true)
        )
        assertEquals(AssistantToolDispatchStatus.UNKNOWN_TOOL, blocked.status)

        val grant = AssistantCapabilityGrant(
            manifest.id, manifest.version,
            setOf(AssistantCapabilityPermission.NETWORK_ACCESS, AssistantCapabilityPermission.EXTERNAL_SIDE_EFFECT)
        )
        val registry = AssistantCapabilityRegistry(listOf(manifest), listOf(grant))
        val dispatcher = AssistantToolDispatcher(registry)
        val arguments = objectValue("query" to StructuredData.StringValue("hello"))
        val call = AssistantToolCall("call-2", "mcp.example-server.lookup", arguments)
        val preview = dispatcher.dispatchAsync(
            call,
            AssistantToolExecutionPolicy(canExecuteActions = true)
        )
        assertEquals(AssistantToolDispatchStatus.CONFIRMATION_REQUIRED, preview.status)
        assertFalse(preview.confirmationSummary.isNullOrBlank())
        assertTrue(preview.confirmationSummary!!.contains("query=\"hello\""))

        val approved = dispatcher.dispatchAsync(
            call,
            AssistantToolExecutionPolicy(canExecuteActions = true),
            AssistantToolConfirmation.Approved(call.callId, call.arguments)
        )
        assertEquals(AssistantToolDispatchStatus.SUCCESS, approved.status)
        assertEquals("untrusted_mcp_result",
            (approved.output?.fields?.get("source") as StructuredData.StringValue).value)
    }

    @Test
    fun journaledMcpCallFailsClosedWithoutVerifiedServerIdempotencyContract() = runBlocking {
        val manifest = AssistantMcpCapabilityFactory.create(
            "example-server", "Example server", "1", listOf(remoteTool()), invoker
        )
        val grant = AssistantCapabilityGrant(
            manifest.id, manifest.version,
            setOf(AssistantCapabilityPermission.NETWORK_ACCESS, AssistantCapabilityPermission.EXTERNAL_SIDE_EFFECT)
        )
        val arguments = objectValue("query" to StructuredData.StringValue("hello"))
        val call = AssistantToolCall("call-durable-unsupported", "mcp.example-server.lookup", arguments)
        val result = AssistantToolDispatcher(AssistantCapabilityRegistry(listOf(manifest), listOf(grant)))
            .dispatchAsync(
                call,
                AssistantToolExecutionPolicy(canExecuteActions = true),
                AssistantToolConfirmation.Approved(call.callId, call.arguments),
                AssistantToolExecutionIdentity("run-1", "step-1", call.callId, "key-1")
            )
        assertEquals(AssistantToolDispatchStatus.DURABLE_EXECUTION_UNSUPPORTED, result.status)
    }

    @Test
    fun queryableMcpReceiptCanResolveAnUncertainCallWithoutReplayingIt() = runBlocking {
        val durableInvoker = object : AssistantMcpDurableToolInvoker {
            override val effectGuarantee = AssistantMcpEffectGuarantee.SERVER_QUERYABLE_RECEIPT
            override suspend fun callTool(serverId: String, toolName: String, arguments: StructuredData.ObjectValue) =
                AssistantMcpToolResult(listOf("legacy path"))
            override suspend fun callToolDurably(
                serverId: String,
                toolName: String,
                arguments: StructuredData.ObjectValue,
                identity: AssistantToolExecutionIdentity
            ): AssistantMcpToolResult = throw java.io.IOException("response lost after dispatch")
            override suspend fun reconcileToolCall(
                serverId: String,
                toolName: String,
                arguments: StructuredData.ObjectValue,
                identity: AssistantToolExecutionIdentity
            ) = AssistantMcpEffectReconciliation.Completed(AssistantMcpToolResult(listOf("verified completion")))
        }
        val manifest = AssistantMcpCapabilityFactory.create(
            "example-server", "Example server", "1", listOf(remoteTool()), durableInvoker
        )
        val grant = AssistantCapabilityGrant(
            manifest.id, manifest.version,
            setOf(AssistantCapabilityPermission.NETWORK_ACCESS, AssistantCapabilityPermission.EXTERNAL_SIDE_EFFECT)
        )
        val arguments = objectValue("query" to StructuredData.StringValue("hello"))
        val call = AssistantToolCall("call-reconciled", "mcp.example-server.lookup", arguments)
        val result = AssistantToolDispatcher(AssistantCapabilityRegistry(listOf(manifest), listOf(grant)))
            .dispatchAsync(
                call,
                AssistantToolExecutionPolicy(canExecuteActions = true),
                AssistantToolConfirmation.Approved(call.callId, call.arguments),
                AssistantToolExecutionIdentity("run-2", "step-2", call.callId, "key-2")
            )
        assertEquals(AssistantToolDispatchStatus.SUCCESS, result.status)
        assertEquals("verified completion",
            (((result.output?.fields?.get("content") as StructuredData.ArrayValue).items.single()) as StructuredData.StringValue).value)
    }

    @Test
    fun queryableMcpReceiptThatCannotResolveTheEffectRemainsOutcomeUnknown() = runBlocking {
        val durableInvoker = object : AssistantMcpDurableToolInvoker {
            override val effectGuarantee = AssistantMcpEffectGuarantee.SERVER_QUERYABLE_RECEIPT
            override suspend fun callTool(serverId: String, toolName: String, arguments: StructuredData.ObjectValue) =
                AssistantMcpToolResult(emptyList())
            override suspend fun callToolDurably(
                serverId: String,
                toolName: String,
                arguments: StructuredData.ObjectValue,
                identity: AssistantToolExecutionIdentity
            ): AssistantMcpToolResult = throw java.io.IOException("connection lost")
            override suspend fun reconcileToolCall(
                serverId: String,
                toolName: String,
                arguments: StructuredData.ObjectValue,
                identity: AssistantToolExecutionIdentity
            ) = AssistantMcpEffectReconciliation.Unknown
        }
        val manifest = AssistantMcpCapabilityFactory.create(
            "example-server", "Example server", "1", listOf(remoteTool()), durableInvoker
        )
        val grant = AssistantCapabilityGrant(
            manifest.id, manifest.version,
            setOf(AssistantCapabilityPermission.NETWORK_ACCESS, AssistantCapabilityPermission.EXTERNAL_SIDE_EFFECT)
        )
        val arguments = objectValue("query" to StructuredData.StringValue("hello"))
        val call = AssistantToolCall("call-unknown", "mcp.example-server.lookup", arguments)
        val result = AssistantToolDispatcher(AssistantCapabilityRegistry(listOf(manifest), listOf(grant)))
            .dispatchAsync(
                call,
                AssistantToolExecutionPolicy(canExecuteActions = true),
                AssistantToolConfirmation.Approved(call.callId, call.arguments),
                AssistantToolExecutionIdentity("run-3", "step-3", call.callId, "key-3")
            )
        assertEquals(AssistantToolDispatchStatus.OUTCOME_UNKNOWN, result.status)
    }

    @Test
    fun oversizedMcpResultsAreRejected() = runBlocking {
        val manifest = AssistantMcpCapabilityFactory.create(
            "example-server", "Example server", "1", listOf(remoteTool()),
            AssistantMcpToolInvoker { _, _, _ ->
                AssistantMcpToolResult(listOf("x".repeat(
                    AssistantMcpCapabilityFactory.MAX_RESULT_BLOCK_CHARS + 1
                )))
            }
        )
        val registry = AssistantCapabilityRegistry(
            listOf(manifest),
            listOf(AssistantCapabilityGrant(
                manifest.id, manifest.version,
                setOf(AssistantCapabilityPermission.NETWORK_ACCESS, AssistantCapabilityPermission.EXTERNAL_SIDE_EFFECT)
            ))
        )
        val dispatcher = AssistantToolDispatcher(registry)
        val arguments = objectValue("query" to StructuredData.StringValue("hello"))
        val call = AssistantToolCall("call-3", "mcp.example-server.lookup", arguments)
        val result = dispatcher.dispatchAsync(
            call,
            AssistantToolExecutionPolicy(canExecuteActions = true),
            AssistantToolConfirmation.Approved(call.callId, call.arguments)
        )
        assertEquals(AssistantToolDispatchStatus.EXECUTION_FAILED, result.status)
    }

    @Test
    fun minimumStringLengthIsEnforcedBeforeApproval() = runBlocking {
        val manifest = AssistantMcpCapabilityFactory.create(
            "example-server", "Example server", "1", listOf(remoteTool()), invoker
        )
        val registry = AssistantCapabilityRegistry(
            listOf(manifest),
            listOf(AssistantCapabilityGrant(
                manifest.id, manifest.version,
                setOf(AssistantCapabilityPermission.NETWORK_ACCESS, AssistantCapabilityPermission.EXTERNAL_SIDE_EFFECT)
            ))
        )
        val call = AssistantToolCall(
            "call-short",
            "mcp.example-server.lookup",
            objectValue("query" to StructuredData.StringValue("x"))
        )
        val result = AssistantToolDispatcher(registry).dispatchAsync(
            call,
            AssistantToolExecutionPolicy(canExecuteActions = true)
        )
        assertEquals(AssistantToolDispatchStatus.INVALID_ARGUMENTS, result.status)
    }

}
