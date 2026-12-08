package com.irminsul.codex.data.document

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface DocumentDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(document: DocumentEntity)

    @Query("SELECT * FROM documents WHERE id = :id")
    suspend fun get(id: String): DocumentEntity?

    @Query("SELECT * FROM documents ORDER BY importedAtEpochMillis DESC, id ASC LIMIT :limit")
    suspend fun recent(limit: Int): List<DocumentEntity>

    @Query("DELETE FROM documents WHERE id = :id")
    suspend fun delete(id: String): Int
}
