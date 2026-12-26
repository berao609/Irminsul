package com.irminsul.codex.data.memory

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class KnowledgeGraphMigrationTest {
    @Test
    fun migrationFromVersionTwoPreservesExistingEncryptedData() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "knowledge-migration-" + System.nanoTime() + ".db"
        val databaseFile = context.getDatabasePath(databaseName)
        databaseFile.parentFile?.mkdirs()

        createVersionTwoDatabase(databaseFile)

        val database = Room.databaseBuilder(
            context,
            IrminsulDatabase::class.java,
            databaseName
        )
            .addMigrations(
                IrminsulDatabase.MIGRATION_2_3,
                IrminsulDatabase.MIGRATION_3_4,
                IrminsulDatabase.MIGRATION_4_5,
                IrminsulDatabase.MIGRATION_5_6,
                IrminsulDatabase.MIGRATION_6_7,
                IrminsulDatabase.MIGRATION_7_8,
                IrminsulDatabase.MIGRATION_8_9,
                IrminsulDatabase.MIGRATION_9_10,
                IrminsulDatabase.MIGRATION_10_11,
                IrminsulDatabase.MIGRATION_11_12,
                IrminsulDatabase.MIGRATION_12_13,
                IrminsulDatabase.MIGRATION_13_14,
                IrminsulDatabase.MIGRATION_14_15,
                IrminsulDatabase.MIGRATION_15_16,
                IrminsulDatabase.MIGRATION_16_17,
                IrminsulDatabase.MIGRATION_17_18
            )
            .build()

        try {
            val migrated = database.openHelper.writableDatabase

            migrated.query(
                "SELECT encryptedPayload FROM memory_records WHERE id = 'preserved-memory'"
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("v1:existing-memory-ciphertext", cursor.getString(0))
            }
            migrated.query(
                "SELECT encryptedPayload FROM assistant_messages WHERE id = 'preserved-message'"
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("v1:existing-message-ciphertext", cursor.getString(0))
            }

            assertEquals(0, migrated.query("SELECT COUNT(*) FROM knowledge_entities").use {
                it.moveToFirst()
                it.getInt(0)
            })
            assertEquals(0, migrated.query("SELECT COUNT(*) FROM knowledge_relationships").use {
                it.moveToFirst()
                it.getInt(0)
            })
        } finally {
            database.close()
            context.deleteDatabase(databaseName)
        }
    }

    private fun createVersionTwoDatabase(file: File) {
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            db.execSQL(
                """
                CREATE TABLE memory_records (
                    id TEXT NOT NULL,
                    updatedAtEpochMillis INTEGER NOT NULL,
                    encryptedPayload TEXT NOT NULL,
                    PRIMARY KEY(id)
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE memory_revisions (
                    recordId TEXT NOT NULL,
                    revision INTEGER NOT NULL,
                    encryptedPayload TEXT NOT NULL,
                    PRIMARY KEY(recordId, revision),
                    FOREIGN KEY(recordId) REFERENCES memory_records(id)
                        ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX index_memory_revisions_recordId ON memory_revisions(recordId)")
            db.execSQL(
                """
                CREATE TABLE assistant_conversations (
                    id TEXT NOT NULL,
                    createdAtEpochMillis INTEGER NOT NULL,
                    updatedAtEpochMillis INTEGER NOT NULL,
                    encryptedMetadata TEXT NOT NULL,
                    PRIMARY KEY(id)
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE assistant_messages (
                    id TEXT NOT NULL,
                    conversationId TEXT NOT NULL,
                    sequence INTEGER NOT NULL,
                    createdAtEpochMillis INTEGER NOT NULL,
                    encryptedPayload TEXT NOT NULL,
                    PRIMARY KEY(id),
                    FOREIGN KEY(conversationId) REFERENCES assistant_conversations(id)
                        ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE UNIQUE INDEX index_assistant_messages_conversationId_sequence " +
                    "ON assistant_messages(conversationId, sequence)"
            )
            db.execSQL(
                "CREATE INDEX index_assistant_messages_conversationId " +
                    "ON assistant_messages(conversationId)"
            )
            db.execSQL(
                "INSERT INTO memory_records VALUES ('preserved-memory', 100, 'v1:existing-memory-ciphertext')"
            )
            db.execSQL(
                "INSERT INTO assistant_conversations VALUES ('conversation', 100, 100, 'v1:metadata')"
            )
            db.execSQL(
                "INSERT INTO assistant_messages VALUES " +
                    "('preserved-message', 'conversation', 1, 100, 'v1:existing-message-ciphertext')"
            )
            db.version = 2
        } finally {
            db.close()
        }
    }
}
