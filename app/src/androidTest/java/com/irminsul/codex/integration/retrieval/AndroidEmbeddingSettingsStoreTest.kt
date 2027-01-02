package com.irminsul.codex.integration.retrieval

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidEmbeddingSettingsStoreTest {
    @Test
    fun revocationAndDisabledSaveInvokeDerivedIndexPurge() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var purgeCount = 0
        val store = AndroidEmbeddingSettingsStore(context, clearDerivedIndex = { purgeCount++ })
        store.clearApiKey()
        store.save(
            endpoint = "https://api.example.org/v1",
            modelId = "purge-test-model",
            apiKey = "test-embedding-secret",
            consented = true
        )
        val beforeRevoke = purgeCount
        store.revokeConsent()
        assertEquals(beforeRevoke + 1, purgeCount)
        store.save(
            endpoint = "https://api.example.org/v1",
            modelId = "purge-test-model",
            apiKey = "",
            consented = false
        )
        assertEquals(beforeRevoke + 2, purgeCount)
    }


    @Test
    fun changingEmbeddingEndpointModelOrCredentialPurgesOldDerivedVectors() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var purgeCount = 0
        val store = AndroidEmbeddingSettingsStore(context, clearDerivedIndex = { purgeCount++ })
        store.clearApiKey()
        store.save(
            endpoint = "https://first.example.org/v1",
            modelId = "first-model",
            apiKey = "first-test-secret",
            consented = true
        )

        var before = purgeCount
        store.save(
            endpoint = "https://second.example.org/v1",
            modelId = "first-model",
            apiKey = "",
            consented = true
        )
        assertEquals(++before, purgeCount)
        assertTrue(store.configuration()?.endpoint == "https://second.example.org/v1")

        store.save(
            endpoint = "https://second.example.org/v1",
            modelId = "second-model",
            apiKey = "",
            consented = true
        )
        assertEquals(++before, purgeCount)

        store.save(
            endpoint = "https://second.example.org/v1",
            modelId = "second-model",
            apiKey = "replacement-test-secret",
            consented = true
        )
        assertEquals(++before, purgeCount)
        assertTrue(store.configuration()?.apiKey == "replacement-test-secret")
        store.clearApiKey()
    }


    @Test
    fun consentRevocationWaitsForInFlightSemanticIndexAccessThenPurges() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val accessLock = Mutex()
        var purgeCount = 0
        val store = AndroidEmbeddingSettingsStore(
            context,
            clearDerivedIndex = { purgeCount++ },
            accessLock = accessLock
        )
        val requestStarted = CompletableDeferred<Unit>()
        val finishRequest = CompletableDeferred<Unit>()
        val inFlightRequest = async {
            accessLock.withLock {
                requestStarted.complete(Unit)
                finishRequest.await()
            }
        }
        requestStarted.await()

        val revocation = async { store.revokeConsent() }
        yield()
        assertFalse("Revocation must wait until semantic index access is quiescent.", revocation.isCompleted)
        assertEquals(0, purgeCount)

        finishRequest.complete(Unit)
        inFlightRequest.await()
        revocation.await()
        assertEquals(1, purgeCount)
    }

    @Test
    fun semanticConfigurationIsUnavailableUntilExplicitConsentAndCanBeRevoked() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = AndroidEmbeddingSettingsStore(context)
        store.revokeConsent()
        store.clearApiKey()

        val withoutConsent = store.save(
            endpoint = "https://api.example.org/v1",
            modelId = "example-embedding-model",
            apiKey = "test-embedding-secret",
            consented = false
        )
        assertTrue(withoutConsent.hasApiKey)
        assertFalse(withoutConsent.consented)
        assertNull(store.configuration())

        val enabled = store.save(
            endpoint = "https://api.example.org/v1",
            modelId = "example-embedding-model",
            apiKey = "",
            consented = true
        )
        assertTrue(enabled.consented)
        val configuration = store.configuration()
        assertNotNull(configuration)
        assertEquals("example-embedding-model", configuration?.modelId)
        assertEquals("test-embedding-secret", configuration?.apiKey)

        store.revokeConsent()
        assertNull("Revoked consent must prevent the embedder from loading credentials.", store.configuration())
        assertTrue(store.load().hasApiKey)

        store.clearApiKey()
        assertFalse(store.load().hasApiKey)
        assertNull(store.configuration())
    }
}
