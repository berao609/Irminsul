package com.irminsul.codex.integration.agent

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.irminsul.codex.data.memory.IrminsulDatabase
import com.irminsul.codex.domain.agent.AgentEffectReconciliationOutcome
import com.irminsul.codex.domain.agent.AgentEffectReconciliationReceipt
import com.irminsul.codex.domain.agent.AgentExecutionRetrySafety
import com.irminsul.codex.domain.agent.AgentExecutionStep
import com.irminsul.codex.domain.agent.AgentExecutionStepStatus
import com.irminsul.codex.domain.agent.AgentProfile
import com.irminsul.codex.domain.agent.AgentRun
import com.irminsul.codex.domain.agent.AgentRunStatus
import com.irminsul.codex.integration.security.AgentCipher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AgentExecutionOwnershipFailureAtomicityTest {
    @Test
    fun unownedCheckpointCreationIsRejectedAfterRunOwnershipIsClaimed() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, IrminsulDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = RoomAgentRepository(database.agentDao(), AgentCipher(context))
            val now = System.currentTimeMillis().coerceAtLeast(1L)
            repository.createAgent(AgentProfile(
                id = "agent-unowned-insert",
                name = "Unowned insert guard",
                role = "Verify checkpoint fencing",
                instructions = "A claimed run accepts only owner-bound checkpoint writes.",
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now
            ))
            repository.createRun(AgentRun(
                id = "run-unowned-insert",
                agentId = "agent-unowned-insert",
                prompt = "Attempt an unowned checkpoint insert after claiming ownership.",
                status = AgentRunStatus.RUNNING,
                createdAtEpochMillis = now,
                startedAtEpochMillis = now
            ))
            val lease = repository.claimRunOwnership(
                "run-unowned-insert",
                "worker-token-unowned-insert-000000001",
                now + 1,
                60_000
            ) ?: error("Could not claim the run for the regression test.")
            val step = AgentExecutionStep(
                id = "step-unowned-insert",
                runId = "run-unowned-insert",
                sequence = 0,
                toolCallId = "call-unowned-insert",
                idempotencyKey = "run-unowned-insert:0:call-unowned-insert",
                toolName = "memory.write",
                argumentsJson = """{"value":"must-not-be-inserted-unowned"}""",
                status = AgentExecutionStepStatus.PREPARED,
                createdAtEpochMillis = now + 2,
                updatedAtEpochMillis = now + 2
            )

            assertThrows(Exception::class.java) {
                runBlocking { repository.createStep(step) }
            }
            assertNull(repository.getStep(step.id))

            repository.createStepOwned(step, lease, now + 2)
            assertEquals(step, repository.getStep(step.id))

            // Exercise the DAO statements directly: repository preflight checks alone
            // cannot close a race with a concurrent ownership claim.
            val runRecord = database.agentDao().getRun("run-unowned-insert")!!
            assertEquals(
                0,
                database.agentDao().updateRunIfStatus(
                    id = runRecord.id,
                    agentId = runRecord.agentId,
                    createdAtEpochMillis = runRecord.createdAtEpochMillis,
                    expectedStatus = AgentRunStatus.RUNNING.name,
                    newStatus = AgentRunStatus.INTERRUPTED.name,
                    finishedAtEpochMillis = now + 3,
                    encryptedPayload = runRecord.encryptedPayload
                )
            )
            val stepRecord = database.agentDao().getExecutionStep(step.id)!!
            assertEquals(
                0,
                database.agentDao().updateExecutionStepIfStatus(
                    id = stepRecord.id,
                    runId = stepRecord.runId,
                    idempotencyKey = stepRecord.idempotencyKey,
                    expectedStatus = AgentExecutionStepStatus.PREPARED.name,
                    expectedEncryptedPayload = stepRecord.encryptedPayload,
                    newStatus = AgentExecutionStepStatus.INTERRUPTED.name,
                    updatedAtEpochMillis = now + 3,
                    encryptedPayload = stepRecord.encryptedPayload,
                    resourceIdentitySha256 = stepRecord.resourceIdentitySha256,
                    providerConfigurationFingerprintSha256 = stepRecord.providerConfigurationFingerprintSha256,
                    credentialGenerationReference = stepRecord.credentialGenerationReference
                )
            )
            assertEquals(AgentRunStatus.RUNNING, repository.getRun("run-unowned-insert")!!.status)
            assertEquals(AgentExecutionStepStatus.PREPARED, repository.getStep(step.id)!!.status)
        } finally {
            database.close()
        }
    }

    @Test
    fun idempotentBeforeImageWritesStillRequireCurrentOwnership() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, IrminsulDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = RoomAgentRepository(database.agentDao(), AgentCipher(context))
            val now = System.currentTimeMillis().coerceAtLeast(1L)
            repository.createAgent(AgentProfile(
                id = "agent-before-image-fence",
                name = "Before-image fence",
                role = "Verify idempotent owner checks",
                instructions = "A repeated before-image write cannot bypass ownership.",
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now
            ))
            val run = AgentRun(
                id = "run-before-image-fence",
                agentId = "agent-before-image-fence",
                prompt = "Verify before-image ownership.",
                status = AgentRunStatus.RUNNING,
                createdAtEpochMillis = now,
                startedAtEpochMillis = now
            )
            repository.createRun(run)
            val lease = repository.claimRunOwnership(
                run.id,
                "worker-token-before-image-fence-0001",
                now + 1,
                60_000
            ) ?: error("Could not claim the run for the before-image regression.")
            val beforeImage = """{"title":"original"}"""
            val step = AgentExecutionStep(
                id = "step-before-image-fence",
                runId = run.id,
                sequence = 0,
                toolCallId = "call-before-image-fence",
                idempotencyKey = "run-before-image-fence:0:call-before-image-fence",
                toolName = "project.task.update_status",
                argumentsJson = """{"taskId":"task-before-image-fence"}""",
                status = AgentExecutionStepStatus.EXECUTING,
                createdAtEpochMillis = now + 2,
                updatedAtEpochMillis = now + 2,
                mutationBeforeImageJson = beforeImage,
                retrySafety = AgentExecutionRetrySafety.LOCAL_IDEMPOTENT
            )
            repository.createStepOwned(step, lease, now + 2)

            assertThrows(Exception::class.java) {
                runBlocking {
                    repository.recordMutationBeforeImage(step.id, beforeImage, now + 3)
                }
            }
            assertTrue(repository.releaseRunOwnership(lease, now + 4))
            assertThrows(Exception::class.java) {
                runBlocking {
                    repository.recordMutationBeforeImageOwned(
                        step.id,
                        beforeImage,
                        now + 5,
                        lease,
                        now + 5
                    )
                }
            }
            assertEquals(step, repository.getStep(step.id))
        } finally {
            database.close()
        }
    }

    @Test
    fun agentDeletionCannotCascadeAnActivelyOwnedRun() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, IrminsulDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = RoomAgentRepository(database.agentDao(), AgentCipher(context))
            val now = System.currentTimeMillis().coerceAtLeast(1L)
            repository.createAgent(AgentProfile(
                id = "agent-active-delete",
                name = "Active run protection",
                role = "Verify deletion fencing",
                instructions = "Keep active execution history durable.",
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now
            ))
            repository.createRun(AgentRun(
                id = "run-active-delete",
                agentId = "agent-active-delete",
                prompt = "Keep this active run intact.",
                status = AgentRunStatus.RUNNING,
                createdAtEpochMillis = now,
                startedAtEpochMillis = now
            ))
            val lease = repository.claimRunOwnership(
                "run-active-delete",
                "worker-token-active-delete-000000001",
                now + 1,
                60_000
            ) ?: error("Could not claim the run for the deletion regression.")

            assertThrows(Exception::class.java) {
                runBlocking { repository.deleteAgent("agent-active-delete") }
            }
            assertEquals("agent-active-delete", database.agentDao().getAgent("agent-active-delete")?.id)
            assertEquals(AgentRunStatus.RUNNING, repository.getRun("run-active-delete")?.status)

            assertTrue(repository.releaseRunOwnership(lease, now + 2))
            assertThrows(Exception::class.java) {
                runBlocking { repository.deleteAgent("agent-active-delete") }
            }
            assertEquals("agent-active-delete", database.agentDao().getAgent("agent-active-delete")?.id)
            assertEquals(AgentRunStatus.RUNNING, repository.getRun("run-active-delete")?.status)

            val recoveryLease = repository.claimRunOwnership(
                "run-active-delete",
                "worker-token-active-delete-recovery-0001",
                now + 3,
                60_000
            ) ?: error("Could not reclaim the active run to finalize it safely.")
            val interrupted = requireNotNull(repository.getRun("run-active-delete")).copy(
                status = AgentRunStatus.INTERRUPTED,
                result = "Execution stopped before deletion.",
                finishedAtEpochMillis = now + 4
            )
            assertTrue(repository.updateRunOwned(interrupted, recoveryLease, now + 4))
            repository.deleteAgent("agent-active-delete")
            assertNull(database.agentDao().getAgent("agent-active-delete"))
            assertNull(repository.getRun("run-active-delete"))
        } finally {
            database.close()
        }
    }

    @Test
    fun agentDeletionCannotEraseUnknownExternalEffectAfterLeaseRelease() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, IrminsulDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = RoomAgentRepository(database.agentDao(), AgentCipher(context))
            val now = System.currentTimeMillis().coerceAtLeast(1L)
            repository.createAgent(AgentProfile(
                id = "agent-unknown-delete",
                name = "Unknown effect protection",
                role = "Preserve reconciliation evidence",
                instructions = "An unresolved external effect must remain recoverable.",
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now
            ))
            val run = AgentRun(
                id = "run-unknown-delete",
                agentId = "agent-unknown-delete",
                prompt = "Preserve the unknown external effect.",
                status = AgentRunStatus.RUNNING,
                createdAtEpochMillis = now,
                startedAtEpochMillis = now
            )
            repository.createRun(run)
            val lease = repository.claimRunOwnership(
                run.id,
                "worker-token-unknown-delete-000000001",
                now + 1,
                60_000
            ) ?: error("Could not claim the run for the unresolved-effect deletion regression.")
            val step = AgentExecutionStep(
                id = "step-unknown-delete",
                runId = run.id,
                sequence = 0,
                toolCallId = "call-unknown-delete",
                idempotencyKey = "run-unknown-delete:0:call-unknown-delete",
                toolName = "remote.document.publish",
                argumentsJson = """{"document":"private-test-fixture"}""",
                status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
                failureReason = "The remote outcome was not observed.",
                retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
                effectAdapterId = "test.remote.document",
                effectAdapterVersion = "test-v1",
                createdAtEpochMillis = now + 2,
                updatedAtEpochMillis = now + 2
            )
            repository.createStepOwned(step, lease, now + 2)
            val interrupted = run.copy(
                status = AgentRunStatus.INTERRUPTED,
                result = "The external effect remains unresolved.",
                finishedAtEpochMillis = now + 3
            )
            assertTrue(repository.updateRunOwned(interrupted, lease, now + 3))
            assertTrue(repository.releaseTerminalRunOwnership(run.id, now + 4))

            assertThrows(Exception::class.java) {
                runBlocking { repository.deleteAgent("agent-unknown-delete") }
            }
            assertEquals("agent-unknown-delete", database.agentDao().getAgent("agent-unknown-delete")?.id)
            assertEquals(AgentRunStatus.INTERRUPTED, repository.getRun(run.id)?.status)
            assertEquals(step, repository.getStep(step.id))
        } finally {
            database.close()
        }
    }

    @Test
    fun databaseFailuresNeverPartiallyClaimRenewCheckpointReceiptOrFinalizeRun() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, IrminsulDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = RoomAgentRepository(database.agentDao(), AgentCipher(context))
            val now = System.currentTimeMillis()
            repository.createAgent(AgentProfile(
                id = "agent-failure-atomicity",
                name = "Failure atomicity",
                role = "Database failure test",
                instructions = "Never bypass fenced persistence.",
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now
            ))
            repository.createRun(AgentRun(
                id = "run-failure-atomicity",
                agentId = "agent-failure-atomicity",
                prompt = "Exercise database failure boundaries.",
                status = AgentRunStatus.RUNNING,
                createdAtEpochMillis = now,
                startedAtEpochMillis = now
            ))
            val sql = database.openHelper.writableDatabase
            sql.execSQL("""
                CREATE TRIGGER fail_owner_claim
                BEFORE UPDATE OF ownerTokenHash ON agent_run_ownership
                BEGIN SELECT RAISE(ABORT, 'forced owner claim failure'); END
            """.trimIndent())
            assertThrows(Exception::class.java) {
                runBlocking {
                    repository.claimRunOwnership(
                        "run-failure-atomicity",
                        "worker-token-000000000000000000000021",
                        now,
                        60_000
                    )
                }
            }
            assertNull(database.agentDao().getRunOwnership("run-failure-atomicity")!!.ownerTokenHash)
            sql.execSQL("DROP TRIGGER fail_owner_claim")

            val lease = repository.claimRunOwnership(
                "run-failure-atomicity",
                "worker-token-000000000000000000000022",
                now + 1,
                60_000
            )!!
            val ownerBeforeRenew = database.agentDao().getRunOwnership("run-failure-atomicity")!!
            sql.execSQL("""
                CREATE TRIGGER fail_owner_heartbeat
                BEFORE UPDATE OF heartbeatAtEpochMillis ON agent_run_ownership
                BEGIN SELECT RAISE(ABORT, 'forced heartbeat failure'); END
            """.trimIndent())
            assertThrows(Exception::class.java) {
                runBlocking { repository.renewRunOwnership(lease, now + 2, 60_000) }
            }
            val ownerAfterRenewFailure = database.agentDao().getRunOwnership("run-failure-atomicity")!!
            assertEquals(ownerBeforeRenew.heartbeatAtEpochMillis, ownerAfterRenewFailure.heartbeatAtEpochMillis)
            assertEquals(ownerBeforeRenew.leaseExpiresAtEpochMillis, ownerAfterRenewFailure.leaseExpiresAtEpochMillis)
            assertTrue(repository.isCurrentRunOwner(lease, now + 2))
            sql.execSQL("DROP TRIGGER fail_owner_heartbeat")

            val prepared = AgentExecutionStep(
                id = "step-checkpoint-failure",
                runId = "run-failure-atomicity",
                sequence = 0,
                toolCallId = "call-checkpoint-failure",
                idempotencyKey = "run-failure-atomicity:0:call-checkpoint-failure",
                toolName = "memory.write",
                argumentsJson = """{"value":"before"}""",
                status = AgentExecutionStepStatus.PREPARED,
                createdAtEpochMillis = now + 3,
                updatedAtEpochMillis = now + 3
            )
            sql.execSQL("""
                CREATE TRIGGER fail_checkpoint_insert
                BEFORE INSERT ON agent_execution_steps
                BEGIN SELECT RAISE(ABORT, 'forced checkpoint insert failure'); END
            """.trimIndent())
            assertThrows(Exception::class.java) {
                runBlocking { repository.createStepOwned(prepared, lease, now + 3) }
            }
            assertNull(repository.getStep(prepared.id))
            sql.execSQL("DROP TRIGGER fail_checkpoint_insert")
            repository.createStepOwned(prepared, lease, now + 3)
            sql.execSQL("""
                CREATE TRIGGER fail_checkpoint_update
                BEFORE UPDATE ON agent_execution_steps
                BEGIN SELECT RAISE(ABORT, 'forced checkpoint update failure'); END
            """.trimIndent())
            assertThrows(Exception::class.java) {
                runBlocking {
                    repository.updateStepOwned(
                        prepared.copy(
                            status = AgentExecutionStepStatus.INTERRUPTED,
                            failureReason = "Simulated interruption.",
                            updatedAtEpochMillis = now + 4
                        ),
                        lease,
                        now + 4
                    )
                }
            }
            assertEquals(AgentExecutionStepStatus.PREPARED, repository.getStep(prepared.id)!!.status)
            sql.execSQL("DROP TRIGGER fail_checkpoint_update")

            val unknown = AgentExecutionStep(
                id = "step-receipt-failure",
                runId = "run-failure-atomicity",
                sequence = 1,
                toolCallId = "call-receipt-failure",
                idempotencyKey = "run-failure-atomicity:1:call-receipt-failure",
                toolName = "vault.note.create",
                argumentsJson = """{"name":"unknown.md"}""",
                status = AgentExecutionStepStatus.OUTCOME_UNKNOWN,
                failureReason = "Provider outcome is uncertain.",
                createdAtEpochMillis = now + 5,
                updatedAtEpochMillis = now + 5,
                retrySafety = AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED,
                effectAdapterId = "irminsul.android-saf.vault-mutation-receipt.v1",
                resourceIdentitySha256 = "c".repeat(64)
            )
            repository.createStepOwned(unknown, lease, now + 5)
            val receipt = AgentEffectReconciliationReceipt(
                runId = unknown.runId,
                stepId = unknown.id,
                callId = unknown.toolCallId,
                idempotencyKey = unknown.idempotencyKey,
                adapterId = unknown.effectAdapterId!!,
                outcome = AgentEffectReconciliationOutcome.CONFIRMED_SUCCESS,
                observedAtEpochMillis = now + 6,
                receiptPayloadJson = """{"provider":"verified"}""",
                resourceIdentitySha256 = unknown.resourceIdentitySha256
            )
            sql.execSQL("""
                CREATE TRIGGER fail_receipt_insert
                BEFORE INSERT ON agent_effect_reconciliation_receipts
                BEGIN SELECT RAISE(ABORT, 'forced receipt insert failure'); END
            """.trimIndent())
            assertThrows(Exception::class.java) {
                runBlocking { repository.persistReconciliationReceipt(receipt, lease, now + 6) }
            }
            assertNull(repository.getReconciliationReceipt(unknown.idempotencyKey))
            assertEquals(AgentExecutionStepStatus.OUTCOME_UNKNOWN, repository.getStep(unknown.id)!!.status)
            sql.execSQL("DROP TRIGGER fail_receipt_insert")

            sql.execSQL("""
                CREATE TRIGGER fail_run_finalize
                BEFORE UPDATE ON agent_runs
                BEGIN SELECT RAISE(ABORT, 'forced run finalization failure'); END
            """.trimIndent())
            assertThrows(Exception::class.java) {
                runBlocking {
                    repository.updateRunOwned(
                        repository.getRun("run-failure-atomicity")!!.copy(
                            status = AgentRunStatus.INTERRUPTED,
                            result = "Interrupted safely.",
                            finishedAtEpochMillis = now + 7
                        ),
                        lease,
                        now + 7
                    )
                }
            }
            assertEquals(AgentRunStatus.RUNNING, repository.getRun("run-failure-atomicity")!!.status)
            assertTrue(repository.isCurrentRunOwner(lease, now + 7))
            assertFalse(database.agentDao().getRunOwnership("run-failure-atomicity")!!.ownerTokenHash.isNullOrBlank())
        } finally {
            database.close()
        }
    }
}
