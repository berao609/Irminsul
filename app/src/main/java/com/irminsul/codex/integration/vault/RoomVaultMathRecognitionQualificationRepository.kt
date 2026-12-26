package com.irminsul.codex.integration.vault

import com.irminsul.codex.data.vault.VaultMathRecognitionQualificationDao
import com.irminsul.codex.data.vault.VaultMathRecognitionQualificationEntity
import com.irminsul.codex.domain.vault.VaultMathRecognitionQualification
import com.irminsul.codex.domain.vault.VaultMathRecognitionQualificationRepository
import com.irminsul.codex.domain.vault.VaultVisualAnalysisProfile
import com.irminsul.codex.integration.security.AgentCipher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class RoomVaultMathRecognitionQualificationRepository(
    private val dao: VaultMathRecognitionQualificationDao,
    private val cipher: AgentCipher,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis
) : VaultMathRecognitionQualificationRepository {
    override suspend fun find(
        providerId: String,
        modelId: String,
        profile: VaultVisualAnalysisProfile
    ): VaultMathRecognitionQualification? = withContext(ioDispatcher) {
        require(providerId.isNotBlank() && modelId.isNotBlank())
        require(profile == VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS ||
            profile == VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS)
        dao.findLatest(providerId, modelId, profile.name)?.let(cipher::decryptMathRecognitionQualification)
            ?.takeIf { it.isCurrentAt(clock()) }
    }

    override suspend fun save(qualification: VaultMathRecognitionQualification) = withContext(ioDispatcher) {
        val now = clock()
        require(qualification.isCurrentAt(now)) { "Expired qualification evidence cannot be stored." }
        dao.deleteExpired(now)
        dao.upsert(
            VaultMathRecognitionQualificationEntity(
                qualificationId = qualification.qualificationId,
                providerId = qualification.providerId,
                modelId = qualification.modelId,
                profile = qualification.profile.name,
                evaluatedAtEpochMillis = qualification.evaluatedAtEpochMillis,
                expiresAtEpochMillis = qualification.expiresAtEpochMillis,
                encryptedPayload = cipher.encryptMathRecognitionQualification(qualification)
            )
        )
    }

    suspend fun pruneExpired(): Int = withContext(ioDispatcher) {
        dao.deleteExpired(clock())
    }
}
