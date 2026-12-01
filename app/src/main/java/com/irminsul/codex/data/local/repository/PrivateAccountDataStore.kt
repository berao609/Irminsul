package com.irminsul.codex.data.local.repository

import com.irminsul.codex.domain.model.AccountProfileSummary
import com.irminsul.codex.domain.model.AccountDailyNote
import com.irminsul.codex.domain.model.PrivateAccountDataCache
import com.irminsul.codex.domain.model.CachedAccountChannel
import java.time.Instant

/**
 * Stores app-private HoYoLAB presentation data separately from portable account JSON.
 * Authentication cookies are not accepted or persisted by this contract.
 */
interface PrivateAccountDataStore {
    suspend fun get(uid: String): PrivateAccountDataCache?
    suspend fun saveDailyNote(uid: String, value: AccountDailyNote, retrievedAt: Instant)
    suspend fun saveAccountProfile(uid: String, value: AccountProfileSummary, retrievedAt: Instant)
}
