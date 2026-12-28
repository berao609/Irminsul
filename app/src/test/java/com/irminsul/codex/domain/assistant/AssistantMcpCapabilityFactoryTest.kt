package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.model.StructuredData
import com.irminsul.codex.domain.agent.AgentExecutionStep
import com.irminsul.codex.domain.agent.AgentExecutionStepStatus
import com.irminsul.codex.domain.agent.AgentExecutionRetrySafety
import java.security.MessageDigest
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

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun durableIdentity(
        callId: String,
        resourceIdentity: String = "example-server:lookup:record-7"
    ) = AssistantToolExecutionIdentity(
            runId = "run-mcp-durable",
            stepId = "step-mcp-durable",
            callId = callId,
            idempotencyKey = "key-mcp-durable",
            resourceIdentitySha256 = sha256(resourceIdentity),
            argumentsSha256 = sha256("""{"query":"hello"}"""),
            providerConfigurationFingerprintSha256 = "a".repeat(64),
            credentialGenerationReference = "123e4567-e89b-12d3-a456-426614174000"
        )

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
    fun serverEnforcedIdempotencyUsesSameKeyAndRequiresStableResourceIdentity() = runBlocking {
        var durableCalls = 0
        var receivedIdentity: AssistantToolExecutionIdentity? = null
        val durableInvoker = object : AssistantMcpDurableToolInvoker {
            override val effectGuarantee = AssistantMcpEffectGuarantee.SERVER_ENFORCED_IDEMPOTENCY_KEY
            override val adapterId = "mcp.test-idempotency"
            override val adapterVersion = "idempotency-v1"
            override fun resourceIdentity(
                serverId: String,
                toolName: String,
                arguments: StructuredData.ObjectValue
            ) = "example-server:record-7:credential-generation-1"
            override suspend fun callTool(
                serverId: String,
                toolName: String,
                arguments: StructuredData.ObjectValue
            ) = AssistantMcpToolResult(emptyList())
            override suspend fun callToolDurably(
                serverId: String,
                toolName: String,
                arguments: StructuredData.ObjectValue,
                identity: AssistantToolExecutionIdentity
            ): AssistantMcpToolResult {
                durableCalls++
                receivedIdentity = identity
                return AssistantMcpToolResult(listOf("committed under stable key"))
            }
            override suspend fun reconcileToolCall(
                serverId: String,
                toolName: String,
                identity: com.irminsul.codex.domain.agent.AgentExternalEffectIdentity
            ) = AssistantMcpEffectReconciliation.Unknown
        }
        val manifest = AssistantMcpCapabilityFactory.create(
            "example-server", "Example server", "1", listOf(remoteTool()), durableInvoker
        )
        val dispatcher = AssistantToolDispatcher(AssistantCapabilityRegistry(
            listOf(manifest),
            listOf(AssistantCapabilityGrant(
                manifest.id, manifest.version,
                setOf(AssistantCapabilityPermission.NETWORK_ACCESS, AssistantCapabilityPermission.EXTERNAL_SIDE_EFFECT)
            ))
        ))
        val call = AssistantToolCall(
            "call-idempotent-mcp",
            "mcp.example-server.lookup",
            objectValue("query" to StructuredData.StringValue("hello"))
        )
        val identity = durableIdentity(call.callId, "example-server:record-7:credential-generation-1")
        val result = dispatcher.dispatchAsync(
            call,
            AssistantToolExecutionPolicy(canExecuteActions = true),
            AssistantToolConfirmation.Approved(call.callId, call.arguments),
            identity
        )

        assertEquals(AssistantToolDispatchStatus.SUCCESS, result.status)
        assertEquals(AgentExecutionRetrySafety.LOCAL_IDEMPOTENT, dispatcher.retrySafety(call.toolId))
        assertEquals(1, durableCalls)
        assertEquals(identity.idempotencyKey, receivedIdentity?.idempotencyKey)
        assertEquals(identity.resourceIdentitySha256, receivedIdentity?.resourceIdentitySha256)

        val recoverableStep = AgentExecutionStep(
            id = "step-idempotent-mcp",
            runId = "run-idempotent-mcp",
            sequence = 0,
            toolCallId = call.callId,
            idempotencyKey = identity.idempotencyKey,
            toolName = call.toolId,
            argumentsJson = """{"query":"hello"}""",
            status = AgentExecutionStepStatus.RECOVERY_PENDING,
            failureReason = "Process ended while the server-enforced idempotent call was in progress.",
            createdAtEpochMillis = 100L,
            updatedAtEpochMillis = 200L,
            retrySafety = AgentExecutionRetrySafety.LOCAL_IDEMPOTENT,
            effectAdapterId = "mcp.test-idempotency",
            effectAdapterVersion = "idempotency-v1",
            resourceIdentitySha256 = identity.resourceIdentitySha256,
            providerConfigurationFingerprintSha256 = identity.providerConfigurationFingerprintSha256,
            credentialGenerationReference = identity.credentialGenerationReference
        )
        assertTrue(dispatcher.isRecoveryEligible(recoverableStep))
        assertFalse(dispatcher.isRecoveryEligible(
            recoverableStep.copy(resourceIdentitySha256 = sha256("rotated-server-credential"))
        ))
    }

    @Test
    fun queryableMcpReceiptCanResolveAnUncertainCallWithoutReplayingIt() = runBlocking {
        val durableInvoker = object : AssistantMcpDurableToolInvoker {
            override val effectGuarantee = AssistantMcpEffectGuarantee.SERVER_QUERYABLE_RECEIPT
            override val adapterId = "mcp.test-queryable-receipt"
            override val adapterVersion = "receipt-v1"
            override fun resourceIdentity(serverId: String, toolName: String, arguments: StructuredData.ObjectValue) =
                "example-server:lookup:record-7"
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
                identity: com.irminsul.codex.domain.agent.AgentExternalEffectIdentity
            ): AssistantMcpEffectReconciliation {
                assertEquals("key-mcp-durable", identity.idempotencyKey)
                assertEquals(sha256("""{"query":"hello"}"""), identity.argumentsSha256)
                assertEquals(sha256("example-server:lookup:record-7"), identity.resourceIdentitySha256)
                return AssistantMcpEffectReconciliation.Completed(AssistantMcpToolResult(listOf("verified completion")))
            }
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
                durableIdentity(call.callId)
            )
        assertEquals(AssistantToolDispatchStatus.SUCCESS, result.status)
        assertEquals("verified completion",
            (((result.output?.fields?.get("content") as StructuredData.ArrayValue).items.single()) as StructuredData.StringValue).value)
    }

    @Test
    fun queryableMcpAdapterReconcilesPersistedCheckpointAfterProcessRestartWithoutReplay() = runBlocking {
        var durableCalls = 0
        var receiptLookups = 0
        val durableInvoker = object : AssistantMcpDurableToolInvoker {
            override val effectGuarantee = AssistantMcpEffectGuarantee.SERVER_QUERYABLE_RECEIPT
            override val adapterId = "mcp.test-queryable-receipt"
            override val adapterVersion = "receipt-v1"
            override fun resourceIdentity(
                serverId: String,
                toolName: String,
                arguments: StructuredData.ObjectValue
            ) = "example-server:lookup:record-7"
            override suspend fun callTool(
                serverId: String,
                toolName: String,
                arguments: StructuredData.ObjectValue
            ) = AssistantMcpToolResult(emptyList())
            override suspend fun callToolDurably(
                serverId: String,
                toolName: String,
                arguments: StructuredData.ObjectValue,
                identity: AssistantToolExecutionIdentity
            ): AssistantMcpToolResult {
                durableCalls++
                error("A process-restart reconciliation must not replay the original effect.")
            }
            override suspend fun reconcileToolCall(
                serverId: String,
                toolName: String,
                identity: com.irminsul.codex.domain.agent.AgentExternalEffectIdentity
            ): AssistantMcpEffectReconciliation {
                receiptLookups++
                assertEquals("run-mcp-restart", identity.runId)
                assertEquals("key-mcp-restart", identity.idempotencyKey)
                assertEquals(sha256("""{"query":"hello"}"""), identity.argumentsSha256)
                assertEquals(sha256("example-server:lookup:record-7"), identity.resourceIdentitySha256)
                assertEquals("123e4567-e89b-12d3-a456-426614174000", identity.credentialGenerationReference)
                return AssistantMcpEffectReconciliation.Completed(
                    AssistantMcpToolResult(listOf("server receipt confirms completion"))
                )
            }
        }
        val manifest = AssistantMcpCapabilityFactory.create(
            "example-server", "Example server", "1", listOf(remoteTool()), durableInvoker
        )
        val dispatcher = AssistantToolDispatcher(
            AssistantCapabilityRegistry(
                listOf(manifest),
                listOf(AssistantCapabilityGrant(
                    manifest.id, manifest.version,
                    setOf(AssistantCapabilityPermission.NETWORK_ACCESS, AssistantCapabilityPermission.EXTERNAL_SIDE_EFFECT)
                ))
            )
        )
        val step = AgentExecutionStep(
            id = "step-mcp-restart",
            runId = "run-mcp-restart",
            sequence = 0,
            toolCallId = "call-mcp-restart",
            idempotencyKey = "key-mcp-restart",
            toolName = "mcp.example-server.lookup",
            argumentsJson = """{"query":"hello"}""",
            status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            failureReason = "The app process ended after the MCP request may have been sent.",
            createdAtEpochMillis = 100L,
            updatedAtEpochMillis = 200L,
            retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            effectAdapterId = "mcp.test-queryable-receipt",
            effectAdapterVersion = "receipt-v1",
            resourceIdentitySha256 = sha256("example-server:lookup:record-7"),
            providerConfigurationFingerprintSha256 = "a".repeat(64),
            credentialGenerationReference = "123e4567-e89b-12d3-a456-426614174000"
        )

        val reconciliation = requireNotNull(dispatcher.reconcileExternalEffect(step))

        assertEquals("mcp.test-queryable-receipt", reconciliation.adapterId)
        assertTrue(reconciliation.result is com.irminsul.codex.domain.agent.AgentExternalEffectReconciliationResult.ConfirmedSuccess)
        assertTrue(
            (reconciliation.result as com.irminsul.codex.domain.agent.AgentExternalEffectReconciliationResult.ConfirmedSuccess)
                .receiptPayloadJson.contains("server receipt confirms completion")
        )
        assertEquals(1, receiptLookups)
        assertEquals(0, durableCalls)
    }

    @Test
    fun queryableMcpReceiptIsNotUsedAfterResourceOrCredentialGenerationChanges() = runBlocking {
        var receiptLookups = 0
        val durableInvoker = object : AssistantMcpDurableToolInvoker {
            override val effectGuarantee = AssistantMcpEffectGuarantee.SERVER_QUERYABLE_RECEIPT
            override val adapterId = "mcp.test-queryable-receipt"
            override val adapterVersion = "receipt-v1"
            override fun resourceIdentity(
                serverId: String,
                toolName: String,
                arguments: StructuredData.ObjectValue
            ) = "example-server:lookup:record-7:credential-generation-rotated"
            override suspend fun callTool(
                serverId: String,
                toolName: String,
                arguments: StructuredData.ObjectValue
            ) = AssistantMcpToolResult(emptyList())
            override suspend fun callToolDurably(
                serverId: String,
                toolName: String,
                arguments: StructuredData.ObjectValue,
                identity: AssistantToolExecutionIdentity
            ) = AssistantMcpToolResult(emptyList())
            override suspend fun reconcileToolCall(
                serverId: String,
                toolName: String,
                identity: com.irminsul.codex.domain.agent.AgentExternalEffectIdentity
            ): AssistantMcpEffectReconciliation {
                receiptLookups++
                return AssistantMcpEffectReconciliation.Completed(AssistantMcpToolResult(listOf("stale receipt")))
            }
        }
        val manifest = AssistantMcpCapabilityFactory.create(
            "example-server", "Example server", "1", listOf(remoteTool()), durableInvoker
        )
        val dispatcher = AssistantToolDispatcher(AssistantCapabilityRegistry(
            listOf(manifest),
            listOf(AssistantCapabilityGrant(
                manifest.id, manifest.version,
                setOf(AssistantCapabilityPermission.NETWORK_ACCESS, AssistantCapabilityPermission.EXTERNAL_SIDE_EFFECT)
            ))
        ))
        val step = AgentExecutionStep(
            id = "step-mcp-rotated",
            runId = "run-mcp-restart",
            sequence = 0,
            toolCallId = "call-mcp-restart",
            idempotencyKey = "key-mcp-restart",
            toolName = "mcp.example-server.lookup",
            argumentsJson = """{"query":"hello"}""",
            status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
            failureReason = "The original effect has an uncertain outcome.",
            createdAtEpochMillis = 100L,
            updatedAtEpochMillis = 200L,
            retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
            effectAdapterId = "mcp.test-queryable-receipt",
            effectAdapterVersion = "receipt-v1",
            resourceIdentitySha256 = sha256("example-server:lookup:record-7"),
            providerConfigurationFingerprintSha256 = "a".repeat(64),
            credentialGenerationReference = "123e4567-e89b-12d3-a456-426614174000"
        )

        assertEquals(null, dispatcher.reconcileExternalEffect(step))
        assertEquals("A rotated resource/credential identity must not query the old receipt.", 0, receiptLookups)
    }

    @Test
    fun queryableMcpReceiptThatCannotResolveTheEffectRemainsOutcomeUnknown() = runBlocking {
        val durableInvoker = object : AssistantMcpDurableToolInvoker {
            override val effectGuarantee = AssistantMcpEffectGuarantee.SERVER_QUERYABLE_RECEIPT
            override val adapterId = "mcp.test-queryable-receipt"
            override val adapterVersion = "receipt-v1"
            override fun resourceIdentity(serverId: String, toolName: String, arguments: StructuredData.ObjectValue) =
                "example-server:lookup:record-7"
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
                identity: com.irminsul.codex.domain.agent.AgentExternalEffectIdentity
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
                durableIdentity(call.callId)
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
