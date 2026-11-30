package com.irminsul.codex.data.local.repository

import android.content.SharedPreferences
import com.irminsul.codex.domain.repository.ThemeSettingsStore

class SharedPreferencesThemeSettingsStore(
    private val preferences: SharedPreferences
) : ThemeSettingsStore {
    override suspend fun getThemeMode(): String? =
        preferences.getString(KEY_THEME_MODE, DEFAULT_THEME_MODE)

    override suspend fun saveThemeMode(value: String) {
        preferences.edit().putString(KEY_THEME_MODE, value).apply()
    }

    private companion object {
        const val KEY_THEME_MODE = "theme_mode"
        const val DEFAULT_THEME_MODE = "system"
    }
}
