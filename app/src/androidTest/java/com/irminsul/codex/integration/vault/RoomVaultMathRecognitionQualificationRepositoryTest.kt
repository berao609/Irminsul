package com.irminsul.codex.integration.vault

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.irminsul.codex.data.memory.IrminsulDatabase
import com.irminsul.codex.domain.vault.*
import com.irminsul.codex.integration.security.AgentCipher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class RoomVaultMathRecognitionQualificationRepositoryTest {
    private lateinit var database: IrminsulDatabase
    private lateinit var repository: RoomVaultMathRecognitionQualificationRepository
    private val now = 1_800_000_000_000L

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, IrminsulDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RoomVaultMathRecognitionQualificationRepository(
            database.vaultMathRecognitionQualificationDao(),
            AgentCipher(context),
            clock = { now }
        )
    }

    @After fun tearDown() {
        database.close()
    }

    private fun qualification(
        profile: VaultVisualAnalysisProfile = VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS,
        model: String = "vendor/math-model",
        expiry: Long = now + 60_000
    ) = VaultMathRecognitionQualification(
        qualificationId = "openrouter/$model/${profile.name}/" + "c".repeat(64),
        providerId = "openrouter",
        modelId = model,
        modelVersion = model,
        profile = profile,
        datasetId = "heldout-v1",
        datasetVersion = "1.0",
        datasetSha256 = "a".repeat(64),
        evaluatorVersion = VaultMathRecognitionQualification.CURRENT_EVALUATOR_VERSION,
        sampleCount = 300,
        score = 0.99,
        requiredScore = if (profile == VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS) 0.94 else 0.97,
        requiredSamples = 100,
        evaluatedAtEpochMillis = now - 1000,
        expiresAtEpochMillis = expiry,
        evaluationConfigSha256 = "b".repeat(64),
        evidenceSha256 = "c".repeat(64),
        categoryCounts = VaultMathRecognitionQualification.MATH_CONTENT_CATEGORIES.associateWith { 5 },
        categoryCoverageMet = true,
        qualified = true
    )

    @Test fun encryptedQualificationRoundTripsByExactProviderModelAndProfile() = runBlocking {
        val original = qualification()
        repository.save(original)

        assertEquals(original, repository.find("openrouter", "vendor/math-model",
            VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS))
        assertNull(repository.find("openrouter", "vendor/other-model",
            VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS))
        assertNull(repository.find("openrouter", "vendor/math-model",
            VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS))
    }

    @Test fun expiredQualificationsAreNotReturnedAndCanBePruned() = runBlocking {
        repository.save(qualification(expiry = now + 1))
        assertNotNull(repository.find("openrouter", "vendor/math-model",
            VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS))
        // Advance is represented by a repository instance with a later clock.
        val expiredRepository = RoomVaultMathRecognitionQualificationRepository(
            database.vaultMathRecognitionQualificationDao(),
            AgentCipher(ApplicationProvider.getApplicationContext()),
            clock = { now + 2 }
        )

        assertNull(expiredRepository.find("openrouter", "vendor/math-model",
            VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS))
        assertEquals(1, expiredRepository.pruneExpired())
    }

    @Test fun newerModelQualificationDoesNotReplaceAnotherModelOrProfile() = runBlocking {
        val printed = qualification()
        val handwritten = qualification(VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS)
        val otherModel = qualification(model = "vendor/other-model")
        repository.save(printed)
        repository.save(handwritten)
        repository.save(otherModel)

        assertEquals(printed, repository.find("openrouter", "vendor/math-model",
            VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS))
        assertEquals(handwritten, repository.find("openrouter", "vendor/math-model",
            VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS))
        assertEquals(otherModel, repository.find("openrouter", "vendor/other-model",
            VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS))
    }

    @Test fun changingIndexedModelIdentityInvalidatesAuthenticatedPayload() {
        runBlocking {
            val original = qualification()
            repository.save(original)
            val row = database.vaultMathRecognitionQualificationDao()
                .findLatest("openrouter", "vendor/math-model", VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS.name)!!
            database.vaultMathRecognitionQualificationDao().upsert(row.copy(modelId = "vendor/attacker-model"))

            assertThrows(java.security.GeneralSecurityException::class.java) {
                runBlocking {
                    repository.find("openrouter", "vendor/attacker-model",
                        VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS)
                }
            }
        }
    }
    
}
