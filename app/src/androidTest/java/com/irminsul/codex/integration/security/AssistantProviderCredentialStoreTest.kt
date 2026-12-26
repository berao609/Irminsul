package com.irminsul.codex.integration.security

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.security.GeneralSecurityException
import java.security.KeyStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AssistantProviderCredentialStoreTest {
    private lateinit var context: Context
    private lateinit var preferences: android.content.SharedPreferences
    private lateinit var store: AssistantProviderCredentialStore

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        preferences.edit().clear().commit()
        store = AssistantProviderCredentialStore(context)
        PROVIDER_IDS.forEach(store::clearApiKey)
    }

    @After
    fun tearDown() {
        PROVIDER_IDS.forEach(store::clearApiKey)
        preferences.edit().clear().commit()
    }

    @Test
    fun encryptsApiKeyInDedicatedPreferencesAndRestoresIt() {
        val apiKey = "sample-provider-secret"
        store.saveApiKey(OPENAI, apiKey)

        assertFalse(preferences.all.values.contains(apiKey))
        assertTrue(preferences.getString(preferenceKey(OPENAI), null)!!.startsWith("v1:"))
        assertEquals(apiKey, AssistantProviderCredentialStore(context).getApiKey(OPENAI))
    }

    @Test
    fun credentialGenerationIsStableUntilCredentialChangesAndIsRemovedOnClear() {
        store.saveApiKey(OPENAI, "first-secret")
        val first = store.getCredentialGenerationReference(OPENAI)
        assertTrue(first!!.matches(Regex("[0-9a-f-]{36}")))
        assertEquals(first, store.getCredentialGenerationReference(OPENAI))
        store.saveApiKey(OPENAI, "second-secret")
        val second = store.getCredentialGenerationReference(OPENAI)
        assertNotEquals(first, second)
        store.clearApiKey(OPENAI)
        assertNull(store.getCredentialGenerationReference(OPENAI))
    }

    @Test
    fun legacyCredentialGetsOneStableGenerationReferenceOnFirstRead() {
        store.saveApiKey(OPENAI, "legacy-secret")
        preferences.edit().remove(generationPreferenceKey(OPENAI)).commit()
        val migrated = store.getCredentialGenerationReference(OPENAI)
        assertNotNull(migrated)
        assertEquals(migrated, store.getCredentialGenerationReference(OPENAI))
        assertEquals("legacy-secret", store.getApiKey(OPENAI))
    }

    @Test
    fun keepsProviderCredentialsIsolated() {
        val openAiKey = "openai-secret"
        val alternateKey = "alternate-secret"
        store.saveApiKey(OPENAI, openAiKey)
        store.saveApiKey(ALTERNATE, alternateKey)

        assertEquals(openAiKey, store.getApiKey(OPENAI))
        assertEquals(alternateKey, store.getApiKey(ALTERNATE))
        store.clearApiKey(OPENAI)
        assertNull(store.getApiKey(OPENAI))
        assertEquals(alternateKey, store.getApiKey(ALTERNATE))
    }

    @Test
    fun replacingApiKeyStoresOnlyLatestValue() {
        store.saveApiKey(OPENAI, "first-secret")
        store.saveApiKey(OPENAI, "second-secret")

        assertEquals("second-secret", store.getApiKey(OPENAI))
        assertFalse(preferences.all.values.contains("first-secret"))
        assertFalse(preferences.all.values.contains("second-secret"))
    }

    @Test
    fun clearingApiKeyRemovesCiphertextAndKeystoreAlias() {
        store.saveApiKey(OPENAI, "sample-secret")
        store.clearApiKey(OPENAI)

        assertNull(store.getApiKey(OPENAI))
        assertNull(preferences.getString(preferenceKey(OPENAI), null))
        assertFalse(loadKeyStore().containsAlias(keyAlias(OPENAI)))
    }

    @Test
    fun rejectsInvalidProviderIdentifiers() {
        listOf("", "OpenAI", "../openai", "openai/provider", "open ai", "a".repeat(49))
            .forEach { invalidId ->
                assertTrue(runCatching { store.getApiKey(invalidId) }.isFailure)
                assertTrue(runCatching { store.saveApiKey(invalidId, "secret") }.isFailure)
                assertTrue(runCatching { store.clearApiKey(invalidId) }.isFailure)
            }
    }

    @Test
    fun rejectsBlankApiKeys() {
        assertTrue(runCatching { store.saveApiKey(OPENAI, "  ") }.isFailure)
        assertNull(store.getApiKey(OPENAI))
    }

    @Test
    fun tamperedCiphertextFailsExplicitly() {
        store.saveApiKey(OPENAI, "original-secret")
        val stored = preferences.getString(preferenceKey(OPENAI), null)!!
        val replacement = if (stored[4] == 'A') "B" else "A"
        preferences.edit().putString(preferenceKey(OPENAI), stored.replaceRange(4, 5, replacement)).commit()

        assertTrue(runCatching { store.getApiKey(OPENAI) }.isFailure)
    }

    @Test
    fun missingKeystoreKeyDoesNotRegenerateDuringRead() {
        store.saveApiKey(OPENAI, "original-secret")
        val keyStore = loadKeyStore()
        keyStore.deleteEntry(keyAlias(OPENAI))

        assertTrue(runCatching { store.getApiKey(OPENAI) }.exceptionOrNull() is GeneralSecurityException)
        assertFalse(keyStore.containsAlias(keyAlias(OPENAI)))
        assertTrue(preferences.contains(preferenceKey(OPENAI)))
    }

    private fun loadKeyStore(): KeyStore =
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun preferenceKey(providerId: String) = "provider_api_key:$providerId"
    private fun generationPreferenceKey(providerId: String) = "provider_credential_generation:$providerId"
    private fun keyAlias(providerId: String) = "irminsul_assistant_api_key_aes_gcm_v1_$providerId"

    private companion object {
        const val PREFERENCES_NAME = "irminsul_assistant_provider_credentials"
        const val OPENAI = "openai"
        const val ALTERNATE = "alternate"
        val PROVIDER_IDS = listOf(OPENAI, ALTERNATE)
    }
}
