package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.irminsul.codex.domain.assistant.AssistantProviderConfiguration
import com.irminsul.codex.domain.assistant.AssistantProviderCredentialRepository
import com.irminsul.codex.domain.assistant.AssistantProviderModel
import com.irminsul.codex.domain.assistant.AssistantProviderModelCatalog
import com.irminsul.codex.domain.assistant.AssistantProviderRegistry
import com.irminsul.codex.domain.assistant.AssistantProviderSettingsRepository
import com.irminsul.codex.domain.assistant.AssistantExecutionAuthorizer
import com.irminsul.codex.domain.assistant.AssistantExecutionAuthorization
import com.irminsul.codex.domain.assistant.AssistantExecutionBlockReason
import com.irminsul.codex.domain.assistant.AssistantConversationMessage
import com.irminsul.codex.domain.assistant.AssistantTransportRequest
import com.irminsul.codex.domain.assistant.AssistantTransportResult
import com.irminsul.codex.domain.assistant.AssistantTransportFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AssistantProviderSettingsUiState(
    val providerId: String = AssistantProviderConfiguration.PROVIDER_ID,
    val endpoint: String = AssistantProviderConfiguration.DEFAULT_ENDPOINT,
    val model: String = "",
    val models: List<AssistantProviderModel> = emptyList(),
    val hasApiKey: Boolean = false,
    val consentGranted: Boolean = false,
    val isSaving: Boolean = false,
    val isLoadingModels: Boolean = false,
    val isTestingConnection: Boolean = false,
    val connectionTestResponse: String = "",
    val showAdvancedEndpoint: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false
) {
    val providers get() = AssistantProviderRegistry.all()
    val isReadyForChat get() = hasApiKey && consentGranted && model.isNotBlank()
}

