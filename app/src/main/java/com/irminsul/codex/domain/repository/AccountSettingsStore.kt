package com.irminsul.codex.domain.repository

/**
 * Persists non-secret account selection settings.
 * Credentials remain owned by CredentialStore.
 */
interface AccountSettingsStore {
    suspend fun getUid(): String?
    suspend fun saveUid(uid: String)
    suspend fun clearUid()
}
