package com.irminsul.codex.integration.assistant

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.yield

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.irminsul.codex.domain.assistant.AssistantExecutionAuthorization
import com.irminsul.codex.domain.assistant.AssistantExecutionBlockReason
import com.irminsul.codex.domain.assistant.AssistantProviderConfiguration
import com.irminsul.codex.integration.security.AssistantProviderCredentialStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Exercises the production settings store, Android Keystore credential store, and
 * execution authorizer together. No provider network request or real API key is used.
 */
@RunWith(AndroidJUnit4::class)
class AssistantProviderExecutionAuthorizationIntegrationTest {
    private lateinit var settingsStore: AssistantProviderSettingsStore
    private lateinit var credentialStore: AssistantProviderCredentialStore
    private lateinit var authorizer: AssistantProviderExecutionAuthorizer

    private val configuration = AssistantProviderConfiguration(
        providerId = AssistantProviderConfiguration.PROVIDER_ID,
        endpoint = AssistantProviderConfiguration.DEFAULT_ENDPOINT,
        model = "integration-test-model"
    )

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.getSharedPreferences(SETTINGS_PREFERENCES, Context.MODE_PRIVATE)
            .edit().clear().commit()
        settingsStore = AssistantProviderSettingsStore(context)
        credentialStore = AssistantProviderCredentialStore(context)
        credentialStore.clearApiKey(configuration.providerId)
        authorizer = AssistantProviderExecutionAuthorizer(settingsStore, credentialStore)
    }

    @After
    fun tearDown() {
        settingsStore.revokeConsent()
        credentialStore.clearApiKey(configuration.providerId)
        InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences(SETTINGS_PREFERENCES, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @Test
    fun authorizationRequiresConfigurationConsentAndSavedCredentialInOrder() = runBlocking {
        assertBlocked(AssistantExecutionBlockReason.PROVIDER_NOT_CONFIGURED)

        settingsStore.saveConfiguration(configuration)
        assertBlocked(AssistantExecutionBlockReason.CONSENT_REQUIRED)

        settingsStore.grantConsent(configuration)
        assertBlocked(AssistantExecutionBlockReason.API_KEY_MISSING)

        credentialStore.saveApiKey(configuration.providerId, "integration-only-secret")
        assertSame(AssistantExecutionAuthorization.Allowed, authorizer.authorize())

        settingsStore.revokeConsent()
        assertBlocked(AssistantExecutionBlockReason.CONSENT_REQUIRED)
    }

    @Test
    fun changingEndpointInvalidatesPreviouslyGrantedConsent() = runBlocking {
        settingsStore.saveConfiguration(configuration)
        settingsStore.grantConsent(configuration)
        credentialStore.saveApiKey(configuration.providerId, "integration-only-secret")
        assertSame(AssistantExecutionAuthorization.Allowed, authorizer.authorize())

        settingsStore.saveConfiguration(configuration.copy(endpoint = "https://api.example.invalid/v2"))

        assertBlocked(AssistantExecutionBlockReason.CONSENT_REQUIRED)
    }

    @Test
    fun credentialRotationChangesTheGenerationWithoutChangingProviderConsent() = runBlocking {
        settingsStore.saveConfiguration(configuration)
        settingsStore.grantConsent(configuration)
        credentialStore.saveApiKey(configuration.providerId, "first-integration-secret")
        val original = credentialStore.getCredentialSnapshot(configuration.providerId)!!

        credentialStore.saveApiKey(configuration.providerId, "replacement-integration-secret")
        val replacement = credentialStore.getCredentialSnapshot(configuration.providerId)!!

        assertNotEquals(original.second, replacement.second)
        assertEquals("replacement-integration-secret", replacement.first)
        assertSame(AssistantExecutionAuthorization.Allowed, authorizer.authorize())
    }

    @Test
    fun changingModelInvalidatesPreviouslyGrantedConsent() = runBlocking {
        settingsStore.saveConfiguration(configuration)
        settingsStore.grantConsent(configuration)
        credentialStore.saveApiKey(configuration.providerId, "integration-only-secret")
        assertSame(AssistantExecutionAuthorization.Allowed, authorizer.authorize())

        settingsStore.saveConfiguration(configuration.copy(model = "different-model"))

        assertBlocked(AssistantExecutionBlockReason.CONSENT_REQUIRED)
    }

    @Test
    fun everyProviderMutationWaitsForDispatchAdmissionCriticalSection() = runBlocking {
        settingsStore.saveConfiguration(configuration)
        settingsStore.grantConsent(configuration)
        credentialStore.saveApiKey(configuration.providerId, "integration-only-secret")
        val repository = AssistantProviderSettingsRepositoryImpl(settingsStore, credentialStore)

        suspend fun assertMutationWaits(mutation: suspend () -> Unit) {
            val pending = AssistantProviderDispatchGate.withMutationLock {
                val deferred = async(Dispatchers.IO) { mutation() }
                yield()
                assertFalse("provider mutation must wait for the dispatch gate", deferred.isCompleted)
                deferred
            }
            pending.await()
        }

        val replacement = configuration.copy(model = "replacement-model")
        assertMutationWaits { repository.saveConfiguration(replacement) }
        assertMutationWaits { repository.grantConsent(replacement) }
        assertMutationWaits { repository.saveApiKey(configuration.providerId, "replacement-secret") }
        assertMutationWaits { repository.clearApiKey(configuration.providerId) }
        assertMutationWaits { repository.revokeConsent() }

        assertFalse(settingsStore.hasCurrentConsent(replacement))
        assertEquals(null, credentialStore.getApiKey(configuration.providerId))
    }

    private suspend fun assertBlocked(expected: AssistantExecutionBlockReason) {
        assertEquals(
            AssistantExecutionAuthorization.Blocked(expected),
            authorizer.authorize()
        )
    }

    private companion object {
        const val SETTINGS_PREFERENCES = "irminsul_assistant_provider_settings"
    }
}
