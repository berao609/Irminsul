package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModelStore
import com.irminsul.codex.data.mapper.AccountExportMapper
import com.irminsul.codex.api.AccountProfile
import com.irminsul.codex.api.DailyNote
import com.irminsul.codex.data.local.repository.PrivateAccountDataStore
import com.irminsul.codex.data.repository.HoYoLabPrivateDataCoordinator
import com.irminsul.codex.domain.model.AccountDailyNote
import com.irminsul.codex.domain.model.AccountProfileSummary
import com.irminsul.codex.domain.model.CachedAccountChannel
import com.irminsul.codex.domain.model.PrivateAccountDataCache
import java.time.Instant
import com.irminsul.codex.domain.model.AccountExport
import com.irminsul.codex.domain.model.AccountSnapshot
import com.irminsul.codex.domain.analysis.AccountIntelligenceEngine
import com.irminsul.codex.domain.model.CharacterDevelopmentGoal
import com.irminsul.codex.domain.repository.AccountRepository
import com.irminsul.codex.domain.repository.AccountSnapshotStore
import com.irminsul.codex.domain.repository.CredentialStore
import com.irminsul.codex.domain.repository.AccountSettingsStore
import com.irminsul.codex.domain.repository.AccountDocumentStore
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AccountViewModelTest {
    private class NoOpSnapshotStore(private val latest: AccountExport? = null) : AccountSnapshotStore {
        override suspend fun save(export: AccountExport) = Unit
        override suspend fun getLatest(uid: String): AccountExport? = latest
        override suspend fun getHistory(uid: String, server: String): List<AccountExport> = emptyList()
    }

    private val rawJson = """
        {
          "export_format_version": 1,
          "exported_at": "2026-11-25T08:00:00Z",
          "uid": "800000001",
          "server": "os_asia",
          "export_status": {
            "overall_status": "complete",
            "sections": {}
          }
        }
    """.trimIndent()

    @Test
    fun publishesNormalizedSnapshotAndOriginalJsonAfterSuccess() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val store = ViewModelStore()
        try {
            val export = AccountExport(
                snapshot = AccountExportMapper.map(JSONObject(rawJson)),
                rawJson = rawJson
            )
            val repository = object : AccountRepository {
                override suspend fun fetchAccountExport(
                    uid: String,
                    cookie: String,
                    onProgress: (String) -> Unit
                ): Result<AccountExport> {
                    assertEquals("800000001", uid)
                    assertEquals("test-cookie", cookie)
                    onProgress("Fetching account data")
                    return Result.success(export)
                }
            }
            val viewModel = AccountViewModel(repository, NoOpSnapshotStore(), UnconfinedTestDispatcher())
            store.put("account", viewModel)

            viewModel.exportAccount("800000001", "test-cookie")

            val state = viewModel.uiState.value
            assertFalse(state.isExporting)
            assertNull(state.progress)
            assertNull(state.errorMessage)
            assertEquals("800000001", state.snapshot?.identity?.uid)
            assertEquals(rawJson, state.pendingExport?.rawJson)
            assertFalse(state.isAnalyzingIntelligence)
            assertNotNull(state.intelligenceOverview)
            assertEquals(
                CharacterDevelopmentGoal.BALANCED_DEVELOPMENT,
                state.intelligenceOverview?.selectedGoal
            )
            assertTrue(state.intelligenceOverview?.hasUnverifiedSources == true)

            viewModel.acknowledgeExport()
            assertNull(viewModel.uiState.value.pendingExport)
            assertNotNull(viewModel.uiState.value.snapshot)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun analyzeAccountPublishesIntelligenceWithoutPreparingJsonExport() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val store = ViewModelStore()
        try {
            val export = AccountExport(
                snapshot = AccountExportMapper.map(JSONObject(rawJson)),
                rawJson = rawJson
            )
            val repository = object : AccountRepository {
                override suspend fun fetchAccountExport(
                    uid: String,
                    cookie: String,
                    onProgress: (String) -> Unit
                ): Result<AccountExport> = Result.success(export)
            }
            val viewModel = AccountViewModel(repository, NoOpSnapshotStore(), UnconfinedTestDispatcher())
            store.put("account", viewModel)

            viewModel.analyzeAccount("800000001", "test-cookie")

            val state = viewModel.uiState.value
            assertFalse(state.isExporting)
            assertNotNull(state.snapshot)
            assertNotNull(state.intelligenceOverview)
            assertNull("Analysis must not trigger the optional JSON-save flow.", state.pendingExport)
            assertNull(state.intelligenceErrorMessage)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun restoresLatestSnapshotWithoutCallingNetworkRepository() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val store = ViewModelStore()
        try {
            val export = AccountExport(
                snapshot = AccountExportMapper.map(JSONObject(rawJson)),
                rawJson = rawJson
            )
            val repository = object : AccountRepository {
                override suspend fun fetchAccountExport(
                    uid: String,
                    cookie: String,
                    onProgress: (String) -> Unit
                ): Result<AccountExport> {
                    fail("Restoring a cached snapshot must not call the network repository.")
                    return Result.failure(IllegalStateException("unexpected network call"))
                }
            }
            val viewModel = AccountViewModel(repository, NoOpSnapshotStore(export), UnconfinedTestDispatcher())
            store.put("account", viewModel)

            viewModel.restoreLatestSnapshot("800000001")

            val state = viewModel.uiState.value
            assertFalse(state.isRestoringSnapshot)
            assertFalse(state.isExporting)
            assertEquals("800000001", state.snapshot?.identity?.uid)
            assertNotNull(state.intelligenceOverview)
            assertNull(state.pendingExport)
            assertNull(state.intelligenceErrorMessage)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun failedRefreshKeepsPreviouslyRestoredSnapshotAndOverview() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val store = ViewModelStore()
        try {
            val export = AccountExport(
                snapshot = AccountExportMapper.map(JSONObject(rawJson)),
                rawJson = rawJson
            )
            val repository = object : AccountRepository {
                override suspend fun fetchAccountExport(
                    uid: String,
                    cookie: String,
                    onProgress: (String) -> Unit
                ): Result<AccountExport> = Result.failure(IllegalStateException("network unavailable"))
            }
            val viewModel = AccountViewModel(repository, NoOpSnapshotStore(export), UnconfinedTestDispatcher())
            store.put("account", viewModel)

            viewModel.restoreLatestSnapshot("800000001")
            val restoredSnapshot = viewModel.uiState.value.snapshot
            val restoredOverview = viewModel.uiState.value.intelligenceOverview
            assertNotNull(restoredSnapshot)
            assertNotNull(restoredOverview)

            viewModel.analyzeAccount("800000001", "test-cookie")

            assertSame(restoredSnapshot, viewModel.uiState.value.snapshot)
            assertSame(restoredOverview, viewModel.uiState.value.intelligenceOverview)
            assertEquals("network unavailable", viewModel.uiState.value.errorMessage)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun exposesRepositoryFailureWithoutCreatingSnapshot() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val store = ViewModelStore()
        try {
            val repository = object : AccountRepository {
                override suspend fun fetchAccountExport(
                    uid: String,
                    cookie: String,
                    onProgress: (String) -> Unit
                ): Result<AccountExport> = Result.failure(IllegalStateException("network unavailable"))
            }
            val viewModel = AccountViewModel(repository, NoOpSnapshotStore(), UnconfinedTestDispatcher())
            store.put("account", viewModel)

            viewModel.exportAccount("800000001", "test-cookie")

            assertFalse(viewModel.uiState.value.isExporting)
            assertEquals("network unavailable", viewModel.uiState.value.errorMessage)
            assertNull(viewModel.uiState.value.snapshot)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun rejectsBlankCredentialsBeforeCallingRepository() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val store = ViewModelStore()
        try {
            var repositoryCalled = false
            val repository = object : AccountRepository {
                override suspend fun fetchAccountExport(
                    uid: String,
                    cookie: String,
                    onProgress: (String) -> Unit
                ): Result<AccountExport> {
                    repositoryCalled = true
                    return Result.failure(IllegalStateException("should not be called"))
                }
            }
            val viewModel = AccountViewModel(repository, NoOpSnapshotStore(), UnconfinedTestDispatcher())
            store.put("account", viewModel)

            viewModel.exportAccount("", "")

            assertFalse(repositoryCalled)
            assertEquals("Sign in with HoYoLAB first.", viewModel.uiState.value.errorMessage)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }
    @Test
    fun persistsSuccessfulExportWithoutBlockingJsonSaveWhenStorageFails() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val store = ViewModelStore()
        try {
            val export = AccountExport(AccountExportMapper.map(JSONObject(rawJson)), rawJson)
            var savedExport: AccountExport? = null
            val snapshotStore = object : AccountSnapshotStore {
                override suspend fun save(export: AccountExport) {
                    savedExport = export
                    throw IllegalStateException("database unavailable")
                }
                override suspend fun getLatest(uid: String): AccountExport? = null
                override suspend fun getHistory(uid: String, server: String): List<AccountExport> = emptyList()
            }
            val repository = object : AccountRepository {
                override suspend fun fetchAccountExport(uid: String, cookie: String, onProgress: (String) -> Unit): Result<AccountExport> = Result.success(export)
            }
            val viewModel = AccountViewModel(repository, snapshotStore, UnconfinedTestDispatcher())
            store.put("account", viewModel)
            viewModel.exportAccount("800000001", "test-cookie")
            assertSame(export, savedExport)
            assertFalse(viewModel.uiState.value.isExporting)
            assertEquals("800000001", viewModel.uiState.value.snapshot?.identity?.uid)
            assertEquals(rawJson, viewModel.uiState.value.pendingExport?.rawJson)
            assertEquals("Account retrieved, but local saving failed: database unavailable", viewModel.uiState.value.errorMessage)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun runsDeterministicAnalysisOnInjectedCpuDispatcher() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val store = ViewModelStore()
        val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "account-analysis-test")
        }
        val dispatcher = executor.asCoroutineDispatcher()
        val analysisStarted = CountDownLatch(1)
        val callerThread = Thread.currentThread().name
        var analysisThread: String? = null
        try {
            val export = AccountExport(
                snapshot = AccountExportMapper.map(JSONObject(rawJson)),
                rawJson = rawJson
            )
            val repository = object : AccountRepository {
                override suspend fun fetchAccountExport(
                    uid: String,
                    cookie: String,
                    onProgress: (String) -> Unit
                ): Result<AccountExport> = Result.success(export)
            }
            val viewModel = AccountViewModel(
                repository = repository,
                snapshotStore = NoOpSnapshotStore(),
                cpuDispatcher = dispatcher,
                analyzeIntelligence = { snapshot: AccountSnapshot, goal ->
                    analysisThread = Thread.currentThread().name
                    analysisStarted.countDown()
                    AccountIntelligenceEngine.analyze(snapshot, goal)
                }
            )
            store.put("account", viewModel)

            viewModel.analyzeAccount("800000001", "test-cookie")

            assertTrue("Analysis did not start on the injected dispatcher.", analysisStarted.await(5, TimeUnit.SECONDS))
            assertNotNull(analysisThread)
            assertNotEquals(callerThread, analysisThread)
        } finally {
            store.clear()
            dispatcher.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun sharedRefreshQueuesPortableRetrievalBehindInitialSnapshotRestore() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val store = ViewModelStore()
        val restoreGate = CompletableDeferred<AccountExport?>()
        var repositoryCalls = 0
        try {
            val export = AccountExport(
                snapshot = AccountExportMapper.map(JSONObject(rawJson)),
                rawJson = rawJson
            )
            val snapshotStore = object : AccountSnapshotStore {
                override suspend fun save(export: AccountExport) = Unit
                override suspend fun getLatest(uid: String): AccountExport? = restoreGate.await()
                override suspend fun getHistory(uid: String, server: String): List<AccountExport> = emptyList()
            }
            val repository = object : AccountRepository {
                override suspend fun fetchAccountExport(
                    uid: String,
                    cookie: String,
                    onProgress: (String) -> Unit
                ): Result<AccountExport> {
                    repositoryCalls++
                    return Result.success(export)
                }
            }
            val viewModel = AccountViewModel(repository, snapshotStore, UnconfinedTestDispatcher())
            store.put("account", viewModel)

            viewModel.restoreLatestSnapshot("800000001")
            assertTrue(viewModel.uiState.value.isRestoringSnapshot)

            viewModel.analyzeAccount("800000001", "test-cookie")
            assertEquals("Portable retrieval must wait for cache restoration.", 0, repositoryCalls)

            restoreGate.complete(null)
            assertEquals(1, repositoryCalls)
            assertFalse(viewModel.uiState.value.isExporting)
            assertNotNull(viewModel.uiState.value.snapshot)
            assertNull("Shared refresh must not create an export document.", viewModel.uiState.value.pendingExport)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }


    @Test
    fun switchingAccountsCancelsPreviousRetrievalAndRejectsLateResults() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val viewModelStore = ViewModelStore()
        val requests = mutableMapOf<String, CompletableDeferred<Result<AccountExport>>>()
        val cancelledUids = mutableSetOf<String>()
        val persistedUids = mutableListOf<String>()
        try {
            val snapshotStore = object : AccountSnapshotStore {
                override suspend fun save(export: AccountExport) {
                    persistedUids += export.snapshot.identity.uid
                }
                override suspend fun getLatest(uid: String): AccountExport? = null
                override suspend fun getHistory(uid: String, server: String): List<AccountExport> = emptyList()
            }
            val repository = object : AccountRepository {
                override suspend fun fetchAccountExport(
                    uid: String,
                    cookie: String,
                    onProgress: (String) -> Unit
                ): Result<AccountExport> {
                    return try {
                        requests.getValue(uid).await()
                    } catch (cancelled: CancellationException) {
                        cancelledUids += uid
                        throw cancelled
                    }
                }
            }
            val viewModel = AccountViewModel(
                repository = repository,
                snapshotStore = snapshotStore,
                cpuDispatcher = UnconfinedTestDispatcher()
            )
            viewModelStore.put("account", viewModel)

            val firstExport = AccountExport(
                snapshot = AccountExportMapper.map(JSONObject(rawJson)),
                rawJson = rawJson
            )
            val secondJson = rawJson.replace("800000001", "800000002")
            val secondExport = AccountExport(
                snapshot = AccountExportMapper.map(JSONObject(secondJson)),
                rawJson = secondJson
            )
            requests["800000001"] = CompletableDeferred()
            requests["800000002"] = CompletableDeferred()

            viewModel.analyzeAccount("800000001", "first-cookie")
            assertTrue(viewModel.uiState.value.isExporting)

            viewModel.analyzeAccount("800000002", "second-cookie")
            assertTrue("Switching UID must cancel the previous retrieval.", cancelledUids.contains("800000001"))

            // Completing the old request after cancellation must not publish or persist it.
            requests.getValue("800000001").complete(Result.success(firstExport))
            requests.getValue("800000002").complete(Result.success(secondExport))

            assertEquals("800000002", viewModel.uiState.value.snapshot?.identity?.uid)
            assertEquals(listOf("800000002"), persistedUids)
            assertFalse(viewModel.uiState.value.isExporting)
        } finally {
            viewModelStore.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun signOutCancelsInFlightRetrievalAndClearsAccountState() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val viewModelStore = ViewModelStore()
        val request = CompletableDeferred<Result<AccountExport>>()
        var retrievalCancelled = false
        val credentials = FakeCredentialStore("active-cookie")
        val persistedUids = mutableListOf<String>()
        try {
            val snapshotStore = object : AccountSnapshotStore {
                override suspend fun save(export: AccountExport) {
                    persistedUids += export.snapshot.identity.uid
                }
                override suspend fun getLatest(uid: String): AccountExport? = null
                override suspend fun getHistory(uid: String, server: String): List<AccountExport> = emptyList()
            }
            val repository = object : AccountRepository {
                override suspend fun fetchAccountExport(
                    uid: String,
                    cookie: String,
                    onProgress: (String) -> Unit
                ): Result<AccountExport> {
                    return try {
                        request.await()
                    } catch (cancelled: CancellationException) {
                        retrievalCancelled = true
                        throw cancelled
                    }
                }
            }
            val viewModel = AccountViewModel(
                repository = repository,
                snapshotStore = snapshotStore,
                credentialStore = credentials,
                ioDispatcher = UnconfinedTestDispatcher()
            )
            viewModelStore.put("account", viewModel)

            viewModel.analyzeAccount("800000001", "active-cookie")
            viewModel.clearSavedCredentials().getOrThrow()
            request.complete(Result.success(AccountExport(AccountExportMapper.map(JSONObject(rawJson)), rawJson)))

            assertTrue("Sign-out must cancel active retrieval.", retrievalCancelled)
            assertNull(credentials.storedCookie)
            assertTrue(persistedUids.isEmpty())
            assertEquals(AccountExportUiState(), viewModel.uiState.value)
        } finally {
            viewModelStore.clear()
            Dispatchers.resetMain()
        }
    }

    private class FakeCredentialStore(var storedCookie: String? = null) : CredentialStore {
        var saveCount = 0
        var clearCount = 0
        override fun getCookie(): String? = storedCookie
        override fun saveCookie(cookie: String) {
            this.storedCookie = cookie
            saveCount++
        }
        override fun clearCookie() {
            storedCookie = null
            clearCount++
        }
    }

    private fun credentialTestViewModel(credentials: CredentialStore): AccountViewModel =
        AccountViewModel(
            repository = object : AccountRepository {
                override suspend fun fetchAccountExport(
                    uid: String,
                    cookie: String,
                    onProgress: (String) -> Unit
                ): Result<AccountExport> = Result.failure(IllegalStateException("unused"))
            },
            snapshotStore = NoOpSnapshotStore(),
            credentialStore = credentials,
            ioDispatcher = UnconfinedTestDispatcher()
        )

    @Test
    fun loadsSavedCookieWithoutPublishingSecretInUiState() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            val viewModel = credentialTestViewModel(FakeCredentialStore("private-cookie"))
            assertEquals("private-cookie", viewModel.loadSavedCookie().getOrThrow())
            assertFalse(viewModel.uiState.value.toString().contains("private-cookie"))
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun savesCookieThroughInjectedCredentialStore() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            val credentials = FakeCredentialStore()
            val viewModel = credentialTestViewModel(credentials)
            viewModel.saveCookie("new-private-cookie").getOrThrow()
            assertEquals("new-private-cookie", credentials.storedCookie)
            assertEquals(1, credentials.saveCount)
            assertFalse(viewModel.uiState.value.toString().contains("new-private-cookie"))
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun signOutClearsCredentialAndAccountUiState() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            val credentials = FakeCredentialStore("active-cookie")
            val viewModel = credentialTestViewModel(credentials)
            viewModel.loadSavedCookie().getOrThrow()
            viewModel.clearSavedCredentials().getOrThrow()
            assertNull(credentials.storedCookie)
            assertEquals(1, credentials.clearCount)
            assertEquals(AccountExportUiState(), viewModel.uiState.value)
        } finally {
            Dispatchers.resetMain()
        }
    }



    @Test
    fun privateDataRefreshKeepsCachedChannelOnFailureAndPublishesSiblingSuccess() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val store = ViewModelStore()
        try {
            val timestamp = Instant.parse("2026-11-29T10:00:00Z")
            val cachedNote = AccountDailyNote(
                currentResin = 80, maxResin = 200, resinRecoveryTime = null,
                finishedTaskNum = null, totalTaskNum = null, isExtraTaskRewardReceived = null,
                remainResinDiscountNum = null, resinDiscountNumLimit = null,
                currentHomeCoin = null, maxHomeCoin = null, currentExpeditionNum = null,
                maxExpeditionNum = null, transformerObtained = null,
                transformerRecoveryTimeSeconds = null, transformerReached = null
            )
            val freshProfile = AccountProfileSummary(
                nickname = "Traveler", uid = "800000001", serverName = "os_asia", avatarUrl = null
            )
            val privateStore = object : PrivateAccountDataStore {
                override suspend fun get(uid: String) = PrivateAccountDataCache(
                    uid = uid,
                    dailyNote = CachedAccountChannel(cachedNote, timestamp),
                    accountProfile = null
                )
                override suspend fun saveDailyNote(uid: String, value: AccountDailyNote, retrievedAt: Instant) = Unit
                override suspend fun saveAccountProfile(uid: String, value: AccountProfileSummary, retrievedAt: Instant) = Unit
            }
            val coordinator = HoYoLabPrivateDataCoordinator(
                fetchDailyNote = { _, _ -> Result.failure(IllegalStateException("Daily Note offline")) },
                fetchAccountProfile = { _, _ -> Result.success(AccountProfile("Traveler", "800000001", "os_asia", null)) },
                clock = { timestamp },
                privateDataStore = privateStore
            )
            val repository = object : AccountRepository {
                override suspend fun fetchAccountExport(
                    uid: String,
                    cookie: String,
                    onProgress: (String) -> Unit
                ): Result<AccountExport> = Result.failure(IllegalStateException("Not used"))
            }
            val viewModel = AccountViewModel(
                repository,
                NoOpSnapshotStore(),
                UnconfinedTestDispatcher(),
                privateDataCoordinator = coordinator
            )
            store.put("account", viewModel)

            viewModel.refreshPrivateData("800000001", "test-cookie")

            val state = viewModel.uiState.value
            assertEquals(cachedNote, state.dailyNoteChannel.value)
            assertEquals(com.irminsul.codex.domain.model.RetrievalChannelState.Status.STALE, state.dailyNoteChannel.status)
            assertEquals("Daily Note offline", state.dailyNoteChannel.message)
            assertEquals(freshProfile, state.accountProfileChannel.value)
            assertEquals(com.irminsul.codex.domain.model.RetrievalChannelState.Status.SUCCESS, state.accountProfileChannel.status)
            assertFalse(state.isRefreshingPrivateData)
            assertTrue(state.privateDataErrorMessage?.contains("Daily Note") == true)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun switchingAccountsRejectsLatePrivateDataRefreshResults() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val store = ViewModelStore()
        try {
            val firstStarted = CompletableDeferred<Unit>()
            val releaseFirst = CompletableDeferred<Unit>()
            fun note(resin: Int) = DailyNote(
                currentResin = resin, maxResin = 200, resinRecoveryTime = null,
                finishedTaskNum = null, totalTaskNum = null, isExtraTaskRewardReceived = null,
                remainResinDiscountNum = null, resinDiscountNumLimit = null,
                currentHomeCoin = null, maxHomeCoin = null, currentExpeditionNum = null,
                maxExpeditionNum = null, transformerObtained = null,
                transformerRecoveryTimeSeconds = null, transformerReached = null
            )
            val coordinator = HoYoLabPrivateDataCoordinator(
                fetchDailyNote = { uid, _ ->
                    if (uid == "800000001") {
                        firstStarted.complete(Unit)
                        withContext(NonCancellable) { releaseFirst.await() }
                        Result.success(note(40))
                    } else {
                        Result.success(note(120))
                    }
                },
                fetchAccountProfile = { uid, _ ->
                    Result.success(AccountProfile("Traveler", uid, "os_asia", null))
                }
            )
            val repository = object : AccountRepository {
                override suspend fun fetchAccountExport(
                    uid: String,
                    cookie: String,
                    onProgress: (String) -> Unit
                ): Result<AccountExport> = Result.failure(IllegalStateException("Not used"))
            }
            val viewModel = AccountViewModel(
                repository,
                NoOpSnapshotStore(),
                UnconfinedTestDispatcher(),
                privateDataCoordinator = coordinator
            )
            store.put("account", viewModel)

            viewModel.refreshPrivateData("800000001", "first-cookie")
            firstStarted.await()
            viewModel.refreshPrivateData("800000002", "second-cookie")

            assertEquals("800000002", viewModel.uiState.value.accountProfileChannel.value?.uid)
            assertEquals(120, viewModel.uiState.value.dailyNoteChannel.value?.currentResin)

            releaseFirst.complete(Unit)
            yield()

            assertEquals("800000002", viewModel.uiState.value.accountProfileChannel.value?.uid)
            assertEquals(120, viewModel.uiState.value.dailyNoteChannel.value?.currentResin)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }
    @Test
    fun persistsSelectedUidAndWritesExportDocumentThroughIoBoundary() = runBlocking {
        var savedUid: String? = null
        val settingsStore = object : AccountSettingsStore {
            override suspend fun getUid(): String? = savedUid
            override suspend fun saveUid(uid: String) { savedUid = uid }
            override suspend fun clearUid() { savedUid = null }
        }
        val repository = object : AccountRepository {
            override suspend fun fetchAccountExport(
                uid: String,
                cookie: String,
                onProgress: (String) -> Unit
            ): Result<AccountExport> = Result.failure(IllegalStateException("Not used"))
        }
        val destination = ByteArrayOutputStream()
        val documentStore = object : AccountDocumentStore {
            override suspend fun write(content: String, destinationUri: String): Int {
                assertEquals("content://exports/account.json", destinationUri)
                val bytes = content.toByteArray(Charsets.UTF_8)
                destination.write(bytes)
                return bytes.size
            }
        }
        val dispatcher = UnconfinedTestDispatcher()
        val viewModel = AccountViewModel(
            repository = repository,
            snapshotStore = NoOpSnapshotStore(),
            ioDispatcher = dispatcher,
            accountSettingsStore = settingsStore,
            accountDocumentStore = documentStore
        )

        assertTrue(viewModel.saveUid(" 800000001 ").isSuccess)
        assertEquals("800000001", viewModel.loadSavedUid().getOrNull())

        val saveResult = viewModel.saveExportDocument("{\"uid\":\"800000001\"}", "content://exports/account.json")
        assertTrue(saveResult.isSuccess)
        assertArrayEquals("{\"uid\":\"800000001\"}".toByteArray(Charsets.UTF_8), destination.toByteArray())
        assertEquals(destination.size(), saveResult.getOrThrow())

        assertTrue(viewModel.clearSavedUid().isSuccess)
        assertNull(viewModel.loadSavedUid().getOrNull())
    }


    @Test
    fun accountSessionOrchestrationOwnsUidCredentialAndUidDiscoveryFlow() = runBlocking {
        var savedUid: String? = null
        val settings = object : AccountSettingsStore {
            override suspend fun getUid(): String? = savedUid
            override suspend fun saveUid(uid: String) { savedUid = uid }
            override suspend fun clearUid() { savedUid = null }
        }
        val credentials = FakeCredentialStore()
        val repository = object : AccountRepository {
            override suspend fun detectGenshinUid(cookie: String): Result<String> =
                if (cookie == "valid-cookie") Result.success("800000009")
                else Result.failure(IllegalStateException("UID detection failed"))

            override suspend fun fetchAccountExport(
                uid: String,
                cookie: String,
                onProgress: (String) -> Unit
            ): Result<AccountExport> = Result.failure(IllegalStateException("Not used"))
        }
        val viewModel = AccountViewModel(
            repository = repository,
            snapshotStore = NoOpSnapshotStore(),
            credentialStore = credentials,
            ioDispatcher = UnconfinedTestDispatcher(),
            accountSettingsStore = settings
        )

        assertTrue(viewModel.saveAccountSession(" 800000001 ", " valid-cookie ").isSuccess)
        assertEquals("800000001", savedUid)
        assertEquals("valid-cookie", credentials.storedCookie)

        val restored = viewModel.loadSavedAccountSession().getOrThrow()
        assertEquals("800000001", restored.uid)
        assertEquals("valid-cookie", restored.cookie)

        assertEquals("800000009", viewModel.resolveGenshinUid("valid-cookie", "800000001").getOrThrow())
        assertEquals("800000001", viewModel.resolveGenshinUid("expired-cookie", "800000001").getOrThrow())
        assertTrue(viewModel.resolveGenshinUid("expired-cookie").isFailure)

        assertTrue(viewModel.clearSavedAccountSession().isSuccess)
        assertNull(savedUid)
        assertNull(credentials.storedCookie)
    }

}
