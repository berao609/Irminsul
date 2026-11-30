package com.irminsul.codex.data.repository

import com.irminsul.codex.api.AccountProfile
import com.irminsul.codex.api.DailyNote
import com.irminsul.codex.api.HoYoLabClient
import com.irminsul.codex.domain.model.AccountDailyNote
import com.irminsul.codex.domain.model.AccountProfileSummary
import com.irminsul.codex.data.local.repository.PrivateAccountDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.time.Instant

data class PrivateDataChannelFetch<T>(
    val result: Result<T>,
    val retrievedAt: Instant,
    val persistenceError: String? = null
)

data class PrivateAccountDataRefresh(
    val dailyNote: PrivateDataChannelFetch<AccountDailyNote>,
    val accountProfile: PrivateDataChannelFetch<AccountProfileSummary>
)

/**
 * Coordinates independent private HoYoLAB presentation-data requests.
 *
 * Both requests share the caller's authenticated session but have separate results.
 * A failure in one request does not discard a successful sibling result.
 */
class HoYoLabPrivateDataCoordinator(
    private val fetchDailyNote: suspend (String, String) -> Result<DailyNote> = { uid, cookie ->
        HoYoLabClient.fetchDailyNote(uid, cookie)
    },
    private val fetchAccountProfile: suspend (String, String) -> Result<AccountProfile> = { uid, cookie ->
        HoYoLabClient.fetchAccountProfile(uid, cookie)
    },
    private val clock: () -> Instant = Instant::now,
    private val privateDataStore: PrivateAccountDataStore? = null
) {
    suspend fun restore(uid: String) = privateDataStore?.get(uid)

    suspend fun refresh(uid: String, cookie: String): PrivateAccountDataRefresh = coroutineScope {
        val dailyNoteDeferred = async { fetchSafely { fetchDailyNote(uid, cookie) } }
        val profileDeferred = async { fetchSafely { fetchAccountProfile(uid, cookie) } }
        val dailyNote = persistDailyNote(uid, mapDailyNote(dailyNoteDeferred.await()))
        val accountProfile = persistAccountProfile(uid, mapAccountProfile(uid, profileDeferred.await()))
        PrivateAccountDataRefresh(dailyNote = dailyNote, accountProfile = accountProfile)
    }



    private fun mapDailyNote(
        fetched: PrivateDataChannelFetch<DailyNote>
    ): PrivateDataChannelFetch<AccountDailyNote> = PrivateDataChannelFetch(
        result = fetched.result.map { value ->
            AccountDailyNote(
                currentResin = value.currentResin,
                maxResin = value.maxResin,
                resinRecoveryTime = value.resinRecoveryTime,
                finishedTaskNum = value.finishedTaskNum,
                totalTaskNum = value.totalTaskNum,
                isExtraTaskRewardReceived = value.isExtraTaskRewardReceived,
                remainResinDiscountNum = value.remainResinDiscountNum,
                resinDiscountNumLimit = value.resinDiscountNumLimit,
                currentHomeCoin = value.currentHomeCoin,
                maxHomeCoin = value.maxHomeCoin,
                currentExpeditionNum = value.currentExpeditionNum,
                maxExpeditionNum = value.maxExpeditionNum,
                transformerObtained = value.transformerObtained,
                transformerRecoveryTimeSeconds = value.transformerRecoveryTimeSeconds,
                transformerReached = value.transformerReached
            )
        },
        retrievedAt = fetched.retrievedAt,
        persistenceError = fetched.persistenceError
    )

    private fun mapAccountProfile(
        requestedUid: String,
        fetched: PrivateDataChannelFetch<AccountProfile>
    ): PrivateDataChannelFetch<AccountProfileSummary> {
        val validated = validateProfileUid(requestedUid, fetched)
        return PrivateDataChannelFetch(
            result = validated.result.map { value ->
                AccountProfileSummary(
                    nickname = value.nickname,
                    uid = value.uid,
                    serverName = value.serverName,
                    avatarUrl = value.avatarUrl
                )
            },
            retrievedAt = validated.retrievedAt,
            persistenceError = validated.persistenceError
        )
    }

    private fun validateProfileUid(
        requestedUid: String,
        fetched: PrivateDataChannelFetch<AccountProfileSummary>
    ): PrivateDataChannelFetch<AccountProfileSummary> {
        val profile = fetched.result.getOrNull() ?: return fetched
        return if (profile.uid == requestedUid) fetched else fetched.copy(
            result = Result.failure(IllegalStateException("Retrieved HoYoLAB profile UID does not match the active account."))
        )
    }

    private suspend fun persistDailyNote(
        uid: String,
        fetched: PrivateDataChannelFetch<AccountDailyNote>
    ): PrivateDataChannelFetch<AccountDailyNote> {
        val value = fetched.result.getOrNull() ?: return fetched
        val store = privateDataStore ?: return fetched
        return try {
            store.saveDailyNote(uid, value, fetched.retrievedAt)
            fetched
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            fetched.copy(persistenceError = error.message ?: "Private Daily Note cache could not be saved.")
        }
    }

    private suspend fun persistAccountProfile(
        uid: String,
        fetched: PrivateDataChannelFetch<AccountProfile>
    ): PrivateDataChannelFetch<AccountProfile> {
        val value = fetched.result.getOrNull() ?: return fetched
        val store = privateDataStore ?: return fetched
        return try {
            store.saveAccountProfile(uid, value, fetched.retrievedAt)
            fetched
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            fetched.copy(persistenceError = error.message ?: "Private profile cache could not be saved.")
        }
    }

    private suspend fun <T> fetchSafely(
        fetch: suspend () -> Result<T>
    ): PrivateDataChannelFetch<T> {
        val result = try {
            fetch()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
        result.exceptionOrNull()?.let { error ->
            if (error is CancellationException) throw error
        }
        return PrivateDataChannelFetch(result, clock())
    }
}
