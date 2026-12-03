package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.irminsul.codex.domain.analysis.AccountIntelligenceEngine
import com.irminsul.codex.domain.model.AccountExport
import com.irminsul.codex.domain.model.AccountIntelligenceOverview
import com.irminsul.codex.domain.model.AccountSnapshot
import com.irminsul.codex.domain.model.CharacterDevelopmentGoal
import com.irminsul.codex.domain.repository.AccountRepository
import com.irminsul.codex.domain.repository.AccountSnapshotStore
import com.irminsul.codex.domain.repository.CredentialStore
import com.irminsul.codex.domain.repository.AccountSettingsStore
import com.irminsul.codex.domain.repository.AccountDocumentStore
import com.irminsul.codex.domain.model.AccountProfileSummary
import com.irminsul.codex.domain.model.AccountDailyNote
import com.irminsul.codex.data.repository.HoYoLabPrivateDataCoordinator
import com.irminsul.codex.domain.model.CachedAccountChannel
import com.irminsul.codex.domain.model.RetrievalChannelState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SavedAccountSession(val uid: String?, val cookie: String?)

data class AccountExportUiState(
    val isExporting: Boolean = false,
    val progress: String? = null,
    val errorMessage: String? = null,
    val snapshot: AccountSnapshot? = null,
    val pendingExport: AccountExport? = null,
    val isAnalyzingIntelligence: Boolean = false,
    val isRestoringSnapshot: Boolean = false,
    val intelligenceOverview: AccountIntelligenceOverview? = null,
    val intelligenceErrorMessage: String? = null,
    val dailyNoteChannel: RetrievalChannelState<AccountDailyNote> = RetrievalChannelState(),
    val accountProfileChannel: RetrievalChannelState<AccountProfileSummary> = RetrievalChannelState(),
    val isRefreshingPrivateData: Boolean = false,
    val privateDataErrorMessage: String? = null
)

/**
 * Owns account-export work, local snapshot persistence, and deterministic account
 * intelligence state observed by the UI. Compose owns only SAF URI selection; document
 * stream writing is delegated here to the export boundary.
 */
