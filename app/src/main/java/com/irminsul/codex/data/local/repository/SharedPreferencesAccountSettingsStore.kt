package com.irminsul.codex.data.local.repository

import android.content.SharedPreferences
import com.irminsul.codex.domain.repository.AccountSettingsStore

/** Preserves the existing irminsul_prefs UID key while moving preference access out of UI. */
class SharedPreferencesAccountSettingsStore(
    private val preferences: SharedPreferences
) : AccountSettingsStore {
    override suspend fun getUid(): String? =
        preferences.getString(KEY_UID, null)?.trim()?.takeIf(String::isNotEmpty)

    override suspend fun saveUid(uid: String) {
        preferences.edit().putString(KEY_UID, uid.trim()).apply()
    }

    override suspend fun clearUid() {
        preferences.edit().remove(KEY_UID).apply()
    }

    private companion object {
        const val KEY_UID = "uid"
    }
}
