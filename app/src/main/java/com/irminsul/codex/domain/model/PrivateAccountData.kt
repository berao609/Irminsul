package com.irminsul.codex.domain.model

import java.time.Instant

/** Provider-independent Daily Note values exposed to account presentation. */
data class AccountDailyNote(
    val currentResin: Int?,
    val maxResin: Int?,
    val resinRecoveryTime: Long?,
    val finishedTaskNum: Int?,
    val totalTaskNum: Int?,
    val isExtraTaskRewardReceived: Boolean?,
    val remainResinDiscountNum: Int?,
    val resinDiscountNumLimit: Int?,
    val currentHomeCoin: Int?,
    val maxHomeCoin: Int?,
    val currentExpeditionNum: Int?,
    val maxExpeditionNum: Int?,
    val transformerObtained: Boolean?,
    val transformerRecoveryTimeSeconds: Long?,
    val transformerReached: Boolean?
)

/** Provider-independent HoYoLAB account profile values exposed to presentation. */
data class AccountProfileSummary(
    val nickname: String?,
    val uid: String,
    val serverName: String?,
    val avatarUrl: String?
)

/** Last-known-good cache metadata for a private account-data channel. */
data class CachedAccountChannel<T>(
    val value: T,
    val retrievedAt: Instant
)

data class PrivateAccountDataCache(
    val uid: String,
    val dailyNote: CachedAccountChannel<AccountDailyNote>?,
    val accountProfile: CachedAccountChannel<AccountProfileSummary>?,
    val dailyNoteError: String? = null,
    val accountProfileError: String? = null
)