class AccountViewModel(
    private val repository: AccountRepository,
    private val snapshotStore: AccountSnapshotStore,
    private val cpuDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val analyzeIntelligence: (AccountSnapshot, CharacterDevelopmentGoal) -> AccountIntelligenceOverview =
        AccountIntelligenceEngine::analyze,
    private val credentialStore: CredentialStore? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val privateDataCoordinator: HoYoLabPrivateDataCoordinator? = null,
    private val accountSettingsStore: AccountSettingsStore? = null,
    private val accountDocumentStore: AccountDocumentStore? = null
) : ViewModel() {
    // The session secret is deliberately private and never published through StateFlow.
    private var sessionCookie: String? = null
    private var activeSessionUid: String? = null
    private var sessionGeneration: Long = 0L
    private var restoreJob: Job? = null
    private var retrievalJob: Job? = null
    private var privateDataJob: Job? = null
    private var privateDataRefreshGeneration: Long = 0L

    /**
     * Starts a new account generation when identity changes. Cancellation is immediate;
     * generation checks also reject late completions from non-cooperative dependencies.
     */
    private fun activateSession(uid: String): Long {
        if (activeSessionUid != uid) {
            invalidateSession()
            activeSessionUid = uid
        }
        return sessionGeneration
    }

    private fun isCurrentSession(uid: String, generation: Long): Boolean =
        activeSessionUid == uid && sessionGeneration == generation

    private fun invalidateSession() {
        sessionGeneration += 1
        restoreJob?.cancel()
        retrievalJob?.cancel()
        privateDataJob?.cancel()
        privateDataRefreshGeneration += 1
        restoreJob = null
        retrievalJob = null
        privateDataJob = null
        activeSessionUid = null
        sessionCookie = null
        _uiState.value = AccountExportUiState()
    }

    suspend fun loadSavedUid(): Result<String?> = withContext(ioDispatcher) {
        try {
            Result.success(accountSettingsStore?.getUid())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    suspend fun saveUid(uid: String): Result<Unit> = withContext(ioDispatcher) {
        try {
            val store = accountSettingsStore ?: error("Account settings storage is not configured.")
            store.saveUid(uid.trim())
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    suspend fun clearSavedUid(): Result<Unit> = withContext(ioDispatcher) {
        try {
            accountSettingsStore?.clearUid()
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    suspend fun detectGenshinUid(cookie: String): Result<String> = withContext(ioDispatcher) {
        try {
            repository.detectGenshinUid(cookie.trim())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    /** Loads the selected account and credential as one ViewModel-owned startup operation. */
    suspend fun loadSavedAccountSession(): Result<SavedAccountSession> = withContext(ioDispatcher) {
        try {
            val uid = accountSettingsStore?.getUid()?.trim()?.takeIf(String::isNotBlank)
            val cookie = (credentialStore ?: error("Credential storage is not configured."))
                .getCookie()?.takeIf(String::isNotBlank)
            sessionCookie = cookie
            Result.success(SavedAccountSession(uid, cookie))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    /** Persists account selection and credentials through their dedicated storage ports. */
    suspend fun saveAccountSession(uid: String, cookie: String): Result<Unit> = withContext(ioDispatcher) {
        val normalizedUid = uid.trim()
        val normalizedCookie = cookie.trim()
        if (normalizedUid.isBlank() || normalizedCookie.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("A UID and HoYoLAB cookie are required."))
        }
        try {
            val credentials = credentialStore ?: error("Credential storage is not configured.")
            val settings = accountSettingsStore ?: error("Account settings storage is not configured.")
            credentials.saveCookie(normalizedCookie)
            settings.saveUid(normalizedUid)
            sessionCookie = normalizedCookie
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    /** Resolves a newly authenticated UID, retaining the existing selection only as fallback. */
    suspend fun resolveGenshinUid(cookie: String, fallbackUid: String? = null): Result<String> {
        val detected = detectGenshinUid(cookie)
        detected.getOrNull()?.trim()?.takeIf(String::isNotBlank)?.let { return Result.success(it) }
        fallbackUid?.trim()?.takeIf(String::isNotBlank)?.let { return Result.success(it) }
        return Result.failure(detected.exceptionOrNull()
            ?: IllegalStateException("HoYoLAB did not return a valid Genshin UID."))
    }

    /** Invalidates account-scoped work, then clears both persisted session components. */
    suspend fun clearSavedAccountSession(): Result<Unit> {
        invalidateSession()
        return withContext(ioDispatcher) {
            try {
                val credentials = credentialStore ?: error("Credential storage is not configured.")
                val settings = accountSettingsStore ?: error("Account settings storage is not configured.")
                credentials.clearCookie()
                settings.clearUid()
                Result.success(Unit)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            }
        }
    }

    /** Writes a selected SAF document off the main thread; the UI only opens the URI. */
    suspend fun saveExportDocument(
        content: String,
        destinationUri: String
    ): Result<Int> = withContext(ioDispatcher) {
        try {
            val store = accountDocumentStore ?: error("Account document storage is not configured.")
            Result.success(store.write(content, destinationUri))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    suspend fun loadSavedCookie(): Result<String?> = withContext(ioDispatcher) {
        try {
            val store = credentialStore ?: error("Credential storage is not configured.")
            store.getCookie().also { sessionCookie = it }
                .let { Result.success(it) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    suspend fun saveCookie(cookie: String): Result<Unit> = withContext(ioDispatcher) {
        try {
            val store = credentialStore ?: error("Credential storage is not configured.")
            store.saveCookie(cookie)
            sessionCookie = cookie.takeIf { it.isNotBlank() }
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    suspend fun clearSavedCredentials(): Result<Unit> {
        // Invalidate first so an in-flight response cannot repopulate state during sign-out.
        invalidateSession()
        return withContext(ioDispatcher) {
            try {
                val store = credentialStore ?: error("Credential storage is not configured.")
                store.clearCookie()
                Result.success(Unit)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            }
        }
    }
    private val _uiState = MutableStateFlow(AccountExportUiState())
    val uiState: StateFlow<AccountExportUiState> = _uiState.asStateFlow()

    /**
     * Restores the latest locally saved snapshot for this UID and rebuilds its
     * deterministic overview without contacting HoYoLAB.
     */
    fun restoreLatestSnapshot(uid: String) {
        val normalizedUid = uid.trim()
        if (normalizedUid.isBlank()) return
        val generation = activateSession(normalizedUid)
        if (_uiState.value.snapshot?.identity?.uid == normalizedUid &&
            _uiState.value.intelligenceOverview != null
        ) return
        if (_uiState.value.isExporting || retrievalJob?.isActive == true) return
        if (restoreJob?.isActive == true) return

        restoreJob?.cancel()
        restoreJob = viewModelScope.launch {
            _uiState.update { state ->
                if (state.snapshot?.identity?.uid != normalizedUid) {
                    state.copy(
                        snapshot = null,
                        intelligenceOverview = null,
                        intelligenceErrorMessage = null,
                        pendingExport = null,
                        isRestoringSnapshot = true
                    )
                } else {
                    state.copy(isRestoringSnapshot = true)
                }
            }
            try {
                val cached = snapshotStore.getLatest(normalizedUid)
                if (!isCurrentSession(normalizedUid, generation)) return@launch
                if (cached != null && cached.snapshot.identity.uid == normalizedUid) {
                    _uiState.update {
                        if (isCurrentSession(normalizedUid, generation)) it.copy(
                            snapshot = cached.snapshot,
                            pendingExport = null,
                            errorMessage = null,
                            intelligenceErrorMessage = null
                        ) else it
                    }
                    analyzeSnapshot(cached.snapshot, normalizedUid, generation)
                } else {
                    if (cached != null) {
                        throw IllegalStateException("Saved snapshot UID does not match the signed-in account.")
                    }
                    _uiState.update {
                        if (isCurrentSession(normalizedUid, generation)) it.copy(
                            snapshot = null,
                            intelligenceOverview = null,
                            intelligenceErrorMessage = null
                        ) else it
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (isCurrentSession(normalizedUid, generation)) {
                    _uiState.update {
                        it.copy(
                            intelligenceErrorMessage = "Could not restore the saved account analysis: ${error.message ?: "local storage error"}"
                        )
                    }
                }
            } finally {
                if (isCurrentSession(normalizedUid, generation)) {
                    _uiState.update { it.copy(isRestoringSnapshot = false) }
                }
            }
        }
    }


    /**
     * Restores cached Daily Note/profile values, then refreshes both independent
     * channels. Every completion is scoped to the active account generation.
     */
    fun refreshPrivateData(uid: String, cookie: String) {
        val normalizedUid = uid.trim()
        val normalizedCookie = cookie.trim()
        if (normalizedUid.isBlank() || normalizedCookie.isBlank()) return
        val coordinator = privateDataCoordinator ?: run {
            _uiState.update { it.copy(privateDataErrorMessage = "Private HoYoLAB data is not configured.") }
            return
        }
        val generation = activateSession(normalizedUid)
        val requestGeneration = ++privateDataRefreshGeneration
        privateDataJob?.cancel()
        privateDataJob = viewModelScope.launch {
            _uiState.update {
                it.copy(isRefreshingPrivateData = true, privateDataErrorMessage = null)
            }
            try {
                val cached = coordinator.restore(normalizedUid)
                if (!isCurrentPrivateDataRequest(normalizedUid, generation, requestGeneration)) return@launch
                if (cached != null && cached.uid != normalizedUid) {
                    throw IllegalStateException("Saved private data UID does not match the active account.")
                }
                if (cached != null) {
                    _uiState.update { state ->
                        if (!isCurrentSession(normalizedUid, generation)) state else state.copy(
                            dailyNoteChannel = cached.dailyNote?.asStale("Showing saved Daily Note while refreshing.")
                                ?: cached.dailyNoteError?.let { RetrievalChannelState(status = RetrievalChannelState.Status.FAILED, message = it) }
                                ?: RetrievalChannelState(),
                            accountProfileChannel = when {
                                cached.accountProfile != null && cached.accountProfile.value.uid != normalizedUid ->
                                    RetrievalChannelState(
                                        status = RetrievalChannelState.Status.FAILED,
                                        message = "Saved profile UID does not match the active account."
                                    )
                                cached.accountProfile != null ->
                                    cached.accountProfile.asStale("Showing saved profile while refreshing.")
                                cached.accountProfileError != null ->
                                    RetrievalChannelState(status = RetrievalChannelState.Status.FAILED, message = cached.accountProfileError)
                                else -> RetrievalChannelState()
                            }
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (isCurrentSession(normalizedUid, generation)) {
                    _uiState.update { state -> state.copy(
                        dailyNoteChannel = RetrievalChannelState(status = RetrievalChannelState.Status.FAILED,
                            message = "Could not restore saved Daily Note: ${error.message ?: "local storage error"}"),
                        accountProfileChannel = RetrievalChannelState(status = RetrievalChannelState.Status.FAILED,
                            message = "Could not restore saved profile: ${error.message ?: "local storage error"}")
                    ) }
                }
            }

            if (!isCurrentSession(normalizedUid, generation)) return@launch
            _uiState.update { it.copy(
                dailyNoteChannel = it.dailyNoteChannel.loading(),
                accountProfileChannel = it.accountProfileChannel.loading()
            ) }
            try {
                val refreshed = coordinator.refresh(normalizedUid, normalizedCookie)
                if (!isCurrentSession(normalizedUid, generation)) return@launch
                _uiState.update { state ->
                    if (!isCurrentSession(normalizedUid, generation)) state else state.copy(
                        dailyNoteChannel = refreshed.dailyNote.result.fold(
                            onSuccess = { value -> state.dailyNoteChannel.success(value, refreshed.dailyNote.retrievedAt)
                                .copy(message = refreshed.dailyNote.persistenceError) },
                            onFailure = { error -> state.dailyNoteChannel.failure(
                                error.message ?: "Daily Note retrieval failed.", refreshed.dailyNote.retrievedAt) }
                        ),
                        accountProfileChannel = refreshed.accountProfile.result.fold(
                            onSuccess = { value -> state.accountProfileChannel.success(value, refreshed.accountProfile.retrievedAt)
                                .copy(message = refreshed.accountProfile.persistenceError) },
                            onFailure = { error -> state.accountProfileChannel.failure(
                                error.message ?: "HoYoLAB profile retrieval failed.", refreshed.accountProfile.retrievedAt) }
                        )
                    )
                }
                val state = _uiState.value
                val failures = buildList {
                    if (state.dailyNoteChannel.status == RetrievalChannelState.Status.FAILED ||
                        state.dailyNoteChannel.status == RetrievalChannelState.Status.STALE ||
                        state.dailyNoteChannel.message != null) add("Daily Note: ${state.dailyNoteChannel.message}")
                    if (state.accountProfileChannel.status == RetrievalChannelState.Status.FAILED ||
                        state.accountProfileChannel.status == RetrievalChannelState.Status.STALE ||
                        state.accountProfileChannel.message != null) add("Profile: ${state.accountProfileChannel.message}")
                }
                _uiState.update { if (isCurrentSession(normalizedUid, generation))
                    it.copy(privateDataErrorMessage = failures.joinToString("\\n").takeIf(String::isNotBlank)) else it }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (isCurrentSession(normalizedUid, generation)) {
                    _uiState.update { it.copy(privateDataErrorMessage = error.message ?: "Private HoYoLAB data refresh failed.") }
                }
            } finally {
                if (isCurrentSession(normalizedUid, generation)) {
                    _uiState.update { it.copy(isRefreshingPrivateData = false) }
                }
            }
        }
    }

    private fun isCurrentPrivateDataRequest(uid: String, session: Long, request: Long): Boolean =
        isCurrentSession(uid, session) && privateDataRefreshGeneration == request

    private fun <T> CachedAccountChannel<T>.asStale(message: String) = RetrievalChannelState(
        value = value,
        status = RetrievalChannelState.Status.STALE,
        retrievedAt = retrievedAt,
        lastSuccessfulRetrievedAt = retrievedAt,
        message = message
    )

    fun exportAccount(uid: String, cookie: String) {
        startRetrieval(uid, cookie, prepareJsonExport = true)
    }

    /**
     * Retrieves and analyzes the account without opening the optional JSON-save flow.
     * Account intelligence is a first-class in-app action, independent of export.
     */
    fun analyzeAccount(uid: String, cookie: String) {
        startRetrieval(uid, cookie, prepareJsonExport = false)
    }

    private fun startRetrieval(uid: String, cookie: String, prepareJsonExport: Boolean) {
        val normalizedUid = uid.trim()
        val normalizedCookie = cookie.trim()
        if (normalizedUid.isBlank() || normalizedCookie.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Sign in with HoYoLAB first.") }
            return
        }
        val generation = activateSession(normalizedUid)
        restoreJob?.cancel()
        retrievalJob?.cancel()
        retrievalJob = viewModelScope.launch {
            if (_uiState.value.snapshot?.identity?.uid != normalizedUid) {
                restoreCachedSnapshot(normalizedUid, generation)
            }
            if (isCurrentSession(normalizedUid, generation)) {
                retrieveAccount(normalizedUid, normalizedCookie, prepareJsonExport, generation)
            }
        }
    }

    private suspend fun restoreCachedSnapshot(uid: String, generation: Long) {
        _uiState.update { it.copy(isRestoringSnapshot = true) }
        try {
            val cached = snapshotStore.getLatest(uid)
            if (!isCurrentSession(uid, generation)) return
            if (cached != null && cached.snapshot.identity.uid == uid) {
                _uiState.update { if (isCurrentSession(uid, generation)) it.copy(snapshot = cached.snapshot) else it }
                analyzeSnapshot(cached.snapshot, uid, generation)
            } else if (cached != null) {
                throw IllegalStateException("Saved snapshot UID does not match the signed-in account.")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (isCurrentSession(uid, generation)) {
                _uiState.update { it.copy(intelligenceErrorMessage = "Could not restore the saved account analysis: ${error.message ?: "local storage error"}") }
            }
        } finally {
            if (isCurrentSession(uid, generation)) _uiState.update { it.copy(isRestoringSnapshot = false) }
        }
    }

    private suspend fun retrieveAccount(
        uid: String,
        cookie: String,
        prepareJsonExport: Boolean,
        generation: Long
    ) {
        if (!isCurrentSession(uid, generation)) return
        _uiState.update {
            it.copy(
                isExporting = true,
                progress = if (prepareJsonExport) "Starting extraction..." else "Retrieving account for analysis...",
                errorMessage = null,
                pendingExport = null,
                intelligenceErrorMessage = null,
                isAnalyzingIntelligence = false,
            )
        }

        try {
            val result = repository.fetchAccountExport(uid, cookie) { message ->
                if (isCurrentSession(uid, generation)) {
                    _uiState.update { state -> state.copy(progress = message) }
                }
            }
            if (!isCurrentSession(uid, generation)) return
            result.fold(
                onSuccess = { export ->
                    if (!isCurrentSession(uid, generation)) return@fold
                    if (export.snapshot.identity.uid != uid) {
                        throw IllegalStateException("Retrieved account UID does not match the active session.")
                    }
                    var persistenceError: String? = null
                    try {
                        if (!isCurrentSession(uid, generation)) return@fold
                        snapshotStore.save(export)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        persistenceError = "Account retrieved, but local saving failed: ${error.message ?: "unknown storage error"}"
                    }
                    if (!isCurrentSession(uid, generation)) return@fold
                    _uiState.update {
                        it.copy(
                            isExporting = false,
                            progress = null,
                            errorMessage = persistenceError,
                            snapshot = export.snapshot,
                            pendingExport = if (prepareJsonExport) export else null
                        )
                    }
                    analyzeSnapshot(export.snapshot, uid, generation)
                },
                onFailure = { error ->
                    if (error is CancellationException) throw error
                    if (isCurrentSession(uid, generation)) {
                        _uiState.update {
                            it.copy(
                                isExporting = false,
                                progress = null,
                                errorMessage = error.message ?: "Account retrieval failed.",
                            )
                        }
                    }
                }
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (isCurrentSession(uid, generation)) {
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        progress = null,
                        errorMessage = error.message ?: "Account retrieval failed.",
                    )
                }
            }
        } finally {
            if (isCurrentSession(uid, generation)) {
                _uiState.update { it.copy(isExporting = false, progress = null) }
            }
        }
    }

    private suspend fun analyzeSnapshot(snapshot: AccountSnapshot, uid: String, generation: Long) {
        if (!isCurrentSession(uid, generation)) return
        _uiState.update {
            it.copy(
                isAnalyzingIntelligence = true,
                intelligenceOverview = null,
                intelligenceErrorMessage = null
            )
        }
        try {
            val overview = withContext(cpuDispatcher) {
                analyzeIntelligence(snapshot, CharacterDevelopmentGoal.BALANCED_DEVELOPMENT)
            }
            if (isCurrentSession(uid, generation)) _uiState.update {
                it.copy(
                    isAnalyzingIntelligence = false,
                    intelligenceOverview = overview,
                    intelligenceErrorMessage = null
                )
            }
        } catch (cancelled: CancellationException) {
            if (isCurrentSession(uid, generation)) _uiState.update { it.copy(isAnalyzingIntelligence = false) }
            throw cancelled
        } catch (error: Exception) {
            if (isCurrentSession(uid, generation)) _uiState.update {
                it.copy(
                    isAnalyzingIntelligence = false,
                    intelligenceOverview = null,
                    intelligenceErrorMessage = error.message ?: "Account analysis failed."
                )
            }
        }
    }

    fun acknowledgeExport() {
        _uiState.update { it.copy(pendingExport = null) }
    }

    class Factory(
        private val repository: AccountRepository,
        private val snapshotStore: AccountSnapshotStore,
        private val cpuDispatcher: CoroutineDispatcher = Dispatchers.Default,
        private val analyzeIntelligence: (AccountSnapshot, CharacterDevelopmentGoal) -> AccountIntelligenceOverview =
            AccountIntelligenceEngine::analyze,
        private val credentialStore: CredentialStore? = null,
        private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        private val privateDataCoordinator: HoYoLabPrivateDataCoordinator? = null,
        private val accountSettingsStore: AccountSettingsStore? = null,
        private val accountDocumentStore: AccountDocumentStore? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(AccountViewModel::class.java)) {
                return AccountViewModel(repository, snapshotStore, cpuDispatcher, analyzeIntelligence, credentialStore, ioDispatcher, privateDataCoordinator, accountSettingsStore, accountDocumentStore) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}
