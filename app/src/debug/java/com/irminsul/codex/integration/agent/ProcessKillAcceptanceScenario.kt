package com.irminsul.codex.integration.agent

import android.content.Context
import androidx.room.Room
import com.irminsul.codex.data.memory.IrminsulDatabase
import com.irminsul.codex.domain.agent.AgentEffectReconciliationOutcome
import com.irminsul.codex.domain.agent.AgentEffectReconciliationReceipt
import com.irminsul.codex.domain.agent.AgentExecutionRetrySafety
import com.irminsul.codex.domain.agent.AgentExecutionStep
import com.irminsul.codex.domain.agent.AgentExecutionStepStatus
import com.irminsul.codex.domain.agent.AgentProfile
import com.irminsul.codex.domain.agent.AgentRun
import com.irminsul.codex.domain.agent.AgentRunLease
import com.irminsul.codex.domain.agent.AgentRunOwnershipRepository
import com.irminsul.codex.domain.agent.AgentRunStatus
import com.irminsul.codex.integration.security.AgentCipher
import kotlinx.coroutines.runBlocking
import java.security.MessageDigest

/** Builds durable process-death checkpoints in the app process held by the service. */
internal object ProcessKillAcceptanceScenario {
    fun prepare(context: Context) = runBlocking {
context.deleteDatabase(DATABASE_NAME)
context.deleteFile(PRE_DISPATCH_EFFECT_MARKER)
context.deleteFile(POST_EFFECT_MARKER)
context.deleteFile(POST_RECEIPT_EFFECT_MARKER)
context.deleteFile(PROCESS_ID_MARKER)

val database = Room.databaseBuilder(
    context,
    IrminsulDatabase::class.java,
    DATABASE_NAME
).build()
try {
    val repository = RoomAgentRepository(database.agentDao(), AgentCipher(context))
    repository.createAgent(
        AgentProfile(
            id = AGENT_ID,
            name = "Process-kill acceptance",
            role = "Exercise durable process interruption",
            instructions = "Never replay an uncertain external side effect.",
            createdAtEpochMillis = SEED_TIME,
            updatedAtEpochMillis = SEED_TIME
        )
    )

    seedRunWithStep(
        repository = repository,
        runId = PRE_DISPATCH_RUN_ID,
        prompt = "Kill the app after approval but before dispatch.",
        ownerToken = "process-kill-pre-dispatch-owner-token-000001",
        now = SEED_TIME,
        step = AgentExecutionStep(
            id = PRE_DISPATCH_STEP_ID,
            runId = PRE_DISPATCH_RUN_ID,
            sequence = 0,
            toolCallId = "call-process-kill-pre-dispatch",
            idempotencyKey = "process-kill-pre-dispatch-idempotency",
            toolName = "project.create",
            argumentsJson = """{"name":"must-not-be-created"}""",
            status = AgentExecutionStepStatus.APPROVED,
            retrySafety = AgentExecutionRetrySafety.LOCAL_IDEMPOTENT,
            effectAdapterId = "irminsul.project.create",
            effectAdapterVersion = "2",
            createdAtEpochMillis = SEED_TIME + 3,
            updatedAtEpochMillis = SEED_TIME + 3
        )
    )

    seedRunWithStep(
        repository = repository,
        runId = POST_EFFECT_RUN_ID,
        prompt = "Kill the app after the external effect but before its receipt.",
        ownerToken = "process-kill-post-effect-owner-token-0002",
        now = SEED_TIME + 1_000,
        step = externalUnknownStep(
            id = POST_EFFECT_STEP_ID,
            runId = POST_EFFECT_RUN_ID,
            callId = "call-process-kill-post-effect",
            idempotencyKey = "process-kill-post-effect-idempotency",
            updatedAt = SEED_TIME + 1_003
        ).copy(
            status = AgentExecutionStepStatus.EXECUTING,
            failureReason = null
        )
    )
    context.openFileOutput(POST_EFFECT_MARKER, Context.MODE_PRIVATE).use {
        it.write("1".toByteArray(Charsets.UTF_8))
    }

    val receiptLease = seedRunWithStep(
        repository = repository,
        runId = POST_RECEIPT_RUN_ID,
        prompt = "Kill the app after receipt persistence but before checkpoint finalization.",
        ownerToken = "process-kill-post-receipt-owner-0000003",
        now = SEED_TIME + 2_000,
        step = externalUnknownStep(
            id = POST_RECEIPT_STEP_ID,
            runId = POST_RECEIPT_RUN_ID,
            callId = "call-process-kill-post-receipt",
            idempotencyKey = "process-kill-post-receipt-idempotency",
            updatedAt = SEED_TIME + 2_003
        )
    )
    val receiptStep = repository.getStep(POST_RECEIPT_STEP_ID)
        ?: error("The post-receipt checkpoint was not persisted.")
    val receipt = AgentEffectReconciliationReceipt(
        runId = receiptStep.runId,
        stepId = receiptStep.id,
        callId = receiptStep.toolCallId,
        idempotencyKey = receiptStep.idempotencyKey,
        adapterId = receiptStep.effectAdapterId
            ?: error("The test checkpoint has no adapter identity."),
        outcome = AgentEffectReconciliationOutcome.CONFIRMED_SUCCESS,
        observedAtEpochMillis = SEED_TIME + 2_004,
        receiptPayloadJson = """{"receipt":"committed-before-process-kill"}""",
        requestFingerprintSha256 = sha256(receiptStep.argumentsJson),
        adapterVersion = receiptStep.effectAdapterVersion,
        resourceIdentitySha256 = receiptStep.resourceIdentitySha256,
        providerConfigurationFingerprintSha256 =
            receiptStep.providerConfigurationFingerprintSha256,
        credentialGenerationReference = receiptStep.credentialGenerationReference
    )
    context.openFileOutput(POST_RECEIPT_EFFECT_MARKER, Context.MODE_PRIVATE).use {
        it.write("1".toByteArray(Charsets.UTF_8))
    }
    repository.persistReconciliationReceipt(receipt, receiptLease, SEED_TIME + 2_004)
    val interruptedRun = repository.getRun(POST_RECEIPT_RUN_ID)
        ?: error("The post-receipt run disappeared.")
    check(
        repository.updateRunOwned(
            interruptedRun.copy(
                status = AgentRunStatus.INTERRUPTED,
                result = "Process stopped after the receipt became durable.",
                finishedAtEpochMillis = SEED_TIME + 2_005
            ),
            receiptLease,
            SEED_TIME + 2_005
        )
    )
} finally {
    database.close()
}
    }

