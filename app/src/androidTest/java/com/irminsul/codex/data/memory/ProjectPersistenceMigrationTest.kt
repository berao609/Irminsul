package com.irminsul.codex.data.memory

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ProjectPersistenceMigrationTest {
    @Test
    fun migrationFromVersionThreePreservesAllExistingEncryptedRecords() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "project-migration-" + System.nanoTime() + ".db"
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        createVersionThreeDatabase(file)

        val database = Room.databaseBuilder(context, IrminsulDatabase::class.java, name)
            .addMigrations(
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
            assertEquals("v1:memory", migrated.query(
                "SELECT encryptedPayload FROM memory_records WHERE id='memory'"
            ).use { it.moveToFirst(); it.getString(0) })
            assertEquals("v1:message", migrated.query(
                "SELECT encryptedPayload FROM assistant_messages WHERE id='message'"
            ).use { it.moveToFirst(); it.getString(0) })
            assertEquals("v1:knowledge", migrated.query(
                "SELECT encryptedPayload FROM knowledge_entities WHERE id='knowledge'"
            ).use { it.moveToFirst(); it.getString(0) })
            assertEquals(0, migrated.query("SELECT COUNT(*) FROM task_status_undo_receipts").use { it.moveToFirst(); it.getInt(0) })
            assertEquals(0, migrated.query("SELECT COUNT(*) FROM projects").use {
                it.moveToFirst(); it.getInt(0)
            })
            assertEquals(0, migrated.query("SELECT COUNT(*) FROM project_tasks").use {
                it.moveToFirst(); it.getInt(0)
            })
            assertEquals(0, migrated.query("SELECT COUNT(*) FROM agent_profiles").use { it.moveToFirst(); it.getInt(0) })
            assertEquals(0, migrated.query("SELECT COUNT(*) FROM agent_runs").use { it.moveToFirst(); it.getInt(0) })
            assertTrue(migrated.query("PRAGMA foreign_key_check").use { !it.moveToFirst() })
        } finally {
            database.close()
            context.deleteDatabase(name)
        }
    }

    private fun createVersionThreeDatabase(file: File) {
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            db.execSQL("CREATE TABLE memory_records (id TEXT NOT NULL, updatedAtEpochMillis INTEGER NOT NULL, encryptedPayload TEXT NOT NULL, PRIMARY KEY(id))")
            db.execSQL("CREATE TABLE memory_revisions (recordId TEXT NOT NULL, revision INTEGER NOT NULL, encryptedPayload TEXT NOT NULL, PRIMARY KEY(recordId, revision), FOREIGN KEY(recordId) REFERENCES memory_records(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
            db.execSQL("CREATE INDEX index_memory_revisions_recordId ON memory_revisions(recordId)")
            db.execSQL("CREATE TABLE assistant_conversations (id TEXT NOT NULL, createdAtEpochMillis INTEGER NOT NULL, updatedAtEpochMillis INTEGER NOT NULL, encryptedMetadata TEXT NOT NULL, PRIMARY KEY(id))")
            db.execSQL("CREATE TABLE assistant_messages (id TEXT NOT NULL, conversationId TEXT NOT NULL, sequence INTEGER NOT NULL, createdAtEpochMillis INTEGER NOT NULL, encryptedPayload TEXT NOT NULL, PRIMARY KEY(id), FOREIGN KEY(conversationId) REFERENCES assistant_conversations(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
            db.execSQL("CREATE UNIQUE INDEX index_assistant_messages_conversationId_sequence ON assistant_messages(conversationId, sequence)")
            db.execSQL("CREATE INDEX index_assistant_messages_conversationId ON assistant_messages(conversationId)")
            db.execSQL("CREATE TABLE knowledge_entities (id TEXT NOT NULL, updatedAtEpochMillis INTEGER NOT NULL, encryptedPayload TEXT NOT NULL, PRIMARY KEY(id))")
            db.execSQL("CREATE TABLE knowledge_relationships (id TEXT NOT NULL, fromEntityId TEXT NOT NULL, toEntityId TEXT NOT NULL, recordedAtEpochMillis INTEGER NOT NULL, validFromEpochMillis INTEGER NOT NULL, validUntilEpochMillis INTEGER, encryptedPayload TEXT NOT NULL, PRIMARY KEY(id), FOREIGN KEY(fromEntityId) REFERENCES knowledge_entities(id) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(toEntityId) REFERENCES knowledge_entities(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
            db.execSQL("CREATE INDEX index_knowledge_relationships_fromEntityId ON knowledge_relationships(fromEntityId)")
            db.execSQL("CREATE INDEX index_knowledge_relationships_toEntityId ON knowledge_relationships(toEntityId)")
            db.execSQL("CREATE INDEX index_knowledge_relationships_recordedAtEpochMillis ON knowledge_relationships(recordedAtEpochMillis)")
            db.execSQL("INSERT INTO memory_records VALUES ('memory', 10, 'v1:memory')")
            db.execSQL("INSERT INTO assistant_conversations VALUES ('conversation', 10, 10, 'v1:metadata')")
            db.execSQL("INSERT INTO assistant_messages VALUES ('message', 'conversation', 1, 10, 'v1:message')")
            db.execSQL("INSERT INTO knowledge_entities VALUES ('knowledge', 10, 'v1:knowledge')")
            db.version = 3
        } finally {
            db.close()
        }
    }
}
