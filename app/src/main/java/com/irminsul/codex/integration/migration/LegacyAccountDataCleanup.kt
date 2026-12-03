package com.irminsul.codex.integration.migration

import android.content.Context
import java.security.KeyStore

/**
 * Removes the previous account-product data from this app installation once.
 *
 * Assistant provider preferences, encrypted provider credentials, and their
 * Android Keystore aliases are intentionally preserved.
 */
class LegacyAccountDataCleanup(context: Context) {
    private val appContext = context.applicationContext

    fun runIfNeeded() = synchronized(LOCK) {
        val flags = appContext.getSharedPreferences(FLAGS_PREFERENCES, Context.MODE_PRIVATE)
        if (flags.getBoolean(CLEANUP_COMPLETE_KEY, false)) return@synchronized

        clearPreferences(LEGACY_APP_PREFERENCES)
        clearPreferences(LEGACY_ACCOUNT_CREDENTIAL_PREFERENCES)
        appContext.deleteDatabase(LEGACY_DATABASE_NAME)

        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        if (keyStore.containsAlias(LEGACY_ACCOUNT_CREDENTIAL_KEY_ALIAS)) {
            keyStore.deleteEntry(LEGACY_ACCOUNT_CREDENTIAL_KEY_ALIAS)
        }

        check(flags.edit().putBoolean(CLEANUP_COMPLETE_KEY, true).commit()) {
            "Could not record completion of the legacy data cleanup."
        }
    }

    private fun clearPreferences(name: String) {
        val preferences = appContext.getSharedPreferences(name, Context.MODE_PRIVATE)
        check(preferences.edit().clear().commit()) {
            "Could not clear legacy application preferences."
        }
        appContext.deleteSharedPreferences(name)
    }

    private companion object {
        val LOCK = Any()
        const val FLAGS_PREFERENCES = "irminsul_migration_flags"
        const val CLEANUP_COMPLETE_KEY = "legacy_game_data_removed_v1"
        const val LEGACY_APP_PREFERENCES = "irminsul_prefs"
        const val LEGACY_ACCOUNT_CREDENTIAL_PREFERENCES = "irminsul_hoyolab_credentials"
        const val LEGACY_DATABASE_NAME = "irminsul_codex.db"
        const val LEGACY_ACCOUNT_CREDENTIAL_KEY_ALIAS = "irminsul_hoyolab_cookie_aes_gcm_v1"
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
    }
}
