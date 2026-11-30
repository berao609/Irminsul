package com.irminsul.codex.domain.repository

/** Persists the user's global appearance preference without exposing platform storage. */
interface ThemeSettingsStore {
    suspend fun getThemeMode(): String?
    suspend fun saveThemeMode(value: String)
}
