package com.irminsul.codex.data.memory

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [MemoryRecordEntity::class, MemoryRevisionEntity::class],
    version = 1,
    exportSchema = false
)
abstract class IrminsulDatabase : RoomDatabase() {
    abstract fun memoryDao(): MemoryDao

    companion object {
        const val DATABASE_NAME = "irminsul_memory.db"

        fun create(context: Context): IrminsulDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                IrminsulDatabase::class.java,
                DATABASE_NAME
            ).build()
    }
}
