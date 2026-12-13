package com.irminsul.codex.presentation.viewmodel

import com.irminsul.codex.domain.assistant.AssistantProviderConfiguration
import com.irminsul.codex.domain.assistant.AssistantProviderCredentialRepository
import com.irminsul.codex.domain.assistant.AssistantProviderModel
import com.irminsul.codex.domain.assistant.AssistantProviderModelCatalog
import com.irminsul.codex.domain.assistant.AssistantProviderSettingsRepository
import com.irminsul.codex.domain.assistant.AssistantConversationMessage
import com.irminsul.codex.domain.assistant.AssistantTransport
import com.irminsul.codex.domain.assistant.AssistantTransportRequest
import com.irminsul.codex.domain.assistant.AssistantTransportResponse
import com.irminsul.codex.domain.assistant.AssistantTransportFinishReason
import com.irminsul.codex.domain.assistant.AssistantTransportResult
import com.irminsul.codex.domain.assistant.AssistantTransportFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AssistantProviderSettingsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var settings: FakeSettings
    private lateinit var credentials: FakeCredentials
    private lateinit var catalog: FakeCatalog
    private lateinit var viewModel: AssistantProviderSettingsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        settings = FakeSettings()
        credentials = FakeCredentials()
        catalog = FakeCatalog()
        viewModel = AssistantProviderSettingsViewModel(settings, credentials, catalog)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun chatReadinessRequiresSavedKeyConsentAndModel() {
        assertFalse(AssistantProviderSettingsUiState(hasApiKey = true, consentGranted = true).isReadyForChat)
        assertFalse(AssistantProviderSettingsUiState(hasApiKey = true, model = "test-model").isReadyForChat)
        assertFalse(AssistantProviderSettingsUiState(consentGranted = true, model = "test-model").isReadyForChat)
        assertTrue(
            AssistantProviderSettingsUiState(
                hasApiKey = true,
                consentGranted = true,
                model = "test-model"
            ).isReadyForChat
        )
    }

    @Test
    fun restoresSavedProviderAndItsProviderScopedCredentialState() = runTest(dispatcher) {
        settings.configuration = AssistantProviderConfiguration(
            providerId = "claude",
            endpoint = "https://api.anthropic.com/v1",
            model = "claude-sonnet"
        )
        settings.consentedConfiguration = settings.configuration
        credentials.keys["claude"] = "saved-claude-key"

        viewModel = AssistantProviderSettingsViewModel(settings, credentials, catalog)
        advanceUntilIdle()

        assertEquals("claude", viewModel.uiState.value.providerId)
        assertEquals("claude-sonnet", viewModel.uiState.value.model)
        assertTrue(viewModel.uiState.value.hasApiKey)
        assertTrue(viewModel.uiState.value.consentGranted)
    }

    @Test
    fun selectingProviderResetsModelAndLoadsOnlyThatProvidersKeyStatus() = runTest(dispatcher) {
        credentials.keys["claude"] = "claude-key"

        viewModel.selectProvider("claude")
        advanceUntilIdle()

        assertEquals("claude", viewModel.uiState.value.providerId)
        assertEquals("https://api.anthropic.com/v1", viewModel.uiState.value.endpoint)
        assertEquals("", viewModel.uiState.value.model)
        assertTrue(viewModel.uiState.value.hasApiKey)
        assertFalse(viewModel.uiState.value.consentGranted)
    }

    @Test
    fun modelDiscoveryUsesEnteredKeyAndSelectedProviderEndpoint() = runTest(dispatcher) {
        viewModel.selectProvider("openrouter")
        advanceUntilIdle()
        catalog.models = listOf(
            AssistantProviderModel("openai/gpt-test", "GPT Test"),
            AssistantProviderModel("anthropic/claude-test", "Claude Test")
        )

        viewModel.loadModels(" entered-key ")
        advanceUntilIdle()

        assertEquals("openrouter", catalog.lastProviderId)
        assertEquals("https://openrouter.ai/api/v1", catalog.lastEndpoint)
        assertEquals("entered-key", catalog.lastApiKey)
        assertEquals(2, viewModel.uiState.value.models.size)
        assertEquals("openai/gpt-test", viewModel.uiState.value.model)
        assertFalse(viewModel.uiState.value.isLoadingModels)
        assertFalse(viewModel.uiState.value.isError)
    }

    @Test
    fun modelDiscoveryReusesSavedProviderKeyWhenInputIsBlank() = runTest(dispatcher) {
        viewModel.selectProvider("claude")
        credentials.keys["claude"] = "saved-key"
        advanceUntilIdle()

        viewModel.loadModels("")
        advanceUntilIdle()

        assertEquals("saved-key", catalog.lastApiKey)
        assertEquals("claude", catalog.lastProviderId)
    }

    @Test
    fun modelDiscoveryFailureIsVisibleAndClearsLoadingState() = runTest(dispatcher) {
        catalog.failure = IllegalStateException("API key rejected")

        viewModel.loadModels("bad-key")
        advanceUntilIdle()

        assertEquals("API key rejected", viewModel.uiState.value.message)
        assertTrue(viewModel.uiState.value.isError)
        assertFalse(viewModel.uiState.value.isLoadingModels)
    }

    @Test
    fun connectionTestUsesStreamingWithMinimalPromptWithoutContextOrToolsAndReportsSuccess() = runTest(dispatcher) {
        val saved = AssistantProviderConfiguration(endpoint = AssistantProviderConfiguration.DEFAULT_ENDPOINT, model = "test-model")
        settings.configuration = saved
        settings.consentedConfiguration = saved
        credentials.keys[saved.providerId] = "saved-key"
        var capturedRequest: AssistantTransportRequest? = null
        var capturedDeltas = ""
        val factory = AssistantTransportFactory { _, _, _, _ ->
            object : AssistantTransport {
                override suspend fun send(request: AssistantTransportRequest): AssistantTransportResult {
                    error("Connection test must use the streaming transport path.")
                }

                override suspend fun sendStreaming(
                    request: AssistantTransportRequest,
                    onTextDelta: (String) -> Unit
                ): AssistantTransportResult {
                    capturedRequest = request
                    onTextDelta("Connected ")
                    onTextDelta("through streaming.")
                    capturedDeltas = "Connected through streaming."
                    return AssistantTransportResult.Success(
                        AssistantTransportResponse(
                            AssistantConversationMessage.Assistant(capturedDeltas),
                            AssistantTransportFinishReason.COMPLETED
                        )
                    )
                }
            }
        }
        viewModel = AssistantProviderSettingsViewModel(settings, credentials, catalog, factory)
        advanceUntilIdle()

        viewModel.testConnection()
        advanceUntilIdle()

        val request = requireNotNull(capturedRequest)
        assertEquals(null, request.context)
        assertTrue(request.tools.isEmpty())
        assertEquals(0, request.maxToolCalls)
        assertEquals(32, request.maxCompletionTokens)
        assertTrue(request.messages.single() is AssistantConversationMessage.User)
        assertEquals(capturedDeltas, viewModel.uiState.value.connectionTestResponse)
        assertTrue(viewModel.uiState.value.message.orEmpty().contains("streamed a response"))
        assertFalse(viewModel.uiState.value.isError)
        assertFalse(viewModel.uiState.value.isTestingConnection)
    }

    @Test
    fun connectionTestDoesNotSendWhenSavedSettingsDifferFromCurrentSelection() = runTest(dispatcher) {
        val saved = AssistantProviderConfiguration(endpoint = AssistantProviderConfiguration.DEFAULT_ENDPOINT, model = "saved-model")
        settings.configuration = saved
        settings.consentedConfiguration = saved
        credentials.keys[saved.providerId] = "saved-key"
        var transportInvoked = false
        val factory = AssistantTransportFactory { _, _, _, _ ->
            AssistantTransport {
                transportInvoked = true
                AssistantTransportResult.Failure(
                    com.irminsul.codex.domain.assistant.AssistantTransportFailure(
                        com.irminsul.codex.domain.assistant.AssistantTransportFailureKind.NETWORK,
                        "unexpected"
                    )
                )
            }
        }
        viewModel = AssistantProviderSettingsViewModel(settings, credentials, catalog, factory)
        advanceUntilIdle()
        viewModel.updateModel("unsaved-model")

        viewModel.testConnection()
        advanceUntilIdle()

        assertFalse(transportInvoked)
        assertTrue(viewModel.uiState.value.isError)
        assertTrue(viewModel.uiState.value.message.orEmpty().contains("Save the current"))
    }

    @Test
    fun savePersistsProviderCredentialConfigurationAndConsent() = runTest(dispatcher) {
        viewModel.selectProvider("gemini")
        advanceUntilIdle()
        viewModel.updateModel("gemini-2.5-flash")
        viewModel.save("gemini-api-key", consentAccepted = true)
        advanceUntilIdle()

        assertEquals("gemini-api-key", credentials.keys["gemini"])
        assertEquals("gemini", settings.configuration?.providerId)
        assertEquals("gemini-2.5-flash", settings.configuration?.model)
        assertEquals(settings.configuration, settings.consentedConfiguration)
        assertTrue(viewModel.uiState.value.consentGranted)
        assertTrue(viewModel.uiState.value.message.orEmpty().contains("saved"))
    }

    @Test
    fun saveWithoutExplicitConsentDoesNotPersistAnything() = runTest(dispatcher) {
        viewModel.save("api-key", consentAccepted = false)
        advanceUntilIdle()

        assertNull(settings.configuration)
        assertTrue(credentials.keys.isEmpty())
        assertTrue(viewModel.uiState.value.isError)
    }

    @Test
    fun clearCredentialOnlyRemovesCurrentlySelectedProviderKey() = runTest(dispatcher) {
        credentials.keys["openai"] = "openai-key"
        credentials.keys["claude"] = "claude-key"

        viewModel.selectProvider("claude")
        advanceUntilIdle()
        viewModel.clearApiKey()
        advanceUntilIdle()

        assertFalse(credentials.keys.containsKey("claude"))
        assertEquals("openai-key", credentials.keys["openai"])
        assertFalse(viewModel.uiState.value.hasApiKey)
    }

    private class FakeSettings : AssistantProviderSettingsRepository {
        var configuration: AssistantProviderConfiguration? = null
        var consentedConfiguration: AssistantProviderConfiguration? = null

        override suspend fun loadConfiguration() = configuration
        override suspend fun hasCurrentConsent(configuration: AssistantProviderConfiguration) =
            consentedConfiguration == configuration
        override suspend fun saveConfiguration(configuration: AssistantProviderConfiguration) {
            this.configuration = configuration
        }
        override suspend fun grantConsent(configuration: AssistantProviderConfiguration) {
            consentedConfiguration = configuration
        }
        override suspend fun revokeConsent() {
            consentedConfiguration = null
        }
    }

    private class FakeCredentials : AssistantProviderCredentialRepository {
        val keys = mutableMapOf<String, String>()
        override suspend fun getApiKey(providerId: String) = keys[providerId]
        override suspend fun hasApiKey(providerId: String) = !keys[providerId].isNullOrBlank()
        override suspend fun saveApiKey(providerId: String, apiKey: String) {
            keys[providerId] = apiKey
        }
        override suspend fun clearApiKey(providerId: String) {
            keys.remove(providerId)
        }
    }

    private class FakeCatalog : AssistantProviderModelCatalog {
        var models = listOf(AssistantProviderModel("test-model", "Test Model"))
        var failure: Exception? = null
        var lastProviderId: String? = null
        var lastEndpoint: String? = null
        var lastApiKey: String? = null

        override suspend fun loadModels(
            providerId: String,
            endpoint: String,
            apiKey: String
        ): List<AssistantProviderModel> {
            lastProviderId = providerId
            lastEndpoint = endpoint
            lastApiKey = apiKey
            failure?.let { throw it }
            return models
        }
    }
}
