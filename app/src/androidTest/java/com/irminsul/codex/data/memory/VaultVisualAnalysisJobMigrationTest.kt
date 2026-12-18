package com.irminsul.codex.data.memory

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verifies the version 9→10 migration against SQLite, not only an in-memory Room schema. */
class VaultVisualAnalysisJobMigrationTest {
    @Test
    fun migrationCreatesJobJournalAndStatusIndexWithoutChangingExistingRows() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "visual-job-migration-${System.nanoTime()}.db"
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(9) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        try {
            val db = helper.writableDatabase
            db.execSQL("CREATE TABLE agent_specialist_preferences (specialistId TEXT NOT NULL, enabled INTEGER NOT NULL, updatedAtEpochMillis INTEGER NOT NULL, PRIMARY KEY(specialistId))")
            db.execSQL("INSERT INTO agent_specialist_preferences VALUES ('vision', 1, 100)")
            IrminsulDatabase.MIGRATION_9_10.migrate(db)

            assertEquals(1, db.query("SELECT COUNT(*) FROM agent_specialist_preferences WHERE specialistId = 'vision'").use {
                it.moveToFirst()
                it.getInt(0)
            })
            val columns = mutableSetOf<String>()
            db.query("PRAGMA table_info(vault_visual_analysis_jobs)").use { cursor ->
                val nameIndex = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) columns += cursor.getString(nameIndex)
            }
            assertTrue(columns.containsAll(setOf(
                "jobId", "sourceDocumentId", "sourceRevision", "consentId",
                "selectedPagesCsv", "status", "updatedAtEpochMillis"
            )))
            val indexes = mutableSetOf<String>()
            db.query("PRAGMA index_list(vault_visual_analysis_jobs)").use { cursor ->
                val nameIndex = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) indexes += cursor.getString(nameIndex)
            }
            assertTrue(indexes.contains("index_vault_visual_analysis_jobs_status_updatedAtEpochMillis"))
        } finally {
            helper.close()
            context.deleteDatabase(name)
        }
    }
}
