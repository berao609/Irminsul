package com.irminsul.codex.integration.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.irminsul.codex.data.agent.AgentProfileRecord
import com.irminsul.codex.data.agent.AgentRunRecord
import com.irminsul.codex.data.agent.AgentExecutionStepRecord
import com.irminsul.codex.data.agent.AgentEffectReconciliationReceiptRecord
import com.irminsul.codex.data.vault.VaultVisualAnalysisJobEntity
import com.irminsul.codex.domain.vault.VaultVisualAnalysisJobRecord
import com.irminsul.codex.domain.vault.VaultVisualAnalysisJobStatus
import com.irminsul.codex.data.vault.VaultMathRecognitionQualificationEntity
import com.irminsul.codex.domain.vault.VaultMathRecognitionQualification
import com.irminsul.codex.domain.vault.VaultVisualAnalysisProfile
import com.irminsul.codex.domain.agent.AgentProfile
import com.irminsul.codex.domain.agent.AgentExecutionStep
import com.irminsul.codex.domain.agent.AgentExecutionStepStatus
import com.irminsul.codex.domain.agent.AgentExecutionRetrySafety
import com.irminsul.codex.domain.agent.AgentRun
import com.irminsul.codex.domain.agent.AgentRunStatus
import com.irminsul.codex.domain.agent.AgentEffectReconciliationReceipt
import com.irminsul.codex.domain.agent.AgentEffectReconciliationOutcome
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class AgentCipher(context: Context) {
    private val appContext = context.applicationContext

    fun encryptAgent(agent: AgentProfile): String = synchronized(LOCK) {
        encrypt(aad("agent", agent.id, agent.createdAtEpochMillis.toString(), agent.updatedAtEpochMillis.toString()),
            JSONObject().apply {
                put("version", VERSION)
                put("name", agent.name)
                put("role", agent.role)
                put("instructions", agent.instructions)
                put("enabled", agent.enabled)
            }.toString())
    }

    fun decryptAgent(row: AgentProfileRecord): AgentProfile = synchronized(LOCK) {
        val payload = JSONObject(decrypt(
            aad("agent", row.id, row.createdAtEpochMillis.toString(), row.updatedAtEpochMillis.toString()),
            row.encryptedPayload
        ))
        checkVersion(payload)
        AgentProfile(row.id, payload.getString("name"), payload.getString("role"),
            payload.getString("instructions"), payload.getBoolean("enabled"),
            row.createdAtEpochMillis, row.updatedAtEpochMillis)
    }

    fun encryptRun(run: AgentRun): String = synchronized(LOCK) {
        encrypt(aad("run", run.id, run.agentId, run.status.name,
            run.createdAtEpochMillis.toString(), run.finishedAtEpochMillis?.toString().orEmpty()),
            JSONObject().apply {
                put("version", VERSION)
                put("prompt", run.prompt)
                put("result", run.result ?: JSONObject.NULL)
                put("startedAtEpochMillis", run.startedAtEpochMillis ?: JSONObject.NULL)
            }.toString())
    }

    fun decryptRun(row: AgentRunRecord): AgentRun = synchronized(LOCK) {
        val payload = JSONObject(decrypt(
            aad("run", row.id, row.agentId, row.status, row.createdAtEpochMillis.toString(),
                row.finishedAtEpochMillis?.toString().orEmpty()),
            row.encryptedPayload
        ))
        checkVersion(payload)
        AgentRun(row.id, row.agentId, payload.getString("prompt"),
            enumValueOf<AgentRunStatus>(row.status), payload.nullableString("result"),
            row.createdAtEpochMillis, payload.nullableLong("startedAtEpochMillis"),
            row.finishedAtEpochMillis)
    }


    fun encryptExecutionStep(step: AgentExecutionStep): String = synchronized(LOCK) {
        encrypt(aad("execution_step", step.id, step.runId, step.sequence.toString(),
            step.idempotencyKey, step.status.name, step.createdAtEpochMillis.toString(),
            step.updatedAtEpochMillis.toString()),
            JSONObject().apply {
                put("version", VERSION)
                put("toolCallId", step.toolCallId)
                put("toolName", step.toolName)
                put("argumentsJson", step.argumentsJson)
                put("resultJson", step.resultJson ?: JSONObject.NULL)
                put("failureReason", step.failureReason ?: JSONObject.NULL)
                put("mutationBeforeImageJson", step.mutationBeforeImageJson ?: JSONObject.NULL)
                put("retrySafety", step.retrySafety.name)
                put("effectAdapterId", step.effectAdapterId ?: JSONObject.NULL)
                put("effectAdapterVersion", step.effectAdapterVersion ?: JSONObject.NULL)
                put("resourceIdentitySha256", step.resourceIdentitySha256 ?: JSONObject.NULL)
                put("providerConfigurationFingerprintSha256", step.providerConfigurationFingerprintSha256 ?: JSONObject.NULL)
                put("credentialGenerationReference", step.credentialGenerationReference ?: JSONObject.NULL)
            }.toString())
    }

    fun decryptExecutionStep(row: AgentExecutionStepRecord): AgentExecutionStep = synchronized(LOCK) {
        val payload = JSONObject(decrypt(
            aad("execution_step", row.id, row.runId, row.sequence.toString(),
                row.idempotencyKey, row.status, row.createdAtEpochMillis.toString(),
                row.updatedAtEpochMillis.toString()),
            row.encryptedPayload
        ))
        checkVersion(payload)
        if (payload.getString("toolCallId") != row.toolCallId) {
            throw GeneralSecurityException("Execution tool-call identity does not match its encrypted payload.")
        }
        // Rows created before schema 17 may already contain the digest in their
        // encrypted payload while the new SQL column is necessarily NULL. Keep those
        // checkpoints readable, but SQL gates still prevent them from reconciling.
        if ((row.resourceIdentitySha256 != null &&
                payload.nullableString("resourceIdentitySha256") != row.resourceIdentitySha256) ||
            (row.providerConfigurationFingerprintSha256 != null &&
                payload.nullableString("providerConfigurationFingerprintSha256") != row.providerConfigurationFingerprintSha256) ||
            (row.credentialGenerationReference != null &&
                payload.nullableString("credentialGenerationReference") != row.credentialGenerationReference)
        ) {
            throw GeneralSecurityException("Execution identity metadata does not match its SQL checkpoint.")
        }
        AgentExecutionStep(
            id = row.id,
            runId = row.runId,
            sequence = row.sequence,
            toolCallId = payload.getString("toolCallId"),
            idempotencyKey = row.idempotencyKey,
            toolName = payload.getString("toolName"),
            argumentsJson = payload.getString("argumentsJson"),
            status = enumValueOf<AgentExecutionStepStatus>(row.status),
            resultJson = payload.nullableString("resultJson"),
            failureReason = payload.nullableString("failureReason"),
            createdAtEpochMillis = row.createdAtEpochMillis,
            updatedAtEpochMillis = row.updatedAtEpochMillis,
            mutationBeforeImageJson = if (payload.has("mutationBeforeImageJson")) {
                payload.nullableString("mutationBeforeImageJson")
            } else null,
            // Old encrypted checkpoints predate retry guarantees and must never be replayed.
            retrySafety = payload.optString("retrySafety", AgentExecutionRetrySafety.NEVER.name)
                .let { value -> runCatching { enumValueOf<AgentExecutionRetrySafety>(value) }
                    .getOrDefault(AgentExecutionRetrySafety.NEVER) },
            effectAdapterId = payload.nullableString("effectAdapterId"),
            effectAdapterVersion = payload.nullableString("effectAdapterVersion"),
            resourceIdentitySha256 = payload.nullableString("resourceIdentitySha256"),
            providerConfigurationFingerprintSha256 = payload.nullableString("providerConfigurationFingerprintSha256"),
            credentialGenerationReference = payload.nullableString("credentialGenerationReference")
        )
    }


    fun encryptReconciliationReceipt(receipt: AgentEffectReconciliationReceipt): String = synchronized(LOCK) {
        encrypt(
            reconciliationReceiptAad(
                receipt.idempotencyKey, receipt.runId, receipt.stepId, receipt.callId,
                receipt.adapterId, receipt.outcome.name, receipt.observedAtEpochMillis
            ),
            JSONObject().apply {
                put("version", VERSION)
                put("observationId", receipt.observationId)
                put("requestFingerprintSha256", receipt.requestFingerprintSha256 ?: JSONObject.NULL)
                put("adapterVersion", receipt.adapterVersion ?: JSONObject.NULL)
                put("resourceIdentitySha256", receipt.resourceIdentitySha256 ?: JSONObject.NULL)
                put("providerConfigurationFingerprintSha256", receipt.providerConfigurationFingerprintSha256 ?: JSONObject.NULL)
                put("credentialGenerationReference", receipt.credentialGenerationReference ?: JSONObject.NULL)
                put("receiptPayloadJson", receipt.receiptPayloadJson ?: JSONObject.NULL)
                put("reason", receipt.reason ?: JSONObject.NULL)
                put("resourceRevision", receipt.resourceRevision ?: JSONObject.NULL)
            }.toString()
        )
    }

    fun decryptReconciliationReceipt(
        row: AgentEffectReconciliationReceiptRecord
    ): AgentEffectReconciliationReceipt = synchronized(LOCK) {
        val payload = JSONObject(decrypt(
            reconciliationReceiptAad(
                row.idempotencyKey, row.runId, row.stepId, row.callId,
                row.adapterId, row.outcome, row.observedAtEpochMillis
            ),
            row.encryptedPayload
        ))
        checkVersion(payload)
        val authenticatedObservationId = payload.optString("observationId", row.observationId)
        if (authenticatedObservationId != row.observationId) {
            throw GeneralSecurityException("Reconciliation observation identity does not match its encrypted payload.")
        }
        if (payload.nullableString("adapterVersion") != row.adapterVersion ||
            payload.nullableString("requestFingerprintSha256") != row.requestFingerprintSha256 ||
            (row.resourceIdentitySha256 != null && payload.nullableString("resourceIdentitySha256") != row.resourceIdentitySha256) ||
            (row.providerConfigurationFingerprintSha256 != null && payload.nullableString("providerConfigurationFingerprintSha256") != row.providerConfigurationFingerprintSha256) ||
            (row.credentialGenerationReference != null && payload.nullableString("credentialGenerationReference") != row.credentialGenerationReference)
        ) throw GeneralSecurityException("Reconciliation evidence metadata does not match its encrypted payload.")
        AgentEffectReconciliationReceipt(
            runId = row.runId,
            stepId = row.stepId,
            callId = row.callId,
            idempotencyKey = row.idempotencyKey,
            adapterId = row.adapterId,
            outcome = enumValueOf<AgentEffectReconciliationOutcome>(row.outcome),
            observedAtEpochMillis = row.observedAtEpochMillis,
            receiptPayloadJson = payload.nullableString("receiptPayloadJson"),
            reason = payload.nullableString("reason"),
            resourceRevision = payload.nullableString("resourceRevision"),
            observationId = payload.optString("observationId", row.observationId),
            requestFingerprintSha256 = payload.nullableString("requestFingerprintSha256"),
            adapterVersion = payload.nullableString("adapterVersion"),
            resourceIdentitySha256 = payload.nullableString("resourceIdentitySha256"),
            providerConfigurationFingerprintSha256 = payload.nullableString("providerConfigurationFingerprintSha256"),
            credentialGenerationReference = payload.nullableString("credentialGenerationReference")
        )
    }

    private fun reconciliationReceiptAad(
        idempotencyKey: String,
        runId: String,
        stepId: String,
        callId: String,
        adapterId: String,
        outcome: String,
        observedAtEpochMillis: Long
    ) = aad(
        "effect_reconciliation_receipt", idempotencyKey, runId, stepId, callId,
        adapterId, outcome, observedAtEpochMillis.toString()
    )

    fun encryptVisualAnalysisJob(job: VaultVisualAnalysisJobRecord): String = synchronized(LOCK) {
        encrypt(
            aad("visual_analysis_job", job.jobId, job.status.name,
                job.createdAtEpochMillis.toString(), job.updatedAtEpochMillis.toString()),
            JSONObject().apply {
                put("version", VERSION)
                put("sourceDocumentId", job.sourceDocumentId)
                put("sourceDisplayName", job.sourceDisplayName)
                put("sourceRelativePath", job.sourceRelativePath)
                put("sourceMimeType", job.sourceMimeType)
                put("sourceRevision", job.sourceRevision)
                put("sourceSizeBytes", job.sourceSizeBytes ?: JSONObject.NULL)
                put("providerId", job.providerId)
                put("modelId", job.modelId)
                put("task", job.task)
                put("consentId", job.consentId)
                put("destinationEndpoint", job.destinationEndpoint)
                put("consentIssuedAtEpochMillis", job.consentIssuedAtEpochMillis)
                put("selectedPages", org.json.JSONArray(job.selectedPages))
                put("errorCode", job.errorCode ?: JSONObject.NULL)
            }.toString()
        )
    }

    fun decryptVisualAnalysisJob(row: VaultVisualAnalysisJobEntity): VaultVisualAnalysisJobRecord = synchronized(LOCK) {
        val payload = JSONObject(decrypt(
            aad("visual_analysis_job", row.jobId, row.status,
                row.createdAtEpochMillis.toString(), row.updatedAtEpochMillis.toString()),
            row.encryptedPayload
        ))
        checkVersion(payload)
        val selectedPages = payload.getJSONArray("selectedPages")
        VaultVisualAnalysisJobRecord(
            jobId = row.jobId,
            sourceDocumentId = payload.getString("sourceDocumentId"),
            sourceDisplayName = payload.getString("sourceDisplayName"),
            sourceRelativePath = payload.getString("sourceRelativePath"),
            sourceMimeType = payload.getString("sourceMimeType"),
            sourceRevision = payload.getString("sourceRevision"),
            sourceSizeBytes = payload.nullableLong("sourceSizeBytes"),
            providerId = payload.getString("providerId"),
            modelId = payload.getString("modelId"),
            task = payload.getString("task"),
            consentId = payload.getString("consentId"),
            destinationEndpoint = payload.getString("destinationEndpoint"),
            consentIssuedAtEpochMillis = payload.getLong("consentIssuedAtEpochMillis"),
            selectedPages = (0 until selectedPages.length()).map { selectedPages.getInt(it) },
            status = enumValueOf<VaultVisualAnalysisJobStatus>(row.status),
            createdAtEpochMillis = row.createdAtEpochMillis,
            updatedAtEpochMillis = row.updatedAtEpochMillis,
            errorCode = payload.nullableString("errorCode")
        )
    }


    fun encryptMathRecognitionQualification(
        qualification: VaultMathRecognitionQualification
    ): String = synchronized(LOCK) {
        encrypt(
            mathQualificationAad(
                qualification.qualificationId, qualification.providerId, qualification.modelId,
                qualification.profile.name, qualification.evaluatedAtEpochMillis,
                qualification.expiresAtEpochMillis
            ),
            JSONObject().apply {
                put("version", VERSION)
                put("modelVersion", qualification.modelVersion)
                put("datasetId", qualification.datasetId)
                put("datasetVersion", qualification.datasetVersion)
                put("datasetSha256", qualification.datasetSha256)
                put("evaluatorVersion", qualification.evaluatorVersion)
                put("sampleCount", qualification.sampleCount)
                put("score", qualification.score)
                put("requiredScore", qualification.requiredScore)
                put("requiredSamples", qualification.requiredSamples)
                put("evaluationConfigSha256", qualification.evaluationConfigSha256)
                put("evidenceSha256", qualification.evidenceSha256)
                put("categoryCounts", JSONObject().apply {
                    qualification.categoryCounts.forEach { (category, count) -> put(category, count) }
                })
                put("categoryCoverageMet", qualification.categoryCoverageMet)
                put("qualified", qualification.qualified)
            }.toString()
        )
    }

    fun decryptMathRecognitionQualification(
        row: VaultMathRecognitionQualificationEntity
    ): VaultMathRecognitionQualification = synchronized(LOCK) {
        val profile = enumValueOf<VaultVisualAnalysisProfile>(row.profile)
        val payload = JSONObject(decrypt(
            mathQualificationAad(
                row.qualificationId, row.providerId, row.modelId, row.profile,
                row.evaluatedAtEpochMillis, row.expiresAtEpochMillis
            ),
            row.encryptedPayload
        ))
        checkVersion(payload)
        val countsJson = payload.getJSONObject("categoryCounts")
        val counts = mutableMapOf<String, Int>()
        countsJson.keys().forEach { category -> counts[category] = countsJson.getInt(category) }
        VaultMathRecognitionQualification(
            qualificationId = row.qualificationId,
            providerId = row.providerId,
            modelId = row.modelId,
            modelVersion = payload.getString("modelVersion"),
            profile = profile,
            datasetId = payload.getString("datasetId"),
            datasetVersion = payload.getString("datasetVersion"),
            datasetSha256 = payload.getString("datasetSha256"),
            evaluatorVersion = payload.getString("evaluatorVersion"),
            sampleCount = payload.getInt("sampleCount"),
            score = payload.getDouble("score"),
            requiredScore = payload.getDouble("requiredScore"),
            requiredSamples = payload.getInt("requiredSamples"),
            evaluatedAtEpochMillis = row.evaluatedAtEpochMillis,
            expiresAtEpochMillis = row.expiresAtEpochMillis,
            evaluationConfigSha256 = payload.getString("evaluationConfigSha256"),
            evidenceSha256 = payload.getString("evidenceSha256"),
            categoryCounts = counts,
            categoryCoverageMet = payload.getBoolean("categoryCoverageMet"),
            qualified = payload.getBoolean("qualified")
        )
    }

    private fun mathQualificationAad(
        qualificationId: String,
        providerId: String,
        modelId: String,
        profile: String,
        evaluatedAtEpochMillis: Long,
        expiresAtEpochMillis: Long
    ) = aad(
        "math_recognition_qualification", qualificationId, providerId, modelId, profile,
        evaluatedAtEpochMillis.toString(), expiresAtEpochMillis.toString()
    )

    private fun encrypt(aad: ByteArray, value: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        cipher.updateAAD(aad)
        return PREFIX + Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray(StandardCharsets.UTF_8)), Base64.NO_WRAP)
    }

    private fun decrypt(aad: ByteArray, value: String): String {
        if (!value.startsWith(PREFIX)) throw GeneralSecurityException("Unsupported agent encryption format.")
        val bytes = try { Base64.decode(value.removePrefix(PREFIX), Base64.NO_WRAP) }
        catch (_: IllegalArgumentException) { throw GeneralSecurityException("Malformed agent ciphertext.") }
        if (bytes.size <= IV_BYTES + TAG_BYTES) throw GeneralSecurityException("Incomplete agent ciphertext.")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, existingKey(), GCMParameterSpec(TAG_BITS, bytes.copyOfRange(0, IV_BYTES)))
        cipher.updateAAD(aad)
        return String(cipher.doFinal(bytes.copyOfRange(IV_BYTES, bytes.size)), StandardCharsets.UTF_8)
    }

    private fun aad(vararg parts: String) =
        (listOf(appContext.packageName) + parts).joinToString("\u0000").toByteArray(StandardCharsets.UTF_8)

    private fun existingKey(): SecretKey = keyStore().getKey(KEY_ALIAS, null) as? SecretKey
        ?: throw GeneralSecurityException("Irminsul agent encryption key is unavailable.")

    private fun getOrCreateKey(): SecretKey {
        val store = keyStore()
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        if (store.containsAlias(KEY_ALIAS)) throw GeneralSecurityException("Irminsul agent encryption key is invalid.")
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true).build())
        }.generateKey()
    }

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun checkVersion(payload: JSONObject) {
        if (payload.optInt("version") != VERSION) throw GeneralSecurityException("Unsupported agent payload version.")
    }
    private fun JSONObject.nullableString(key: String) = if (isNull(key)) null else getString(key)
    private fun JSONObject.nullableLong(key: String) = if (isNull(key)) null else getLong(key)

    companion object {
        const val KEY_ALIAS = "irminsul_agents_aes_gcm_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PREFIX = "v1:"
        private const val VERSION = 1
        private const val IV_BYTES = 12
        private const val TAG_BITS = 128
        private const val TAG_BYTES = TAG_BITS / 8
        private val LOCK = Any()
    }
}
