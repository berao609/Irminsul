package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.irminsul.codex.domain.assistant.AssistantProviderConfiguration
import com.irminsul.codex.domain.assistant.AssistantProviderCredentialRepository
import com.irminsul.codex.domain.assistant.AssistantProviderRegistry
import com.irminsul.codex.domain.assistant.AssistantProviderSettingsRepository
import com.irminsul.codex.domain.assistant.AssistantProviderTransportKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AssistantModelOption(val id: String, val displayName: String)

data class AssistantProviderSettingsUiState(
    val providerId: String = AssistantProviderConfiguration.PROVIDER_ID,
    val endpoint: String = AssistantProviderConfiguration.DEFAULT_ENDPOINT,
    val model: String = "",
    val models: List<AssistantModelOption> = emptyList(),
    val hasApiKey: Boolean = false,
    val consentGranted: Boolean = false,
    val isSaving: Boolean = false,
    val isLoadingModels: Boolean = false,
    val showAdvancedEndpoint: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false
) {
    val providers get() = AssistantProviderRegistry.all()
}

/** Owns provider selection, live model discovery, and secret-store operations. */
class AssistantProviderSettingsViewModel(
    private val settingsRepository: AssistantProviderSettingsRepository,
    private val credentialRepository: AssistantProviderCredentialRepository,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()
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
                val models = withContext(Dispatchers.IO) {
                    val base = current.endpoint.trim().trimEnd('/')
                    val url = when (descriptor.transportKind) {
                        AssistantProviderTransportKind.ANTHROPIC_NATIVE -> "$base/models?limit=1000"
                        AssistantProviderTransportKind.OPENAI_COMPATIBLE -> "$base/models"
                    }
                    val builder = Request.Builder().url(url).get()
                    when (descriptor.transportKind) {
                        AssistantProviderTransportKind.ANTHROPIC_NATIVE -> builder
                            .header("x-api-key", key)
                            .header("anthropic-version", "2023-06-01")
                        AssistantProviderTransportKind.OPENAI_COMPATIBLE -> builder
                            .header("Authorization", "Bearer $key")
                    }
                    httpClient.newCall(builder.build()).execute().use { response ->
                        if (!response.isSuccessful) {
                            throw IllegalStateException(
                                when (response.code) {
                                    401, 403 -> "The API key was rejected. Check the key and provider."
                                    404 -> "This provider does not expose a model list at this endpoint. You can enter a model ID manually."
                                    else -> "Model lookup failed (HTTP ${response.code}). Check the provider and endpoint."
                                }
                            )
                        }
                        val body = response.body?.string().orEmpty()
                        val root = JSONObject(body)
                        val data = root.optJSONArray("data")
                            ?: root.optJSONArray("models")
                            ?: throw IllegalStateException("The provider returned an unrecognized model catalogue.")
                        buildList {
                            for (index in 0 until data.length()) {
                                val item = data.optJSONObject(index) ?: continue
                                val id = item.optString("id").takeIf { it.isNotBlank() }
                                    ?: item.optString("name").takeIf { it.isNotBlank() }
                                    ?: continue
                                val name = item.optString("display_name").takeIf { it.isNotBlank() }
                                    ?: item.optString("name").takeIf { it.isNotBlank() && it != id }
                                    ?: id
                                add(AssistantModelOption(id, name))
                            }
                        }.distinctBy { it.id }.sortedBy { it.displayName.lowercase() }
                    }
                }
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

    class Factory(
        private val settingsRepository: AssistantProviderSettingsRepository,
        private val credentialRepository: AssistantProviderCredentialRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(AssistantProviderSettingsViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return AssistantProviderSettingsViewModel(settingsRepository, credentialRepository) as T
        }
    }
}
