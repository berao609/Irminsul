package com.irminsul.codex.domain.vault

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class VaultVisualAnalysisConsentStoreTest {
    private var now = 1_800_000_000_000L
    private val source = VaultExtractionSource("doc-1", "scan.pdf", "application/pdf", "sha256:rev-1", 4096)
    private val consent = VaultVisualAnalysisConsent(
        consentId = "grant-1",
        sourceDocumentId = source.documentId,
        sourceRevision = source.revision,
        providerId = "provider-a",
        modelId = "vision-model",
        destinationEndpoint = "https://provider-a.example/v1",
        task = "Read the selected equation",
        targets = listOf(VaultVisualAnalysisTarget(1)),
        issuedAtEpochMillis = now
    )

    private fun store() = InMemoryVaultVisualAnalysisConsentStore(clock = { now })

    @Test fun exactGrantCanBeConsumedOnlyOnce() = runBlocking {
        val store = store()
        assertTrue(store.authorize(consent))
        assertTrue(store.isCurrent(consent, source))
        assertFalse(store.isCurrent(consent, source))
        assertEquals(0, store.pendingCount())
    }

    @Test fun changedSourceRevisionCannotConsumeGrant() = runBlocking {
        val store = store()
        assertTrue(store.authorize(consent))
        assertFalse(store.isCurrent(consent, source.copy(revision = "sha256:rev-2")))
        assertEquals(1, store.pendingCount())
        assertTrue(store.isCurrent(consent, source))
    }


    @Test fun changedDestinationEndpointCannotConsumeGrant() = runBlocking {
        val store = store()
        assertTrue(store.authorize(consent))
        assertFalse(
            store.isCurrent(
                consent.copy(destinationEndpoint = "https://different.example/v1"),
                source
            )
        )
        assertEquals(1, store.pendingCount())
        assertTrue(store.isCurrent(consent, source))
    }

    @Test fun expiredGrantIsRejectedAndPurged() = runBlocking {
        val store = store()
        assertTrue(store.authorize(consent))
        now += InMemoryVaultVisualAnalysisConsentStore.DEFAULT_TTL_MILLIS + 1
        assertFalse(store.isCurrent(consent, source))
        assertEquals(0, store.pendingCount())
    }

    @Test fun futureDatedGrantAndDuplicateIdAreRejected() {
        val store = store()
        assertFalse(store.authorize(consent.copy(issuedAtEpochMillis = now + 1)))
        assertTrue(store.authorize(consent))
        assertFalse(store.authorize(consent))
    }

    @Test fun revokedGrantCannotBeConsumed() = runBlocking {
        val store = store()
        assertTrue(store.authorize(consent))
        assertTrue(store.revoke(consent.consentId))
        assertFalse(store.isCurrent(consent, source))
    }

    @Test fun grantsDoNotSurviveStoreRecreation() = runBlocking {
        val firstProcess = store()
        assertTrue(firstProcess.authorize(consent))
        val recreatedProcess = store()
        assertFalse(recreatedProcess.isCurrent(consent, source))
    }
}
