package com.irminsul.codex.data.memory

import android.content.Context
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
        AssistantMessageEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class IrminsulDatabase : RoomDatabase() {
    abstract fun memoryDao(): MemoryDao
    abstract fun assistantConversationDao(): AssistantConversationDao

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

        fun create(context: Context): IrminsulDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                IrminsulDatabase::class.java,
                DATABASE_NAME
            )
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
