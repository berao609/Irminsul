package com.irminsul.codex.data.document

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

@Dao
interface DocumentDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(document: DocumentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun replace(document: DocumentEntity)

    @Query("SELECT * FROM documents WHERE id = :id")
    suspend fun get(id: String): DocumentEntity?

    @Query("SELECT * FROM documents ORDER BY importedAtEpochMillis DESC, id ASC LIMIT :limit")
    suspend fun recent(limit: Int): List<DocumentEntity>

    @Query("SELECT * FROM documents ORDER BY importedAtEpochMillis DESC, id ASC LIMIT :limit OFFSET :offset")
    suspend fun pageForSemanticIndex(limit: Int, offset: Int): List<DocumentEntity>

    /** Keep the ordered pages in one Room read transaction so concurrent imports cannot shift offsets. */
    @Transaction
    suspend fun allForSemanticIndex(pageSize: Int): List<DocumentEntity> {
        require(pageSize in 1..100)
        val result = mutableListOf<DocumentEntity>()
        var offset = 0
        while (true) {
            val page = pageForSemanticIndex(pageSize, offset)
            result.addAll(page)
            if (page.size < pageSize) break
            offset += page.size
        }
        return result
    }

    @Query("DELETE FROM documents WHERE id = :id")
    suspend fun delete(id: String): Int
}