    private suspend fun seedRunWithStep(
        repository: RoomAgentRepository,
        runId: String,
        prompt: String,
        ownerToken: String,
        now: Long,
        step: AgentExecutionStep
    ): AgentRunLease {
        repository.createRun(
            AgentRun(
                id = runId,
                agentId = AGENT_ID,
                prompt = prompt,
                status = AgentRunStatus.RUNNING,
                createdAtEpochMillis = now,
                startedAtEpochMillis = now + 1
            )
        )
        val lease = repository.claimRunOwnership(
            runId,
            ownerToken,
            now + 2,
            AgentRunOwnershipRepository.MIN_LEASE_DURATION_MILLIS
        ) ?: error("Could not claim the setup lease for " + runId)
        repository.createStepOwned(step, lease, now + 3)
        return lease
    }

    private fun externalUnknownStep(
        id: String,
        runId: String,
        callId: String,
        idempotencyKey: String,
        updatedAt: Long
    ) = AgentExecutionStep(
        id = id,
        runId = runId,
        sequence = 0,
        toolCallId = callId,
        idempotencyKey = idempotencyKey,
        toolName = EXTERNAL_TOOL_NAME,
        argumentsJson = """{"resource":"process-kill-resource"}""",
        status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
        failureReason = "The provider may have committed before process death.",
        retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
        effectAdapterId = EXTERNAL_ADAPTER_ID,
        effectAdapterVersion = EXTERNAL_ADAPTER_VERSION,
        resourceIdentitySha256 = sha256(EXTERNAL_RESOURCE_IDENTITY),
        providerConfigurationFingerprintSha256 = PROVIDER_FINGERPRINT,
        credentialGenerationReference = CREDENTIAL_GENERATION,
        createdAtEpochMillis = updatedAt - 1,
        updatedAtEpochMillis = updatedAt
    )

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private const val DATABASE_NAME = "irminsul-process-kill-acceptance.db"
    private const val PRE_DISPATCH_EFFECT_MARKER = "process-kill-pre-dispatch.marker"
    private const val POST_EFFECT_MARKER = "process-kill-post-effect.marker"
    private const val POST_RECEIPT_EFFECT_MARKER = "process-kill-post-receipt.marker"
    private const val PROCESS_ID_MARKER = "process-kill-setup.pid"
    private const val AGENT_ID = "agent-process-kill-acceptance"
    private const val PRE_DISPATCH_RUN_ID = "run-process-kill-pre-dispatch"
    private const val POST_EFFECT_RUN_ID = "run-process-kill-post-effect"
    private const val POST_RECEIPT_RUN_ID = "run-process-kill-post-receipt"
    private const val PRE_DISPATCH_STEP_ID = "step-process-kill-pre-dispatch"
    private const val POST_EFFECT_STEP_ID = "step-process-kill-post-effect"
    private const val POST_RECEIPT_STEP_ID = "step-process-kill-post-receipt"
    private const val EXTERNAL_TOOL_NAME = "test.external.effect"
    private const val EXTERNAL_ADAPTER_ID = "test.process-kill.external"
    private const val EXTERNAL_ADAPTER_VERSION = "1"
    private const val EXTERNAL_RESOURCE_IDENTITY = "process-kill-resource"
    private const val PROVIDER_FINGERPRINT = "cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc"
    private const val CREDENTIAL_GENERATION = "00000000-0000-4000-8000-000000000016"
    private const val SEED_TIME = 1_000L
}
