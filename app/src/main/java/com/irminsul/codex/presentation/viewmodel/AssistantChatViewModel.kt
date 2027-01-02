package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.irminsul.codex.domain.assistant.AssistantCapabilityGrant
import com.irminsul.codex.domain.assistant.AssistantCapabilityGrantRepository
import com.irminsul.codex.domain.assistant.AssistantCapabilityPermission
import com.irminsul.codex.domain.assistant.AssistantMcpServerConfiguration
import com.irminsul.codex.domain.assistant.AssistantMcpServerRepository
import com.irminsul.codex.domain.assistant.AssistantMcpCredentialStore
import com.irminsul.codex.domain.assistant.AssistantMcpServerTransport
import com.irminsul.codex.domain.assistant.AssistantMcpConnectionResult
import com.irminsul.codex.domain.assistant.AssistantConversationMessage
import com.irminsul.codex.domain.assistant.AssistantConversationRepository
import com.irminsul.codex.domain.assistant.AssistantConversationService
import com.irminsul.codex.domain.assistant.AssistantDocumentCitation
import com.irminsul.codex.domain.assistant.AssistantToolCall
import com.irminsul.codex.domain.assistant.AssistantToolConfirmation
import com.irminsul.codex.domain.assistant.AssistantToolDispatchResult
import com.irminsul.codex.domain.assistant.AssistantConversationResult
import com.irminsul.codex.domain.assistant.AssistantTransportRequest
import com.irminsul.codex.domain.assistant.StoredAssistantConversation
import com.irminsul.codex.domain.assistant.StoredAssistantMessage
import com.irminsul.codex.domain.assistant.StoredAssistantMessageRole
import com.irminsul.codex.domain.assistant.StoredAssistantMessageState
import com.irminsul.codex.domain.vault.VaultRepository
import com.irminsul.codex.domain.document.DocumentRepository
import com.irminsul.codex.domain.vault.VaultCreateResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

data class AssistantChatUiState(
    val messages: List<AssistantConversationMessage> = emptyList(),
    val messageStates: List<StoredAssistantMessageState?> = emptyList(),
    val draft: String = "",
    val includeRelevantLocalMemory: Boolean = false,
    val includeRelevantKnowledge: Boolean = false,
    val includeRelevantProjects: Boolean = false,
    val includeRelevantDocuments: Boolean = false,
    val includeRelevantConversations: Boolean = false,
    val includeRelevantVault: Boolean = false,
    val isSending: Boolean = false,
    val streamingText: String = "",
    val error: String? = null,
    val conversationId: String? = null,
    val conversations: List<StoredAssistantConversation> = emptyList(),
    val isLoadingHistory: Boolean = false,
    val isHistoryEnabled: Boolean = false,
    val pendingToolConfirmation: AssistantToolConfirmationPrompt? = null,
    val coreCapabilitiesEnabled: Boolean = false,
    val isUpdatingCapabilities: Boolean = false,
    val mcpServers: List<AssistantMcpServerConfiguration> = emptyList(),
    val mcpEnabledServerIds: Set<String> = emptySet(),
    val isUpdatingMcpServers: Boolean = false,
    val mcpConnectionStates: Map<String, String> = emptyMap(),
    val isSavingAnswer: Boolean = false,
    val librarySaveMessage: String? = null
)

data class AssistantToolConfirmationPrompt(
    val toolId: String,
    val summary: String
)

