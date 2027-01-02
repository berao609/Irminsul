package com.irminsul.codex.data.memory

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AgentRunOwnershipMigrationTest {
    @Test
    fun migrationAddsLeaseTableWithRunCascadeAndMonotonicGenerationStorage() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "agent-run-ownership-migration-${System.nanoTime()}.db"
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(12) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("""
                            CREATE TABLE agent_runs (
                                id TEXT NOT NULL PRIMARY KEY,
                                agentId TEXT NOT NULL,
                                status TEXT NOT NULL,
                                createdAtEpochMillis INTEGER NOT NULL,
                                finishedAtEpochMillis INTEGER,
                                encryptedPayload TEXT NOT NULL
                            )
                        """.trimIndent())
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
            db.execSQL("""
                INSERT INTO agent_runs
                    (id, agentId, status, createdAtEpochMillis, finishedAtEpochMillis, encryptedPayload)
                VALUES ('run-migration', 'agent-1', 'RUNNING', 1, NULL, 'encrypted')
            """.trimIndent())
            IrminsulDatabase.MIGRATION_12_13.migrate(db)
            db.execSQL("""
                INSERT INTO agent_run_ownership
                    (runId, ownerTokenHash, fencingGeneration, leaseExpiresAtEpochMillis, heartbeatAtEpochMillis)
                VALUES ('run-migration', 'sha256-digest', 7, 9000, 8000)
            """.trimIndent())
            assertEquals(7L, db.query(
                "SELECT fencingGeneration FROM agent_run_ownership WHERE runId = 'run-migration'"
            ).use { it.moveToFirst(); it.getLong(0) })
            db.execSQL("DELETE FROM agent_runs WHERE id = 'run-migration'")
            assertEquals(0, db.query("SELECT COUNT(*) FROM agent_run_ownership").use {
                it.moveToFirst()
                it.getInt(0)
            })
        } finally {
            helper.close()
            context.deleteDatabase(name)
        }
    }
}
