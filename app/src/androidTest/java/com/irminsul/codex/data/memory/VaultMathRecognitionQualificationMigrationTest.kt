package com.irminsul.codex.data.memory

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultMathRecognitionQualificationMigrationTest {
    @Test
    fun migrationCreatesIndexedQualificationTableWithoutChangingExistingRows() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "math-qualification-migration-${System.nanoTime()}.db"
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(11) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        try {
            val db = helper.writableDatabase
            db.execSQL("CREATE TABLE vault_visual_analysis_jobs (jobId TEXT NOT NULL PRIMARY KEY, status TEXT NOT NULL, createdAtEpochMillis INTEGER NOT NULL, updatedAtEpochMillis INTEGER NOT NULL, encryptedPayload TEXT NOT NULL)")
            db.execSQL("INSERT INTO vault_visual_analysis_jobs VALUES ('job-1', 'SUCCEEDED', 10, 20, 'ciphertext')")
            IrminsulDatabase.MIGRATION_11_12.migrate(db)

            assertEquals(1, db.query("SELECT COUNT(*) FROM vault_visual_analysis_jobs WHERE jobId = 'job-1'").use {
                it.moveToFirst()
                it.getInt(0)
            })
            val columns = mutableSetOf<String>()
            db.query("PRAGMA table_info(vault_math_recognition_qualifications)").use { cursor ->
                val index = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) columns += cursor.getString(index)
            }
            assertTrue(columns.containsAll(setOf(
                "qualificationId", "providerId", "modelId", "profile",
                "evaluatedAtEpochMillis", "expiresAtEpochMillis", "encryptedPayload"
            )))
            val indexes = mutableSetOf<String>()
            db.query("PRAGMA index_list(vault_math_recognition_qualifications)").use { cursor ->
                val index = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) indexes += cursor.getString(index)
            }
            assertTrue(indexes.contains("index_vault_math_recognition_qualifications_providerId_modelId_profile_evaluatedAtEpochMillis"))
            assertTrue(indexes.contains("index_vault_math_recognition_qualifications_expiresAtEpochMillis"))
        } finally {
            helper.close()
            context.deleteDatabase(name)
        }
    }
}
