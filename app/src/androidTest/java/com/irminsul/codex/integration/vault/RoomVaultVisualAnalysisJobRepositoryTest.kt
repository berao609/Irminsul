package com.irminsul.codex.integration.vault

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.irminsul.codex.data.memory.IrminsulDatabase
import com.irminsul.codex.integration.security.AgentCipher
import com.irminsul.codex.domain.vault.VaultVisualAnalysisJobRecord
import com.irminsul.codex.domain.vault.VaultVisualAnalysisJobStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test

class RoomVaultVisualAnalysisJobRepositoryTest {
    private lateinit var database: IrminsulDatabase
    private lateinit var repository: RoomVaultVisualAnalysisJobRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, IrminsulDatabase::class.java).build()
        repository = RoomVaultVisualAnalysisJobRepository(database.vaultVisualAnalysisJobDao(), AgentCipher(context))
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun persistsServerLifecycleAndSourceProvenanceWithoutCredentialsOrImageBytes() = runBlocking {
        val pending = record(VaultVisualAnalysisJobStatus.PENDING)
        repository.upsert(pending)
        repository.upsert(pending.copy(
            status = VaultVisualAnalysisJobStatus.RUNNING,
            updatedAtEpochMillis = 1_800_000_000_100L
        ))

        val restored = repository.get(pending.jobId)
        assertNotNull(restored)
        assertEquals(VaultVisualAnalysisJobStatus.RUNNING, restored!!.status)
        assertEquals(pending.sourceDocumentId, restored.sourceDocumentId)
        assertEquals(pending.sourceRevision, restored.sourceRevision)
        assertEquals(listOf(2, 4), restored.selectedPages)

        val raw = database.vaultVisualAnalysisJobDao().get(pending.jobId)!!
        assertFalse(raw.encryptedPayload.contains("engineering-scan.pdf"))
        assertFalse(raw.encryptedPayload.contains("projects/engineering-scan.pdf"))
        assertFalse(raw.encryptedPayload.contains("Describe visible content"))
        assertFalse(raw.encryptedPayload.contains("device-token"))
        assertFalse(raw.encryptedPayload.contains("openrouter-secret"))
        assertFalse(raw.encryptedPayload.contains("base64-image-data"))
        assertEquals(pending.jobId, repository.observeJobs().first().single().jobId)
    }

    @Test
    fun jobJournalSurvivesDatabaseAndRepositoryRecreation() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "visual-job-recovery-${System.nanoTime()}.db"
        var persistent = Room.databaseBuilder(context, IrminsulDatabase::class.java, name).build()
        try {
            val original = record(VaultVisualAnalysisJobStatus.RUNNING)
            RoomVaultVisualAnalysisJobRepository(
                persistent.vaultVisualAnalysisJobDao(),
                AgentCipher(context)
            ).upsert(original)
            persistent.close()

            persistent = Room.databaseBuilder(context, IrminsulDatabase::class.java, name).build()
            val restored = RoomVaultVisualAnalysisJobRepository(
                persistent.vaultVisualAnalysisJobDao(),
                AgentCipher(context)
            ).get(original.jobId)

            assertNotNull(restored)
            assertEquals(VaultVisualAnalysisJobStatus.RUNNING, restored!!.status)
            assertEquals(original.sourceRevision, restored.sourceRevision)
            assertEquals(original.selectedPages, restored.selectedPages)
        } finally {
            persistent.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun preservesOutcomeUnknownAsTerminalStateWithoutRetryMetadata() = runBlocking {
        val uncertain = record(VaultVisualAnalysisJobStatus.OUTCOME_UNKNOWN).copy(
            errorCode = "provider_outcome_unknown"
        )
        repository.upsert(uncertain)

        val restored = repository.get(uncertain.jobId)!!
        assertEquals(VaultVisualAnalysisJobStatus.OUTCOME_UNKNOWN, restored.status)
        assertEquals("provider_outcome_unknown", restored.errorCode)
    }

    private fun record(status: VaultVisualAnalysisJobStatus) = VaultVisualAnalysisJobRecord(
        jobId = "123e4567-e89b-12d3-a456-426614174000",
        sourceDocumentId = "document-1",
        sourceDisplayName = "engineering-scan.pdf",
        sourceRelativePath = "projects/engineering-scan.pdf",
        sourceMimeType = "application/pdf",
        sourceRevision = "sha256:0123456789abcdef",
        sourceSizeBytes = 4096L,
        providerId = "openrouter",
        modelId = "google/gemini-4-hydrogen",
        task = "Describe visible content.",
        consentId = "consent-123",
        destinationEndpoint = "https://openrouter.ai/api/v1/chat/completions",
        consentIssuedAtEpochMillis = 1_800_000_000_000L,
        selectedPages = listOf(2, 4),
        status = status,
        createdAtEpochMillis = 1_800_000_000_000L,
        updatedAtEpochMillis = 1_800_000_000_000L
    )
}