/** Owns conversation state, persists turns, and prevents concurrent or unbounded provider requests. */
class AssistantChatViewModel(
    private val conversationService: AssistantConversationService,
    private val conversationRepository: AssistantConversationRepository? = null,
    private val capabilityGrantRepository: AssistantCapabilityGrantRepository? = null,
    private val mcpServerRepository: AssistantMcpServerRepository? = null,
    private val mcpCredentialStore: AssistantMcpCredentialStore? = null,
    private val mcpServerTransport: AssistantMcpServerTransport? = null,
    private val vaultRepository: VaultRepository? = null,
    private val documentRepository: DocumentRepository? = null,
    private val onLibraryNoteSaved: () -> Unit = {}
) : ViewModel() {
    private val _uiState = MutableStateFlow(
        AssistantChatUiState(isHistoryEnabled = conversationRepository != null)
    )
    val uiState: StateFlow<AssistantChatUiState> = _uiState.asStateFlow()

    private data class PendingToolConfirmation(
        val call: AssistantToolCall,
        val result: CompletableDeferred<AssistantToolConfirmation>
    )

    private var pendingToolConfirmation: PendingToolConfirmation? = null
    private var activeRequestJob: Job? = null

    init {
        refreshConversations()
        refreshCapabilityGrant()
        refreshMcpServers()
    }

    private fun refreshCapabilityGrant() {
        val repository = capabilityGrantRepository ?: return
        viewModelScope.launch {
            val enabled = runCatching {
                repository.loadAll().any {
                    it.capabilityId == CORE_CAPABILITY_ID &&
                        it.manifestVersion == CORE_CAPABILITY_VERSION &&
                        it.permissions.containsAll(CORE_CAPABILITY_PERMISSIONS)
                }
            }.getOrDefault(false)
            _uiState.update { it.copy(coreCapabilitiesEnabled = enabled) }
        }
    }

    /** Explicitly grants or revokes local workspace tool access. */
    fun setCoreCapabilitiesEnabled(enabled: Boolean) {
        val repository = capabilityGrantRepository ?: return
        if (_uiState.value.isUpdatingCapabilities) return
        viewModelScope.launch {
            _uiState.update { it.copy(isUpdatingCapabilities = true, error = null) }
            try {
                if (enabled) {
                    repository.save(
                        AssistantCapabilityGrant(
                            CORE_CAPABILITY_ID,
                            CORE_CAPABILITY_VERSION,
                            CORE_CAPABILITY_PERMISSIONS
                        )
                    )
                } else {
                    repository.revoke(CORE_CAPABILITY_ID)
                }
                _uiState.update { it.copy(coreCapabilitiesEnabled = enabled) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { it.copy(error = "Capability permissions could not be updated.") }
            } finally {
                _uiState.update { it.copy(isUpdatingCapabilities = false) }
            }
        }
    }

    /** Loads server catalogue and exact-version grants; unavailable storage fails closed. */
    fun refreshMcpServers() {
        val repository = mcpServerRepository ?: return
        viewModelScope.launch {
            try {
                val servers = repository.list()
                val grants = capabilityGrantRepository?.loadAll().orEmpty()
                val enabled = servers.filter { server ->
                    server.enabled && grants.any { grant ->
                        grant.capabilityId == "mcp.${server.serverId}" &&
                            grant.manifestVersion == MCP_CAPABILITY_VERSION &&
                            grant.permissions.containsAll(MCP_CAPABILITY_PERMISSIONS)
                    }
                }.mapTo(linkedSetOf()) { it.serverId }
                _uiState.update { it.copy(mcpServers = servers, mcpEnabledServerIds = enabled) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { it.copy(error = "MCP server settings could not be loaded.") }
            }
        }
    }

    /** Adding an endpoint never grants network access. */
    fun addMcpServer(serverId: String, displayName: String, endpoint: String) {
        val repository = mcpServerRepository ?: return
        if (_uiState.value.isUpdatingMcpServers) return
        viewModelScope.launch {
            _uiState.update { it.copy(isUpdatingMcpServers = true, error = null) }
            try {
                repository.save(AssistantMcpServerConfiguration.create(
                    serverId = serverId, displayName = displayName, endpoint = endpoint, enabled = false
                ))
                refreshMcpServers()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { it.copy(error = "The MCP server could not be added. Check its ID and HTTPS endpoint.") }
            } finally {
                _uiState.update { it.copy(isUpdatingMcpServers = false) }
            }
        }
    }

    /** Enabling is an explicit grant for network access and external side effects. */
    fun setMcpServerEnabled(serverId: String, enabled: Boolean) {
        val servers = mcpServerRepository ?: return
        val grants = capabilityGrantRepository ?: return
        val server = _uiState.value.mcpServers.firstOrNull { it.serverId == serverId } ?: return
        if (_uiState.value.isUpdatingMcpServers) return
        viewModelScope.launch {
            _uiState.update { it.copy(isUpdatingMcpServers = true, error = null) }
            try {
                val capabilityId = "mcp.$serverId"
                if (enabled) {
                    grants.save(AssistantCapabilityGrant(
                        capabilityId, MCP_CAPABILITY_VERSION, MCP_CAPABILITY_PERMISSIONS
                    ))
                    servers.save(server.copy(enabled = true))
                } else {
                    // Revoke at the turn boundary as well as the transport boundary. A
                    // provider may already have received this server's tool result and
                    // could otherwise continue the same turn with another registered call.
                    activeRequestJob?.cancel(
                        CancellationException("MCP capability '$serverId' was revoked.")
                    )
                    pendingToolConfirmation?.result?.cancel()
                    runCatching { mcpServerTransport?.disconnect(serverId) }
                    grants.revoke(capabilityId)
                    servers.save(server.copy(enabled = false))
                    _uiState.update {
                        it.copy(mcpConnectionStates = it.mcpConnectionStates + (serverId to "Disconnected"))
                    }
                }
                refreshMcpServers()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { it.copy(error = "MCP server permissions could not be updated.") }
            } finally {
                _uiState.update { it.copy(isUpdatingMcpServers = false) }
            }
        }
    }

    /** Tests/re-establishes an explicitly enabled MCP connection and reports bounded health state. */
    fun testMcpConnection(serverId: String) {
        val transport = mcpServerTransport ?: return
        val server = _uiState.value.mcpServers.firstOrNull { it.serverId == serverId } ?: return
        if (!server.enabled || serverId !in _uiState.value.mcpEnabledServerIds) return
        viewModelScope.launch {
            _uiState.update { it.copy(mcpConnectionStates = it.mcpConnectionStates + (serverId to "Connecting")) }
            try {
                when (transport.connect(server)) {
                    AssistantMcpConnectionResult.Connected -> {
                        val tools = transport.listTools(serverId)
                        _uiState.update {
                            it.copy(mcpConnectionStates = it.mcpConnectionStates + (serverId to "Connected · ${tools.size} tools"))
                        }
                    }
                    is AssistantMcpConnectionResult.Failed -> {
                        _uiState.update { it.copy(mcpConnectionStates = it.mcpConnectionStates + (serverId to "Connection failed")) }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { it.copy(mcpConnectionStates = it.mcpConnectionStates + (serverId to "Connection failed")) }
            }
        }
    }

    fun disconnectMcpServer(serverId: String) {
        viewModelScope.launch {
            runCatching { mcpServerTransport?.disconnect(serverId) }
            _uiState.update { it.copy(mcpConnectionStates = it.mcpConnectionStates + (serverId to "Disconnected")) }
        }
    }

    /** Saves a bearer token only in the protected credential store; the catalogue receives an opaque reference. */
    fun saveMcpCredential(serverId: String, bearerToken: String) {
        val store = mcpCredentialStore ?: return
        val servers = mcpServerRepository ?: return
        val server = _uiState.value.mcpServers.firstOrNull { it.serverId == serverId } ?: return
        if (_uiState.value.isUpdatingMcpServers) return
        viewModelScope.launch {
            _uiState.update { it.copy(isUpdatingMcpServers = true, error = null) }
            try {
                // Replacing credentials invalidates the current session and turn.
                activeRequestJob?.cancel(
                    CancellationException("MCP credentials for '$serverId' were replaced.")
                )
                pendingToolConfirmation?.result?.cancel()
                runCatching { mcpServerTransport?.disconnect(serverId) }
                val reference = "mcp.$serverId"
                store.save(reference, bearerToken)
                servers.save(server.copy(credentialReference = reference))
                refreshMcpServers()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { it.copy(error = "The MCP credential could not be stored securely.") }
            } finally {
                _uiState.update { it.copy(isUpdatingMcpServers = false) }
            }
        }
    }

    fun clearMcpCredential(serverId: String) {
        val store = mcpCredentialStore ?: return
        val servers = mcpServerRepository ?: return
        val server = _uiState.value.mcpServers.firstOrNull { it.serverId == serverId } ?: return
        if (_uiState.value.isUpdatingMcpServers) return
        viewModelScope.launch {
            _uiState.update { it.copy(isUpdatingMcpServers = true, error = null) }
            try {
                activeRequestJob?.cancel(
                    CancellationException("MCP credentials for '$serverId' were cleared.")
                )
                pendingToolConfirmation?.result?.cancel()
                runCatching { mcpServerTransport?.disconnect(serverId) }
                server.credentialReference?.let(store::delete)
                servers.save(server.copy(credentialReference = null))
                refreshMcpServers()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { it.copy(error = "The MCP credential could not be removed.") }
            } finally {
                _uiState.update { it.copy(isUpdatingMcpServers = false) }
            }
        }
    }

    fun removeMcpServer(serverId: String) {
        val servers = mcpServerRepository ?: return
        if (_uiState.value.isUpdatingMcpServers) return
        viewModelScope.launch {
            _uiState.update { it.copy(isUpdatingMcpServers = true, error = null) }
            try {
                activeRequestJob?.cancel(
                    CancellationException("MCP capability '$serverId' was removed.")
                )
                pendingToolConfirmation?.result?.cancel()
                runCatching { mcpServerTransport?.disconnect(serverId) }
                capabilityGrantRepository?.revoke("mcp.$serverId")
                _uiState.value.mcpServers.firstOrNull { it.serverId == serverId }?.credentialReference?.let {
                    mcpCredentialStore?.delete(it)
                }
                servers.delete(serverId)
                _uiState.update { it.copy(mcpConnectionStates = it.mcpConnectionStates - serverId) }
                refreshMcpServers()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { it.copy(error = "The MCP server could not be removed.") }
            } finally {
                _uiState.update { it.copy(isUpdatingMcpServers = false) }
            }
        }
    }

    fun updateDraft(value: String) {
        _uiState.update { it.copy(draft = value.take(MAX_MESSAGE_CHARS), error = null) }
    }

    fun setIncludeRelevantLocalMemory(enabled: Boolean) {
        _uiState.update { it.copy(includeRelevantLocalMemory = enabled) }
    }

    fun setIncludeRelevantKnowledge(enabled: Boolean) {
        _uiState.update { it.copy(includeRelevantKnowledge = enabled) }
    }

    fun setIncludeRelevantProjects(enabled: Boolean) {
        _uiState.update { it.copy(includeRelevantProjects = enabled) }
    }

    fun setIncludeRelevantDocuments(enabled: Boolean) {
        _uiState.update { it.copy(includeRelevantDocuments = enabled) }
    }

    fun setIncludeRelevantConversations(enabled: Boolean) {
        _uiState.update { it.copy(includeRelevantConversations = enabled) }
    }

    fun setIncludeRelevantVault(enabled: Boolean) {
        _uiState.update { it.copy(includeRelevantVault = enabled) }
    }

    fun refreshConversations() {
        val repository = conversationRepository ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingHistory = true) }
            try {
                val conversations = repository.list()
                _uiState.update { it.copy(conversations = conversations) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { it.copy(error = "Saved conversations could not be loaded.") }
            } finally {
                _uiState.update { it.copy(isLoadingHistory = false) }
            }
        }
    }

    fun startNewConversation() {
        _uiState.update {
            it.copy(
                messages = emptyList(),
                messageStates = emptyList(),
                streamingText = "",
                draft = "",
                includeRelevantLocalMemory = false,
                includeRelevantKnowledge = false,
                includeRelevantProjects = false,
                includeRelevantDocuments = false,
                includeRelevantConversations = false,
                includeRelevantVault = false,
                error = null,
                conversationId = null
            )
        }
    }

    fun openConversation(conversationId: String) {
        val repository = conversationRepository ?: return
        if (_uiState.value.isSending) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingHistory = true, error = null) }
            try {
                var detail = repository.get(conversationId)
                    ?: throw IllegalArgumentException("Saved conversation no longer exists.")
                // A pending user message means the process ended before a provider result
                // was committed. Keep it visible, but do not pretend it was delivered.
                detail.messages.filter { it.state == StoredAssistantMessageState.PENDING }
                    .forEach { pending ->
                        detail = repository.updateMessageState(
                            conversationId,
                            pending.id,
                            StoredAssistantMessageState.FAILED,
                            System.currentTimeMillis()
                        )
                    }
                _uiState.update {
                    it.copy(
                        conversationId = conversationId,
                        messages = detail.messages.map { message ->
                            when (message.role) {
                                StoredAssistantMessageRole.USER -> AssistantConversationMessage.User(message.text)
                                StoredAssistantMessageRole.ASSISTANT -> AssistantConversationMessage.Assistant(message.text)
                                StoredAssistantMessageRole.TOOL_ACTIVITY -> AssistantConversationMessage.ToolActivity(message.text)
                            }
                        },
                        messageStates = detail.messages.map { it.state },
                        includeRelevantLocalMemory = false,
                        includeRelevantKnowledge = false,
                        includeRelevantProjects = false,
                        includeRelevantDocuments = false,
                        includeRelevantConversations = false,
                        includeRelevantVault = false,
                        draft = "",
                        error = null
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { it.copy(error = "Saved conversation could not be opened.") }
            } finally {
                _uiState.update { it.copy(isLoadingHistory = false) }
                refreshConversations()
            }
        }
    }

    fun deleteConversation(conversationId: String) {
        val repository = conversationRepository ?: return
        if (_uiState.value.isSending) return
        viewModelScope.launch {
            try {
                repository.delete(conversationId)
                if (_uiState.value.conversationId == conversationId) startNewConversation()
                refreshConversations()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { it.copy(error = "Saved conversation could not be deleted.") }
            }
        }
    }

    /** Cancels the active provider request and keeps the user message visible for retry. */
    fun cancelSend() {
        activeRequestJob?.cancel(CancellationException("Assistant request cancelled by the user."))
    }

    /** Save an explicit AI-generated answer without rewriting its source records. */
    fun saveAssistantAnswer(answer: String) {
        val content = answer.trim()
        val vault = vaultRepository
        if (vault == null) {
            _uiState.update { it.copy(librarySaveMessage = "Select a writable Markdown vault before saving answers.") }
            return
        }
        if (content.isBlank() || content.length > MAX_SAVE_ANSWER_CHARS || _uiState.value.isSavingAnswer) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingAnswer = true, librarySaveMessage = null) }
            try {
                val location = vault.currentVault()
                if (location == null || !location.isAvailable || !location.isWritable) {
                    _uiState.update { it.copy(librarySaveMessage = "The selected Markdown vault is unavailable or read-only.") }
                    return@launch
                }
                val conversationIdentity = _uiState.value.conversationId ?: "unsaved-conversation"
                val answerHash = sha256(content)
                val operationKey = sha256("assistant-answer:$conversationIdentity:$answerHash")
                val title = content.lineSequence().firstOrNull()?.trim()?.take(48)
                    ?.replace(Regex("[^A-Za-z0-9 -]"), "")?.trim().orEmpty()
                    .ifBlank { "Assistant answer" }
                val fileName = "Assistant - $title - ${operationKey.take(12)}.md"
                val sourceCitations = AssistantDocumentCitation.targets(content).take(MAX_SAVED_SOURCE_CITATIONS)
                val sourceSnapshots = sourceCitations.map { citation ->
                    val record = try {
                        documentRepository?.get(citation.documentId)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                    citation to record
                }
                val note = buildString {
                    appendLine("---")
                    appendLine("type: assistant-generated-answer")
                    appendLine("conversation_id: ${yamlQuoted(conversationIdentity)}")
                    appendLine("source_verification: unverified-synthesis")
                    appendLine("source_citation_status: markers-preserved-not-revalidated-at-save")
                    appendLine("source_revision_status: captured-at-save-only-not-answer-generation")
                    if (sourceSnapshots.isNotEmpty()) {
                        appendLine("source_citations:")
                        sourceSnapshots.forEach { (citation, document) ->
                            val passage = document?.passages?.firstOrNull { it.ordinal == citation.passageOrdinal }
                            val lookupStatus = when {
                                documentRepository == null -> "lookup_unavailable"
                                document == null -> "document_missing_or_lookup_failed"
                                passage == null -> "passage_missing_at_save"
                                else -> "available_at_save_unverified"
                            }
                            appendLine("  - document_id: ${yamlQuoted(citation.documentId)}")
                            appendLine("    passage_ordinal: ${citation.passageOrdinal}")
                            appendLine("    lookup_status_at_save: ${lookupStatus}")
                            appendLine("    source_revision_at_save: ${yamlQuoted(document?.sourceRevision ?: "unavailable")}")
                            passage?.page?.let { appendLine("    source_page_at_save: ${it}") }
                            passage?.sourceSelector?.let { appendLine("    source_selector_at_save: ${yamlQuoted(it)}") }
                            document?.extractionState?.let { appendLine("    extraction_state_at_save: ${yamlQuoted(it)}") }
                            document?.extractionHandler?.let { appendLine("    extraction_handler_at_save: ${yamlQuoted(it)}") }
                            document?.extractionVersion?.let { appendLine("    extraction_version_at_save: ${yamlQuoted(it)}") }
                        }
                    }
                    appendLine("---")
                    appendLine()
                    appendLine("# $title")
                    appendLine()
                    appendLine("> AI-generated synthesis, not a verified source record. Verify citation markers against the original Library documents.")
                    appendLine()
                    append(content)
                    appendLine()
                }
                when (vault.createMarkdownIdempotently(fileName, note, "", operationKey)) {
                    is VaultCreateResult.Created,
                    is VaultCreateResult.AlreadyCreated -> {
                        _uiState.update { it.copy(librarySaveMessage = "Saved AI-generated answer to the selected Library vault.") }
                        runCatching { onLibraryNoteSaved() }
                    }
                    VaultCreateResult.OutcomeUnknown -> _uiState.update {
                        it.copy(librarySaveMessage = "Save outcome is unknown. Do not retry automatically; check the vault for the note.")
                    }
                    VaultCreateResult.Conflict -> _uiState.update {
                        it.copy(librarySaveMessage = "The vault reported a save conflict. No retry was attempted.")
                    }
                    VaultCreateResult.Unsupported -> _uiState.update {
                        it.copy(librarySaveMessage = "This vault provider does not support safe idempotent note creation.")
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { it.copy(librarySaveMessage = "The answer could not be saved. No source document was modified.") }
            } finally {
                _uiState.update { it.copy(isSavingAnswer = false) }
            }
        }
    }

    private fun yamlQuoted(value: String): String = "\"" + value
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")
        .replace("\r", "\\r") + "\""

    private fun sha256(value: String): String = java.security.MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    fun send() {
        val current = _uiState.value
        val text = current.draft.trim()
        if (current.isSending || current.isLoadingHistory || text.isBlank() || text.length > MAX_MESSAGE_CHARS) return

        val messages = (current.messages.takeLast(AssistantTransportRequest.MAX_MESSAGES - 1) +
            AssistantConversationMessage.User(text))
        val userMessageId = UUID.randomUUID().toString()
        _uiState.update {
            it.copy(
                messages = messages,
                messageStates = it.messageStates.takeLast(AssistantTransportRequest.MAX_MESSAGES - 1) + if (conversationRepository != null) {
                    StoredAssistantMessageState.PENDING
                } else null,
                draft = "",
                includeRelevantLocalMemory = false,
                includeRelevantKnowledge = false,
                includeRelevantProjects = false,
                includeRelevantDocuments = false,
                includeRelevantConversations = false,
                includeRelevantVault = false,
                isSending = true,
                streamingText = "",
                error = null
            )
        }
        activeRequestJob = viewModelScope.launch {
            var activeConversationId = current.conversationId
            val repository = conversationRepository
            try {
                if (repository != null) {
                    val now = System.currentTimeMillis()
                    val conversationId = activeConversationId
                        ?: repository.create(text.take(MAX_TITLE_CHARS), now).id.also { createdId ->
                            activeConversationId = createdId
                            _uiState.update { it.copy(conversationId = createdId) }
                        }
                    repository.append(
                        conversationId,
                        StoredAssistantMessage(
                            id = userMessageId,
                            role = StoredAssistantMessageRole.USER,
                            text = text,
                            createdAtEpochMillis = now,
                            state = StoredAssistantMessageState.PENDING
                        )
                    )
                }

                when (val result = conversationService.sendWithConfirmationStreaming(
                    messages,
                    current.includeRelevantLocalMemory,
                    current.includeRelevantKnowledge,
                    current.includeRelevantProjects,
                    current.includeRelevantDocuments,
                    current.includeRelevantConversations,
                    current.includeRelevantVault,
                    onTextDelta = { delta ->
                        if (delta.isNotEmpty()) {
                            _uiState.update { state ->
                                state.copy(streamingText = (state.streamingText + delta).take(MAX_STREAMING_CHARS))
                            }
                        }
                    },
                    confirmationProvider = ::awaitToolConfirmation
                )) {
                    is AssistantConversationResult.Failure -> {
                        activeConversationId?.let { id ->
                            repository?.finishTurn(
                                conversationId = id,
                                userMessageId = userMessageId,
                                terminalMessages = toStoredMessages(result.messages, System.currentTimeMillis()),
                                userMessageState = StoredAssistantMessageState.FAILED,
                                finishedAtEpochMillis = System.currentTimeMillis()
                            )
                        }
                        updateLastMessageState(StoredAssistantMessageState.FAILED)
                        appendConversationMessages(result.messages)
                        _uiState.update { it.copy(error = result.message) }
                    }
                    is AssistantConversationResult.Success -> {
                        val finalAssistantMessage = result.messages.lastOrNull()
                            as? AssistantConversationMessage.Assistant
                        if (finalAssistantMessage == null ||
                            finalAssistantMessage.toolCalls.isNotEmpty() ||
                            finalAssistantMessage.text.isBlank()
                        ) {
                            activeConversationId?.let { id ->
                                repository?.finishTurn(
                                    conversationId = id,
                                    userMessageId = userMessageId,
                                    terminalMessages = toStoredMessages(result.messages, System.currentTimeMillis()),
                                    userMessageState = StoredAssistantMessageState.FAILED,
                                    finishedAtEpochMillis = System.currentTimeMillis()
                                )
                            }
                            updateLastMessageState(StoredAssistantMessageState.FAILED)
                            appendConversationMessages(result.messages)
                            _uiState.update {
                                it.copy(error = "The assistant did not return a complete text response. You can try again.")
                            }
                        } else {
                            activeConversationId?.let { id ->
                                repository?.finishTurn(
                                    conversationId = id,
                                    userMessageId = userMessageId,
                                    terminalMessages = toStoredMessages(result.messages, System.currentTimeMillis()),
                                    userMessageState = StoredAssistantMessageState.COMPLETE,
                                    finishedAtEpochMillis = System.currentTimeMillis()
                                )
                            }
                            updateLastMessageState(StoredAssistantMessageState.COMPLETE)
                            appendConversationMessages(result.messages)
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable) {
                    activeConversationId?.let { id ->
                        try {
                            repository?.updateMessageState(
                                id,
                                userMessageId,
                                StoredAssistantMessageState.FAILED,
                                System.currentTimeMillis()
                            )
                        } catch (_: Exception) {
                            // Keep cancellation responsive even if persistence is unavailable.
                        }
                    }
                    updateLastMessageState(StoredAssistantMessageState.FAILED)
                    _uiState.update {
                        it.copy(streamingText = "", error = "Request stopped. The provider may already have received it; retry only if needed.")
                    }
                }
                throw cancelled
            } catch (_: Exception) {
                activeConversationId?.let { id ->
                    try {
                        repository?.updateMessageState(
                            id,
                            userMessageId,
                            StoredAssistantMessageState.FAILED,
                            System.currentTimeMillis()
                        )
                    } catch (_: Exception) {
                        // Preserve the original persistence/provider failure for the user.
                    }
                }
                updateLastMessageState(StoredAssistantMessageState.FAILED)
                _uiState.update {
                    it.copy(streamingText = "", error = "The assistant request could not be completed. Your message remains visible here, but its saved status may be uncertain.")
                }
            } finally {
                pendingToolConfirmation?.result?.cancel()
                pendingToolConfirmation = null
                activeRequestJob = null
                _uiState.update { it.copy(isSending = false, streamingText = "", pendingToolConfirmation = null) }
                refreshConversations()
            }
        }
    }

    private suspend fun awaitToolConfirmation(
        call: AssistantToolCall,
        preview: AssistantToolDispatchResult
    ): AssistantToolConfirmation {
        val summary = preview.confirmationSummary
            ?.takeIf(String::isNotBlank)
            ?: return AssistantToolConfirmation.NotProvided
        val deferred = CompletableDeferred<AssistantToolConfirmation>()
        val pending = PendingToolConfirmation(call, deferred)
        pendingToolConfirmation = pending
        _uiState.update {
            it.copy(
                pendingToolConfirmation = AssistantToolConfirmationPrompt(
                    toolId = call.toolId,
                    summary = summary
                )
            )
        }
        return try {
            deferred.await()
        } finally {
            if (pendingToolConfirmation === pending) {
                pendingToolConfirmation = null
                _uiState.update { it.copy(pendingToolConfirmation = null) }
            }
        }
    }

    /** Resolves only the exact tool call currently displayed for approval. */
    fun respondToToolConfirmation(approved: Boolean) {
        val pending = pendingToolConfirmation ?: return
        val confirmation = if (approved) {
            AssistantToolConfirmation.Approved(pending.call.callId, pending.call.arguments)
        } else {
            AssistantToolConfirmation.Denied(pending.call.callId, pending.call.arguments)
        }
        pending.result.complete(confirmation)
    }

    private fun appendConversationMessages(messages: List<AssistantConversationMessage>) {
        if (messages.isEmpty()) return
        _uiState.update { current ->
            current.copy(
                streamingText = "",
                messages = current.messages + messages,
                messageStates = current.messageStates + List(messages.size) { null },
            )
        }
    }


    private fun toStoredMessages(
        messages: List<AssistantConversationMessage>,
        createdAtEpochMillis: Long
    ): List<StoredAssistantMessage> = buildList {
        messages.forEach { message ->
            when (message) {
                is AssistantConversationMessage.User -> Unit
                is AssistantConversationMessage.Assistant -> {
                    if (message.toolCalls.isNotEmpty()) {
                        message.toolCalls.forEach { call ->
                            add(
                                StoredAssistantMessage(
                                    id = UUID.randomUUID().toString(),
                                    role = StoredAssistantMessageRole.TOOL_ACTIVITY,
                                    text = "Requested tool: ${call.toolId}",
                                    createdAtEpochMillis = createdAtEpochMillis,
                                    state = StoredAssistantMessageState.COMPLETE
                                )
                            )
                        }
                    } else if (message.text.isNotBlank()) {
                        add(
                            StoredAssistantMessage(
                                id = UUID.randomUUID().toString(),
                                role = StoredAssistantMessageRole.ASSISTANT,
                                text = message.text,
                                createdAtEpochMillis = createdAtEpochMillis,
                                state = StoredAssistantMessageState.COMPLETE
                            )
                        )
                    }
                }
                is AssistantConversationMessage.ToolResult -> {
                    val status = message.outcome.status.name.lowercase()
                    val summary = "${message.toolId} · ${status}: ${message.outcome.message}".take(MAX_ACTIVITY_CHARS)
                    add(
                        StoredAssistantMessage(
                            id = UUID.randomUUID().toString(),
                            role = StoredAssistantMessageRole.TOOL_ACTIVITY,
                            text = summary,
                            createdAtEpochMillis = createdAtEpochMillis,
                            state = StoredAssistantMessageState.COMPLETE
                        )
                    )
                }
                is AssistantConversationMessage.ToolActivity -> {
                    add(
                        StoredAssistantMessage(
                            id = UUID.randomUUID().toString(),
                            role = StoredAssistantMessageRole.TOOL_ACTIVITY,
                            text = message.text.take(MAX_ACTIVITY_CHARS),
                            createdAtEpochMillis = createdAtEpochMillis,
                            state = StoredAssistantMessageState.COMPLETE
                        )
                    )
                }
            }
        }
    }

    private fun updateLastMessageState(state: StoredAssistantMessageState) {
        _uiState.update { current ->
            if (current.messageStates.isEmpty()) current
            else current.copy(
                messageStates = current.messageStates.toMutableList().apply {
                    this[lastIndex] = if (conversationRepository != null) state else null
                }
            )
        }
    }

    class Factory(
        private val conversationService: AssistantConversationService,
        private val conversationRepository: AssistantConversationRepository? = null,
        private val capabilityGrantRepository: AssistantCapabilityGrantRepository? = null,
        private val mcpServerRepository: AssistantMcpServerRepository? = null,
        private val mcpCredentialStore: AssistantMcpCredentialStore? = null,
        private val mcpServerTransport: AssistantMcpServerTransport? = null,
        private val vaultRepository: VaultRepository? = null,
        private val documentRepository: DocumentRepository? = null,
        private val onLibraryNoteSaved: () -> Unit = {}
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(AssistantChatViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return AssistantChatViewModel(conversationService, conversationRepository, capabilityGrantRepository, mcpServerRepository, mcpCredentialStore, mcpServerTransport, vaultRepository, documentRepository, onLibraryNoteSaved) as T
        }
    }

    companion object {
        private const val MAX_SAVE_ANSWER_CHARS = 40_000
        private const val MAX_SAVED_SOURCE_CITATIONS = 50
        private const val MCP_CAPABILITY_VERSION = "1"
        private val MCP_CAPABILITY_PERMISSIONS = setOf(
            AssistantCapabilityPermission.NETWORK_ACCESS,
            AssistantCapabilityPermission.EXTERNAL_SIDE_EFFECT
        )
        private const val CORE_CAPABILITY_ID = "builtin.irminsul-core"
        private const val CORE_CAPABILITY_VERSION = "1"
        private val CORE_CAPABILITY_PERMISSIONS = setOf(
            AssistantCapabilityPermission.LOCAL_READ,
            AssistantCapabilityPermission.LOCAL_WRITE
        )
        const val MAX_MESSAGE_CHARS = 8_000
        const val MAX_TITLE_CHARS = 80
        const val MAX_ACTIVITY_CHARS = 500
        const val MAX_STREAMING_CHARS = 64_000
    }
}
