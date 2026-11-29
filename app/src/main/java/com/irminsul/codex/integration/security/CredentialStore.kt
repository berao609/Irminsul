package com.irminsul.codex.integration.security

/**
 * Synchronous credential persistence contract.
 *
 * Implementations may perform disk and Android Keystore I/O. Call every method
 * from Dispatchers.IO; never expose the stored secret through observable UI state.
 */
interface CredentialStore {
    fun getCookie(): String?
    fun saveCookie(cookie: String)
    fun clearCookie()
}
