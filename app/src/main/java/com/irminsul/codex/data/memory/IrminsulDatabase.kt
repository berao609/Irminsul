package com.irminsul.codex.data.memory

import android.content.Context
import com.irminsul.codex.data.knowledge.KnowledgeGraphDao
import com.irminsul.codex.data.knowledge.KnowledgeEntityRecord
import com.irminsul.codex.data.knowledge.KnowledgeRelationshipRecord
import com.irminsul.codex.data.project.ProjectRecord
import com.irminsul.codex.data.project.ProjectTaskRecord
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        MemoryRecordEntity::class,
        MemoryRevisionEntity::class,
        AssistantConversationEntity::class,
        AssistantMessageEntity::class,
        KnowledgeEntityRecord::class,
        KnowledgeRelationshipRecord::class,
        ProjectRecord::class,
        ProjectTaskRecord::class
    ],
    version = 4,
    exportSchema = false
)
abstract class IrminsulDatabase : RoomDatabase() {
    abstract fun memoryDao(): MemoryDao
    abstract fun assistantConversationDao(): AssistantConversationDao
    abstract fun knowledgeGraphDao(): KnowledgeGraphDao
    abstract fun projectDao(): com.irminsul.codex.data.project.ProjectDao

    companion object {
        const val DATABASE_NAME = "irminsul_memory.db"

        /**
         * Adds conversation storage without touching existing encrypted memory tables.
         * Conversation payloads are encrypted before they reach Room.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS assistant_conversations (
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
                    CREATE TABLE IF NOT EXISTS assistant_messages (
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
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_assistant_messages_conversationId_sequence " +
                        "ON assistant_messages(conversationId, sequence)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_assistant_messages_conversationId " +
                        "ON assistant_messages(conversationId)"
                )
            }
        }

        /** Adds the encrypted knowledge graph without rewriting existing records. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS knowledge_entities (
                        id TEXT NOT NULL,
                        updatedAtEpochMillis INTEGER NOT NULL,
                        encryptedPayload TEXT NOT NULL,
                        PRIMARY KEY(id)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS knowledge_relationships (
                        id TEXT NOT NULL,
                        fromEntityId TEXT NOT NULL,
                        toEntityId TEXT NOT NULL,
                        recordedAtEpochMillis INTEGER NOT NULL,
                        validFromEpochMillis INTEGER NOT NULL,
                        validUntilEpochMillis INTEGER,
                        encryptedPayload TEXT NOT NULL,
                        PRIMARY KEY(id),
                        FOREIGN KEY(fromEntityId) REFERENCES knowledge_entities(id)
                            ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(toEntityId) REFERENCES knowledge_entities(id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_knowledge_relationships_fromEntityId ON knowledge_relationships(fromEntityId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_knowledge_relationships_toEntityId ON knowledge_relationships(toEntityId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_knowledge_relationships_recordedAtEpochMillis ON knowledge_relationships(recordedAtEpochMillis)")
            }
        }

        /** Adds encrypted project/task storage without rewriting existing user data. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS projects (
                        id TEXT NOT NULL,
                        createdAtEpochMillis INTEGER NOT NULL,
                        updatedAtEpochMillis INTEGER NOT NULL,
                        encryptedPayload TEXT NOT NULL,
                        PRIMARY KEY(id)
                    )
                """.trimIndent())
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS project_tasks (
                        id TEXT NOT NULL,
                        projectId TEXT NOT NULL,
                        parentTaskId TEXT,
                        createdAtEpochMillis INTEGER NOT NULL,
                        updatedAtEpochMillis INTEGER NOT NULL,
                        dueAtEpochMillis INTEGER,
                        encryptedPayload TEXT NOT NULL,
                        PRIMARY KEY(id),
                        FOREIGN KEY(projectId) REFERENCES projects(id)
                            ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(parentTaskId, projectId) REFERENCES project_tasks(id, projectId)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS index_project_tasks_projectId_updatedAtEpochMillis ON project_tasks(projectId, updatedAtEpochMillis)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_project_tasks_id_projectId ON project_tasks(id, projectId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_project_tasks_parentTaskId_projectId ON project_tasks(parentTaskId, projectId)")
            }
        }

        fun create(context: Context): IrminsulDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                IrminsulDatabase::class.java,
                DATABASE_NAME
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()
    }
}
