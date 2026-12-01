package com.irminsul.codex.integration.assistant

import android.content.Context
import com.irminsul.codex.domain.assistant.AssistantProviderConfiguration

/** Non-secret provider settings and versioned consent. Call from Dispatchers.IO. */
class AssistantProviderSettingsStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun loadConfiguration(): AssistantProviderConfiguration? {
        val endpoint = preferences.getString(KEY_ENDPOINT, null) ?: return null
        val model = preferences.getString(KEY_MODEL, null) ?: return null
        return AssistantProviderConfiguration(
            providerId = preferences.getString(KEY_PROVIDER_ID, AssistantProviderConfiguration.PROVIDER_ID)
                ?: AssistantProviderConfiguration.PROVIDER_ID,
            endpoint = endpoint,
            model = model
        )
    }

    fun saveConfiguration(configuration: AssistantProviderConfiguration) {
        require(configuration.validationError() == null) { "Provider configuration is invalid." }
        check(preferences.edit()
            .putString(KEY_PROVIDER_ID, configuration.providerId)
            .putString(KEY_ENDPOINT, configuration.endpoint.trim().trimEnd('/'))
            .putString(KEY_MODEL, configuration.model.trim())
            .commit()) { "Could not save assistant provider configuration." }
    }

    fun hasCurrentConsent(configuration: AssistantProviderConfiguration): Boolean =
        preferences.getInt(KEY_CONSENT_VERSION, 0) == CONSENT_VERSION &&
            preferences.getString(KEY_CONSENT_FINGERPRINT, null) == configuration.consentFingerprint()

    fun grantConsent(configuration: AssistantProviderConfiguration) {
        require(configuration.validationError() == null) { "Cannot consent to an invalid provider configuration." }
        check(preferences.edit()
            .putInt(KEY_CONSENT_VERSION, CONSENT_VERSION)
            .putString(KEY_CONSENT_FINGERPRINT, configuration.consentFingerprint())
            .putLong(KEY_CONSENT_ACCEPTED_AT, System.currentTimeMillis())
            .commit()) { "Could not save assistant provider consent." }
    }

    fun revokeConsent() {
        check(preferences.edit()
            .remove(KEY_CONSENT_VERSION)
            .remove(KEY_CONSENT_FINGERPRINT)
            .remove(KEY_CONSENT_ACCEPTED_AT)
            .commit()) { "Could not revoke assistant provider consent." }
    }

    private companion object {
        const val PREFERENCES_NAME = "irminsul_assistant_provider_settings"
        const val KEY_PROVIDER_ID = "provider_id"
        const val KEY_ENDPOINT = "endpoint"
        const val KEY_MODEL = "model"
        const val KEY_CONSENT_VERSION = "consent_version"
        const val KEY_CONSENT_FINGERPRINT = "consent_fingerprint"
        const val KEY_CONSENT_ACCEPTED_AT = "consent_accepted_at"
        const val CONSENT_VERSION = 1
    }
}
