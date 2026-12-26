package com.irminsul.codex.data.memory

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** Exercises the migration itself against a real SQLite database at schema version 6. */
class AgentExecutionJournalMigrationTest {
    @Test
    fun migrationCreatesUniqueCheckpointIndexesAndCascadingRunOwnership() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "agent-journal-migration-${System.nanoTime()}.db"
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(6) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE agent_runs (id TEXT NOT NULL, PRIMARY KEY(id))")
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
            db.execSQL("INSERT INTO agent_runs(id) VALUES ('run-1')")
            IrminsulDatabase.MIGRATION_6_7.migrate(db)
            db.execSQL(
                """INSERT INTO agent_execution_steps
                    (id, runId, sequence, toolCallId, idempotencyKey, status,
                     createdAtEpochMillis, updatedAtEpochMillis, encryptedPayload)
                    VALUES ('step-1', 'run-1', 0, 'call-1', 'idem-1', 'PREPARED', 1, 1, 'cipher')"""
            )
            assertEquals(1, db.query("SELECT COUNT(*) FROM agent_execution_steps").use {
                it.moveToFirst()
                it.getInt(0)
            })
            assertThrows(SQLiteConstraintException::class.java) {
                db.execSQL(
                    """INSERT INTO agent_execution_steps
                        (id, runId, sequence, toolCallId, idempotencyKey, status,
                         createdAtEpochMillis, updatedAtEpochMillis, encryptedPayload)
                        VALUES ('step-2', 'run-1', 0, 'call-2', 'idem-2', 'PREPARED', 2, 2, 'cipher')"""
                )
            }
            db.execSQL("DELETE FROM agent_runs WHERE id = 'run-1'")
            assertEquals(0, db.query("SELECT COUNT(*) FROM agent_execution_steps").use {
                it.moveToFirst()
                it.getInt(0)
            })
        } finally {
            helper.close()
            context.deleteDatabase(name)
        }
    }
}
