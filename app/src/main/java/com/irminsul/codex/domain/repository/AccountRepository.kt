package com.irminsul.codex.domain.repository

import com.irminsul.codex.domain.model.AccountExport

/**
 * Domain boundary for retrieving a normalized account snapshot.
 *
 * The credential parameter is transitional: the existing application currently owns
 * credential collection and storage in the presentation layer. A dedicated credential
 * provider can replace it in a later architecture increment without changing consumers.
 */
interface AccountRepository {
    /** Resolves the Genshin role UID associated with a HoYoLAB session. */
    suspend fun detectGenshinUid(cookie: String): Result<String> =
        Result.failure(UnsupportedOperationException("HoYoLAB UID detection is not configured."))

    suspend fun fetchAccountExport(
        uid: String,
        cookie: String,
        onProgress: (String) -> Unit = {}
    ): Result<AccountExport>
}