/** Owns provider selection, live model discovery, and secret-store operations. */
class AssistantProviderSettingsViewModel(
    private val settingsRepository: AssistantProviderSettingsRepository,
    private val credentialRepository: AssistantProviderCredentialRepository,
    private val modelCatalog: AssistantProviderModelCatalog,
    private val transportFactory: AssistantTransportFactory? = null
) : ViewModel() {
    private val _uiState = MutableStateFlow(AssistantProviderSettingsUiState())
    val uiState: StateFlow<AssistantProviderSettingsUiState> = _uiState.asStateFlow()

    init { refresh() }

    fun selectProvider(providerId: String) {
        val descriptor = AssistantProviderRegistry.get(providerId) ?: return
        _uiState.update {
            it.copy(
                providerId = descriptor.id,
                endpoint = descriptor.defaultEndpoint,
                model = "",
                models = emptyList(),
                hasApiKey = false,
                consentGranted = false,
                message = null,
                isError = false
            )
        }
        refreshProviderCredentials(providerId)
    }

    fun updateEndpoint(value: String) = _uiState.update { it.copy(endpoint = value, message = null) }
    fun updateModel(value: String) = _uiState.update { it.copy(model = value, message = null) }
    fun toggleAdvancedEndpoint() = _uiState.update { it.copy(showAdvancedEndpoint = !it.showAdvancedEndpoint) }

    fun loadModels(apiKey: String) {
        val current = _uiState.value
        val descriptor = AssistantProviderRegistry.get(current.providerId) ?: return
        _uiState.update { it.copy(isLoadingModels = true, message = null, isError = false) }
        viewModelScope.launch {
            try {
                val key = apiKey.trim().ifBlank {
                    credentialRepository.getApiKey(current.providerId).orEmpty()
                }
                check(key.isNotBlank()) { "Enter this provider's API key to load its models." }
                val models = modelCatalog.loadModels(
                    providerId = current.providerId,
                    endpoint = current.endpoint,
                    apiKey = key
                )
                _uiState.update {
                    it.copy(
                        models = models,
                        model = it.model.takeIf { selected -> models.any { option -> option.id == selected } }
                            ?: models.firstOrNull()?.id.orEmpty(),
                        isLoadingModels = false,
                        message = if (models.isEmpty()) "No models were returned. You can enter a model ID manually." else "Loaded ${models.size} models from ${descriptor.displayName}.",
                        isError = false
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _uiState.update {
                    it.copy(isLoadingModels = false, message = failure.message ?: "Could not load models.", isError = true)
                }
            }
        }
    }

    fun testConnection() {
        val current = _uiState.value
        if (current.isTestingConnection) return
        val descriptor = AssistantProviderRegistry.get(current.providerId)
        if (descriptor == null || current.model.isBlank() || !current.hasApiKey || !current.consentGranted) {
            _uiState.update { it.copy(message = "Save a provider, model, API key, and consent before testing the connection.", isError = true) }
            return
        }
        _uiState.update {
            it.copy(isTestingConnection = true, connectionTestResponse = "", message = null, isError = false)
        }
        viewModelScope.launch {
            val streamedText = StringBuilder()
            try {
                val saved = settingsRepository.loadConfiguration()
                    ?: error("Save provider settings before testing the connection.")
                check(saved == AssistantProviderConfiguration(current.providerId, current.endpoint.trim(), current.model.trim())) {
                    "Save the current provider and model settings before testing the connection."
                }
                check(settingsRepository.hasCurrentConsent(saved)) {
                    "Current AI data-use consent is required before testing."
                }
                check(credentialRepository.hasApiKey(saved.providerId)) {
                    "The saved API key is unavailable. Save it again before testing."
                }
                val authorizer = AssistantExecutionAuthorizer {
                    val config = settingsRepository.loadConfiguration()
                    if (config == saved && settingsRepository.hasCurrentConsent(saved) &&
                        credentialRepository.hasApiKey(saved.providerId)) {
                        AssistantExecutionAuthorization.Allowed
                    } else {
                        AssistantExecutionAuthorization.Blocked(AssistantExecutionBlockReason.CONSENT_REQUIRED)
                    }
                }
                val transport = requireNotNull(transportFactory) { "Provider connection testing is unavailable in this configuration." }
                    .create(descriptor, settingsRepository, credentialRepository, authorizer)
                when (val result = transport.sendStreaming(
                    AssistantTransportRequest(
                        messages = listOf(AssistantConversationMessage.User(
                            "Reply with a brief confirmation that the Irminsul provider connection works."
                        )),
                        context = null,
                        tools = emptyList(),
                        maxToolCalls = 0,
                        maxCompletionTokens = CONNECTION_TEST_MAX_TOKENS
                    )
                ) { delta ->
                    if (delta.isNotEmpty()) {
                        streamedText.append(delta)
                        val preview = streamedText.toString().takeLast(MAX_CONNECTION_TEST_PREVIEW_CHARS)
                        _uiState.update { it.copy(connectionTestResponse = preview) }
                    }
                }) {
                    is AssistantTransportResult.Success -> {
                        val response = result.response.assistantMessage
                        check(response.text.isNotBlank() && response.toolCalls.isEmpty()) {
                            "The model did not return a normal text response. Check model compatibility."
                        }
                        check(streamedText.isNotEmpty() && streamedText.toString() == response.text) {
                            "The provider did not complete a valid streaming text response. Check streaming support for this model."
                        }
                        _uiState.update {
                            it.copy(
                                isTestingConnection = false,
                                connectionTestResponse = response.text.takeLast(MAX_CONNECTION_TEST_PREVIEW_CHARS),
                                message = "Connection successful. ${descriptor.displayName} streamed a response from ${current.model}.",
                                isError = false
                            )
                        }
                    }
                    is AssistantTransportResult.Failure -> error(result.failure.message)
                }
            } catch (cancelled: CancellationException) {
                _uiState.update { it.copy(isTestingConnection = false) }
                throw cancelled
            } catch (failure: Exception) {
                _uiState.update {
                    it.copy(isTestingConnection = false, message = failure.message ?: "The provider connection test failed.", isError = true)
                }
            }
        }
    }

    fun save(apiKey: String, consentAccepted: Boolean) {
        if (!consentAccepted) {
            _uiState.update { it.copy(message = "Review and accept the AI data-use notice before enabling the provider.", isError = true) }
            return
        }
        val current = _uiState.value
        val configuration = AssistantProviderConfiguration(
            providerId = current.providerId,
            endpoint = current.endpoint.trim(),
            model = current.model.trim()
        )
        configuration.validationError()?.let { message ->
            _uiState.update { it.copy(message = message, isError = true) }
            return
        }
        _uiState.update { it.copy(isSaving = true, message = null, isError = false) }
        viewModelScope.launch {
            try {
                if (apiKey.isNotBlank()) credentialRepository.saveApiKey(configuration.providerId, apiKey.trim())
                check(credentialRepository.hasApiKey(configuration.providerId)) {
                    "Enter an API key for the selected provider before saving."
                }
                settingsRepository.saveConfiguration(configuration)
                settingsRepository.grantConsent(configuration)
                refresh()
                _uiState.update { it.copy(message = "Provider settings saved. The selected provider and model are ready for assistant requests.", isError = false) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _uiState.update { it.copy(isSaving = false, message = failure.message ?: "Could not save provider settings.", isError = true) }
            }
        }
    }

    fun revokeConsent() {
        viewModelScope.launch {
            try {
                settingsRepository.revokeConsent()
                refresh()
                _uiState.update { it.copy(message = "AI data-use consent revoked. Provider execution is blocked.", isError = false) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _uiState.update { it.copy(message = failure.message ?: "Could not revoke consent.", isError = true) }
            }
        }
    }

    fun clearApiKey() {
        val providerId = _uiState.value.providerId
        viewModelScope.launch {
            try {
                credentialRepository.clearApiKey(providerId)
                refreshProviderCredentials(providerId)
                _uiState.update { it.copy(message = "Saved API key for the selected provider cleared.", isError = false) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _uiState.update { it.copy(message = failure.message ?: "Could not clear the provider API key.", isError = true) }
            }
        }
    }

    private fun refreshProviderCredentials(providerId: String) {
        viewModelScope.launch {
            try {
                val hasKey = credentialRepository.hasApiKey(providerId)
                _uiState.update { it.copy(hasApiKey = hasKey) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _uiState.update { it.copy(message = failure.message ?: "Could not check saved API key.", isError = true) }
            }
        }
    }

    private fun refresh() {
        viewModelScope.launch {
            try {
                val configuration = settingsRepository.loadConfiguration()
                val effective = configuration ?: AssistantProviderConfiguration(
                    endpoint = AssistantProviderConfiguration.DEFAULT_ENDPOINT, model = ""
                )
                val loaded = Triple(
                    effective,
                    credentialRepository.hasApiKey(effective.providerId),
                    configuration?.let { settingsRepository.hasCurrentConsent(it) } == true
                )
                _uiState.update {
                    it.copy(
                        providerId = loaded.first.providerId,
                        endpoint = loaded.first.endpoint,
                        model = loaded.first.model,
                        hasApiKey = loaded.second,
                        consentGranted = loaded.third,
                        isSaving = false
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _uiState.update { it.copy(isSaving = false, message = failure.message ?: "Could not load provider settings.", isError = true) }
            }
        }
    }

    companion object {
        private const val CONNECTION_TEST_MAX_TOKENS = 32
        private const val MAX_CONNECTION_TEST_PREVIEW_CHARS = 4_096
    }

    class Factory(
        private val settingsRepository: AssistantProviderSettingsRepository,
        private val credentialRepository: AssistantProviderCredentialRepository,
        private val modelCatalog: AssistantProviderModelCatalog,
        private val transportFactory: AssistantTransportFactory? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(AssistantProviderSettingsViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return AssistantProviderSettingsViewModel(settingsRepository, credentialRepository, modelCatalog, transportFactory) as T
        }
    }
}
