package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.irminsul.codex.domain.assistant.AssistantProviderConfiguration
import com.irminsul.codex.integration.assistant.AssistantProviderSettingsStore
import com.irminsul.codex.integration.security.AssistantProviderCredentialStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AssistantProviderSettingsUiState(
    val endpoint: String = AssistantProviderConfiguration.DEFAULT_ENDPOINT,
    val model: String = "",
    val hasApiKey: Boolean = false,
    val consentGranted: Boolean = false,
    val isSaving: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false
)

/** Owns provider settings and secret-store operations outside Compose. */
class AssistantProviderSettingsViewModel(
    private val settingsStore: AssistantProviderSettingsStore,
    private val credentialStore: AssistantProviderCredentialStore
) : ViewModel() {
    private val _uiState = MutableStateFlow(AssistantProviderSettingsUiState())
    val uiState: StateFlow<AssistantProviderSettingsUiState> = _uiState.asStateFlow()

    init { refresh() }

    fun updateEndpoint(value: String) = _uiState.update { it.copy(endpoint = value, message = null) }
    fun updateModel(value: String) = _uiState.update { it.copy(model = value, message = null) }

    fun save(apiKey: String, consentAccepted: Boolean) {
        if (!consentAccepted) {
            _uiState.update { it.copy(message = "Review and accept the AI data-use notice before enabling the provider.", isError = true) }
            return
        }
        val current = _uiState.value
        val configuration = AssistantProviderConfiguration(endpoint = current.endpoint.trim(), model = current.model.trim())
        configuration.validationError()?.let { message ->
            _uiState.update { it.copy(message = message, isError = true) }
            return
        }
        _uiState.update { it.copy(isSaving = true, message = null, isError = false) }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (apiKey.isNotBlank()) credentialStore.saveApiKey(configuration.providerId, apiKey)
                    check(!credentialStore.getApiKey(configuration.providerId).isNullOrBlank()) {
                        "Enter an API key before enabling this provider."
                    }
                    settingsStore.saveConfiguration(configuration)
                    settingsStore.grantConsent(configuration)
                }
                refresh()
                _uiState.update { it.copy(message = "Provider settings saved. The chat transport is not connected yet.", isError = false) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _uiState.update {
                    it.copy(isSaving = false, message = failure.message ?: "Could not save provider settings.", isError = true)
                }
            }
        }
    }

    fun revokeConsent() {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { settingsStore.revokeConsent() }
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
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    credentialStore.clearApiKey(AssistantProviderConfiguration.PROVIDER_ID)
                }
                refresh()
                _uiState.update { it.copy(message = "Saved provider API key cleared.", isError = false) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _uiState.update { it.copy(message = failure.message ?: "Could not clear the provider API key.", isError = true) }
            }
        }
    }

    private fun refresh() {
        viewModelScope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    val configuration = settingsStore.loadConfiguration()
                    val effective = configuration ?: AssistantProviderConfiguration(
                        endpoint = AssistantProviderConfiguration.DEFAULT_ENDPOINT, model = ""
                    )
                    Triple(
                        effective,
                        !credentialStore.getApiKey(AssistantProviderConfiguration.PROVIDER_ID).isNullOrBlank(),
                        configuration?.let(settingsStore::hasCurrentConsent) == true
                    )
                }
                _uiState.update {
                    it.copy(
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

    class Factory(
        private val settingsStore: AssistantProviderSettingsStore,
        private val credentialStore: AssistantProviderCredentialStore
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(AssistantProviderSettingsViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return AssistantProviderSettingsViewModel(settingsStore, credentialStore) as T
        }
    }
}
