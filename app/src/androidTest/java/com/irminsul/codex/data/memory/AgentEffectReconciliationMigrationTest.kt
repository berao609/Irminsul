package com.irminsul.codex.data.memory

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test

class AgentEffectReconciliationMigrationTest {
    @Test
    fun migrationAddsCallBoundReceiptTableWithStepCascade() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "agent-effect-reconciliation-migration-${System.nanoTime()}.db"
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(13) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE agent_execution_steps (id TEXT NOT NULL PRIMARY KEY)")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                    override fun onConfigure(db: SupportSQLiteDatabase) {
                        db.setForeignKeyConstraintsEnabled(true)
                    }
                })
                .build()
        )
        try {
            val db = helper.writableDatabase
            db.execSQL("INSERT INTO agent_execution_steps(id) VALUES ('step-1')")
            IrminsulDatabase.MIGRATION_13_14.migrate(db)
            db.execSQL("""
                INSERT INTO agent_effect_reconciliation_receipts
                    (idempotencyKey, runId, stepId, callId, adapterId, outcome,
                     observedAtEpochMillis, encryptedPayload)
                VALUES ('run:0:call', 'run-1', 'step-1', 'call', 'provider.adapter',
                        'CONFIRMED_SUCCESS', 100, 'encrypted-receipt')
            """.trimIndent())
            IrminsulDatabase.MIGRATION_14_15.migrate(db)
            IrminsulDatabase.MIGRATION_15_16.migrate(db)
            IrminsulDatabase.MIGRATION_16_17.migrate(db)
            IrminsulDatabase.MIGRATION_17_18.migrate(db)
            db.execSQL("""
                INSERT INTO agent_effect_reconciliation_receipts
                    (observationId, idempotencyKey, runId, stepId, callId, adapterId, outcome,
                     observedAtEpochMillis, encryptedPayload, adapterVersion, requestFingerprintSha256)
                VALUES ('observation-2', 'run:0:call', 'run-1', 'step-1', 'call', 'provider.adapter',
                        'OUTCOME_UNKNOWN', 200, 'encrypted-unknown', 'provider-v1', 'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa')
            """.trimIndent())
            db.execSQL("UPDATE agent_effect_reconciliation_receipts SET outcome = 'CONFLICT' WHERE observationId = 'run:0:call'")
            assertEquals("CONFLICT", db.query("SELECT outcome FROM agent_effect_reconciliation_receipts WHERE observationId = 'run:0:call'").use {
                it.moveToFirst()
                it.getString(0)
            })
            assertEquals("provider-v1", db.query("SELECT adapterVersion FROM agent_effect_reconciliation_receipts WHERE observationId = 'observation-2'").use {
                it.moveToFirst()
                it.getString(0)
            })
            assertEquals(null, db.query("SELECT adapterVersion FROM agent_effect_reconciliation_receipts WHERE observationId = 'run:0:call'").use {
                it.moveToFirst()
                it.getString(0)
            })
            assertEquals("OUTCOME_UNKNOWN", db.query("SELECT outcome FROM agent_effect_reconciliation_receipts WHERE idempotencyKey = 'run:0:call' ORDER BY observedAtEpochMillis DESC, rowid DESC LIMIT 1").use {
                it.moveToFirst()
                it.getString(0)
            })
            assertEquals(2, db.query("SELECT COUNT(*) FROM agent_effect_reconciliation_receipts WHERE idempotencyKey = 'run:0:call'").use {
                it.moveToFirst()
                it.getInt(0)
            })
            assertEquals(null, db.query("SELECT resourceIdentitySha256 FROM agent_execution_steps WHERE id = 'step-1'").use {
                it.moveToFirst()
                it.getString(0)
            })
            assertEquals(null, db.query("SELECT resourceIdentitySha256 FROM agent_effect_reconciliation_receipts WHERE observationId = 'observation-2'").use {
                it.moveToFirst()
                it.getString(0)
            })
            val resourceIdentity = "b".repeat(64)
            db.execSQL("UPDATE agent_execution_steps SET resourceIdentitySha256 = ? WHERE id = 'step-1'", arrayOf(resourceIdentity))
            db.execSQL("""
                INSERT INTO agent_effect_reconciliation_receipts
                    (observationId, idempotencyKey, runId, stepId, callId, adapterId, outcome,
                     observedAtEpochMillis, encryptedPayload, adapterVersion, requestFingerprintSha256,
                     resourceIdentitySha256)
                VALUES ('observation-3', 'run:0:call', 'run-1', 'step-1', 'call', 'provider.adapter',
                        'OUTCOME_UNKNOWN', 300, 'encrypted-resource-bound', 'provider-v1',
                        'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa', ?)
            """.trimIndent(), arrayOf(resourceIdentity))
            assertEquals(resourceIdentity, db.query("SELECT resourceIdentitySha256 FROM agent_effect_reconciliation_receipts WHERE observationId = 'observation-3'").use {
                it.moveToFirst()
                it.getString(0)
            })
            assertEquals(null, db.query("SELECT providerConfigurationFingerprintSha256, credentialGenerationReference FROM agent_execution_steps WHERE id = 'step-1'").use {
                it.moveToFirst()
                it.getString(0)
            })
            assertEquals(null, db.query("SELECT providerConfigurationFingerprintSha256 FROM agent_effect_reconciliation_receipts WHERE observationId = 'observation-2'").use {
                it.moveToFirst()
                it.getString(0)
            })
            val providerFingerprint = "c".repeat(64)
            val credentialGeneration = "11111111-1111-4111-8111-111111111111"
            db.execSQL(
                "UPDATE agent_execution_steps SET providerConfigurationFingerprintSha256 = ?, credentialGenerationReference = ? WHERE id = 'step-1'",
                arrayOf(providerFingerprint, credentialGeneration)
            )
            db.execSQL("""
                INSERT INTO agent_effect_reconciliation_receipts
                    (observationId, idempotencyKey, runId, stepId, callId, adapterId, outcome,
                     observedAtEpochMillis, encryptedPayload, adapterVersion, requestFingerprintSha256,
                     resourceIdentitySha256, providerConfigurationFingerprintSha256, credentialGenerationReference)
                VALUES ('observation-4', 'run:0:call', 'run-1', 'step-1', 'call', 'provider.adapter',
                        'OUTCOME_UNKNOWN', 400, 'encrypted-provider-bound', 'provider-v1',
                        'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa', ?, ?, ?)
            """.trimIndent(), arrayOf(resourceIdentity, providerFingerprint, credentialGeneration))
            assertEquals(providerFingerprint, db.query("SELECT providerConfigurationFingerprintSha256 FROM agent_effect_reconciliation_receipts WHERE observationId = 'observation-4'").use {
                it.moveToFirst()
                it.getString(0)
            })
            assertEquals(credentialGeneration, db.query("SELECT credentialGenerationReference FROM agent_execution_steps WHERE id = 'step-1'").use {
                it.moveToFirst()
                it.getString(0)
            })
            db.execSQL("DELETE FROM agent_execution_steps WHERE id = 'step-1'")
            assertEquals(0, db.query("SELECT COUNT(*) FROM agent_effect_reconciliation_receipts").use {
                it.moveToFirst()
                it.getInt(0)
            })
        } finally {
            helper.close()
            context.deleteDatabase(name)
        }
    }
}
