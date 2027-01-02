package com.irminsul.codex.presentation.viewmodel

import com.irminsul.codex.domain.assistant.AssistantCapabilityGrant
import com.irminsul.codex.domain.assistant.AssistantCapabilityGrantRepository
import com.irminsul.codex.domain.assistant.AssistantCapabilityPermission
import com.irminsul.codex.domain.assistant.AssistantConversationMessage
import com.irminsul.codex.domain.assistant.AssistantConversationResult
import com.irminsul.codex.domain.assistant.AssistantConversationService
import com.irminsul.codex.domain.assistant.AssistantMcpConnectionResult
import com.irminsul.codex.domain.assistant.AssistantMcpCredentialStore
import com.irminsul.codex.domain.assistant.AssistantMcpServerConfiguration
import com.irminsul.codex.domain.assistant.AssistantMcpServerRepository
import com.irminsul.codex.domain.assistant.AssistantMcpServerTransport
import com.irminsul.codex.domain.assistant.AssistantMcpToolResult
import com.irminsul.codex.domain.assistant.AssistantToolCall
import com.irminsul.codex.domain.assistant.AssistantToolConfirmation
import com.irminsul.codex.domain.assistant.AssistantToolDispatchResult
import com.irminsul.codex.domain.model.StructuredData
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.resetMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantChatViewModelRevocationTest {
    @Test
    fun revokingMcpCapabilityCancelsTheActiveAssistantTurnBeforeReturning() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val server = AssistantMcpServerConfiguration.create(
                serverId = "research",
                displayName = "Research",
                endpoint = "https://example.org/mcp",
                enabled = true
            )
            val grants = RecordingGrantRepository(mcpGrant())
            val servers = RecordingServerRepository(server)
            val transport = RecordingMcpTransport()
            val service = BlockingConversationService()
            val viewModel = AssistantChatViewModel(
                conversationService = service,
                capabilityGrantRepository = grants,
                mcpServerRepository = servers,
                mcpServerTransport = transport
            )

            runCurrent()
            assertEquals(setOf("research"), viewModel.uiState.value.mcpEnabledServerIds)

            viewModel.updateDraft("Use the research capability")
            viewModel.send()
            service.started.await()
            assertTrue(viewModel.uiState.value.isSending)

            viewModel.setMcpServerEnabled("research", false)
            runCurrent()

            assertTrue("The active provider turn must be cancelled on revocation.", service.cancelled)
            assertEquals(1, transport.disconnectCount)
            assertTrue("The durable MCP grant must be revoked.", grants.revokedIds.contains("mcp.research"))
            assertFalse("The server must be persisted as disabled.", servers.configuration.enabled)
            assertFalse("The revoked turn must no longer be shown as sending.", viewModel.uiState.value.isSending)
            assertTrue(viewModel.uiState.value.mcpEnabledServerIds.isEmpty())
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun replacingMcpCredentialCancelsTheActiveTurnAndDisconnectsOldSession() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val server = AssistantMcpServerConfiguration.create(
                serverId = "research",
                displayName = "Research",
                endpoint = "https://example.org/mcp",
                enabled = true
            )
            val grants = RecordingGrantRepository(mcpGrant())
            val servers = RecordingServerRepository(server)
            val transport = RecordingMcpTransport()
            val credentials = RecordingCredentialStore()
            val service = BlockingConversationService()
            val viewModel = AssistantChatViewModel(
                conversationService = service,
                capabilityGrantRepository = grants,
                mcpServerRepository = servers,
                mcpCredentialStore = credentials,
                mcpServerTransport = transport
            )

            runCurrent()
            viewModel.updateDraft("Use the research capability")
            viewModel.send()
            service.started.await()
            assertTrue(viewModel.uiState.value.isSending)

            viewModel.saveMcpCredential("research", "replacement-token")
            runCurrent()

            assertTrue("Credential replacement must cancel the active turn.", service.cancelled)
            assertEquals(1, transport.disconnectCount)
            assertEquals("mcp.research", credentials.savedReference)
            assertEquals("replacement-token", credentials.savedToken)
            assertEquals("mcp.research", servers.configuration.credentialReference)
            assertFalse(viewModel.uiState.value.isSending)
        } finally {
            Dispatchers.resetMain()
        }
    }

    private class BlockingConversationService : AssistantConversationService {
        val started = CompletableDeferred<Unit>()
        var cancelled = false

        override suspend fun send(
            messages: List<AssistantConversationMessage>,
            includeRelevantLocalMemory: Boolean
        ): AssistantConversationResult = AssistantConversationResult.Failure("Unexpected non-streaming call.")

        override suspend fun sendWithConfirmationStreaming(
            messages: List<AssistantConversationMessage>,
            includeRelevantLocalMemory: Boolean,
            includeRelevantKnowledge: Boolean,
            includeRelevantProjects: Boolean,
            includeRelevantDocuments: Boolean,
            includeRelevantConversations: Boolean,
            includeRelevantVault: Boolean,
            onTextDelta: (String) -> Unit,
            confirmationProvider: suspend (AssistantToolCall, AssistantToolDispatchResult) -> AssistantToolConfirmation
        ): AssistantConversationResult {
            started.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                cancelled = true
            }
        }
    }

    private class RecordingGrantRepository(
        private val initial: AssistantCapabilityGrant
    ) : AssistantCapabilityGrantRepository {
        private val grants = mutableListOf(initial)
        val revokedIds = mutableListOf<String>()

        override suspend fun loadAll(): List<AssistantCapabilityGrant> = grants.toList()
        override suspend fun save(grant: AssistantCapabilityGrant) {
            grants.removeAll { it.capabilityId == grant.capabilityId }
            grants += grant
        }
        override suspend fun revoke(capabilityId: String) {
            revokedIds += capabilityId
            grants.removeAll { it.capabilityId == capabilityId }
        }
    }

    private class RecordingServerRepository(
        initial: AssistantMcpServerConfiguration
    ) : AssistantMcpServerRepository {
        var configuration = initial
        override suspend fun list(): List<AssistantMcpServerConfiguration> = listOf(configuration)
        override suspend fun save(configuration: AssistantMcpServerConfiguration) {
            this.configuration = configuration
        }
        override suspend fun delete(serverId: String) {
            if (configuration.serverId == serverId) configuration = configuration.copy(enabled = false)
        }
    }

    private class RecordingCredentialStore : AssistantMcpCredentialStore {
        var savedReference: String? = null
        var savedToken: String? = null
        override fun save(reference: String, bearerToken: String) {
            savedReference = reference
            savedToken = bearerToken
        }
        override fun resolve(reference: String): String? =
            savedToken.takeIf { reference == savedReference }
        override fun hasCredential(reference: String): Boolean = reference == savedReference && savedToken != null
        override fun delete(reference: String) {
            if (reference == savedReference) {
                savedReference = null
                savedToken = null
            }
        }
    }

    private class RecordingMcpTransport : AssistantMcpServerTransport {
        var disconnectCount = 0
        override suspend fun connect(configuration: AssistantMcpServerConfiguration) =
            AssistantMcpConnectionResult.Connected
        override suspend fun disconnect(serverId: String) {
            disconnectCount++
        }
        override suspend fun listTools(serverId: String) = emptyList<com.irminsul.codex.domain.assistant.AssistantMcpRemoteTool>()
        override suspend fun callTool(
            serverId: String,
            toolName: String,
            arguments: StructuredData.ObjectValue
        ) = AssistantMcpToolResult(emptyList())
    }

    private fun mcpGrant() = AssistantCapabilityGrant(
        capabilityId = "mcp.research",
        manifestVersion = "1",
        permissions = setOf(
            AssistantCapabilityPermission.NETWORK_ACCESS,
            AssistantCapabilityPermission.EXTERNAL_SIDE_EFFECT
        )
    )
}
